/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TME9 (docs/tasks/2.3.0/07): the by_status index misses the FIRST-inserted entries
 * after the growth — the single-key EQUALS seek returns the tree's tail, the
 * multi-value IN (the 71 parity contract: IN = the union of the per-value EQUALS)
 * sees all of them. The filed shape: the big batch (78 DONE + 2 OPEN in one
 * transaction) → reopen → the small batch (3 DONE + 3 OPEN) → reopen; the
 * EQUALS(OPEN) seek answers only the small batch's trio and loses the big batch's
 * pair; the IN(OPEN,DRAFT,WIP) union answers all five.
 */
@DisplayName("TME9: the single-key seek loses the first-inserted entries after the growth+reopen")
public class XdStorageTme9OpenIndexGapTest {

    @TempDir
    Path tmp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
    public static class Item {
        @XdStorageObjectId
        private Long id;
        private String status;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getStatus() { return status; }
        public void setStatus(final String status) { this.status = status; }
    }

    private IXdFileStorage open(final Path dir) {
        return XdStorageProvider.newOrGetFileStorage("tme9-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
    }

    private List<Long> searchByStatus(final IXdFileStorage storage, final IXdStorageCriterionOperator op,
                                      final Object value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Long> ids = new ArrayList<>();
            for (final Item item : storage.load(Item.class, "by_status", new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(op, value), null), tx)) {
                ids.add(item.getId());
            }
            return ids;
        } finally {
            tx.rollback();
        }
    }

    private List<Long> allIdsByIdWalk(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Long> ids = new ArrayList<>();
            for (final Item item : storage.load(Item.class, tx)) {
                ids.add(item.getId());
            }
            return ids;
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("the filed shape: big batch (2 OPEN) → reopen → small batch (3 OPEN); the seek loses the pair")
    public void bigBatchThenSmallBatch_EqualsLosesTheFirstInserted() throws Exception {
        final Path db = tmp.resolve("tme9");
        IXdFileStorage storage = open(db);

        // TRANSACTION 1: the big batch — 78 DONE + 2 OPEN (the OPEN at the batch's 9th and 21st inserts)
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final List<Item> big = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            final Item item = new Item();
            item.setStatus(i == 8 || i == 20 ? "OPEN" : "DONE");
            big.add(item);
            storage.save(item, tx);
        }
        tx.commit();
        storage.shutdown();

        // TRANSACTION 2: the small batch — 3 DONE + 3 OPEN, after the reopen
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 6; i++) {
            final Item item = new Item();
            item.setStatus(i % 2 == 0 ? "OPEN" : "DONE");
            storage.save(item, tx);
        }
        tx.commit();
        storage.shutdown();

        // reopen and ask the three ways
        storage = open(db);
        try {
            final List<Long> equalsOpen = searchByStatus(storage, IXdStorageCriterionOperator.EQUALS, "OPEN");
            final List<Long> union = searchByStatus(storage, IXdStorageCriterionOperator.IN,
                    Arrays.asList("OPEN", "DRAFT", "WIP"));
            final List<Long> all = allIdsByIdWalk(storage);

            assertEquals(86, all.size(), "the id-index walk sees every record");
            assertEquals(5, union.size(), "the 71 parity: the IN union sees all OPEN entries");
            assertEquals(5, equalsOpen.size(),
                    "the single-key EQUALS(OPEN) must see the same five — the filed shape loses the "
                            + "first-inserted big-batch pair and answers only " + equalsOpen);
            assertEquals(81, searchByStatus(storage, IXdStorageCriterionOperator.EQUALS, "DONE").size(),
                    "the control: the DONE answer stays correct (78 + 3)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the app's exact batch history: 56 DONE + 3 DONE + 82 (2 OPEN) + 6 (3 OPEN), one process per batch")
    public void theTrainsBatchHistory() throws Exception {
        final Path db = tmp.resolve("tme9-trains");
        IXdFileStorage storage = open(db);

        // batch 1: 56 DONE (the ids 1..56)
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 56; i++) {
            storage.save(item("DONE"), tx);
        }
        tx.commit();
        storage.shutdown();

        // batch 2: 3 DONE (the ids 101..103)
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 3; i++) {
            storage.save(item("DONE"), tx);
        }
        tx.commit();
        storage.shutdown();

        // batch 3: 82 — 80 DONE + 2 OPEN (the 9th and the 21st = the filed 209/220 offsets)
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 82; i++) {
            storage.save(item(i == 8 || i == 19 ? "OPEN" : "DONE"), tx);
        }
        tx.commit();
        storage.shutdown();

        // batch 4: 6 — OPEN, OPEN, DONE, OPEN, DONE, DONE (the filed 301/302/304 vs 303/305/306)
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        final String[] small = {"OPEN", "OPEN", "DONE", "OPEN", "DONE", "DONE"};
        for (final String status : small) {
            storage.save(item(status), tx);
        }
        tx.commit();
        storage.shutdown();

        // reopen and ask the three ways
        storage = open(db);
        try {
            final List<Long> equalsOpen = searchByStatus(storage, IXdStorageCriterionOperator.EQUALS, "OPEN");
            final List<Long> union = searchByStatus(storage, IXdStorageCriterionOperator.IN,
                    Arrays.asList("OPEN", "DRAFT", "WIP"));
            final List<Long> all = allIdsByIdWalk(storage);

            assertEquals(147, all.size(), "the id-index walk sees all 147 (the filed list)");
            assertEquals(5, union.size(), "the 71 parity: the IN union sees all 5 OPEN (the filed union)");
            assertEquals(5, equalsOpen.size(),
                    "the single-key EQUALS(OPEN) must see all 5 — the filed shape answers 3 "
                            + "(301, 302, 304) and loses the first-inserted pair; answered " + equalsOpen);
            assertEquals(142, searchByStatus(storage, IXdStorageCriterionOperator.EQUALS, "DONE").size(),
                    "the control: the DONE answer stays correct (the filed 142)");
        } finally {
            storage.shutdown();
        }
    }

    private static Item item(final String status) {
        final Item item = new Item();
        item.setStatus(status);
        return item;
    }


    /** The filed status enum: DRAFT < OPEN < WIP < DONE by ordinal; DONE > OPEN by name-string. */
    public enum TaskStatus {
        DRAFT, OPEN, WIP, DONE
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
    public static class EnumItem {
        @XdStorageObjectId
        private Long id;
        private TaskStatus status;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public TaskStatus getStatus() { return status; }
        public void setStatus(final TaskStatus status) { this.status = status; }
    }

    private List<Long> searchByStatusEnum(final IXdFileStorage storage, final IXdStorageCriterionOperator op,
                                          final Object value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Long> ids = new ArrayList<>();
            for (final EnumItem item : storage.load(EnumItem.class, "by_status", new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(op, value), null), tx)) {
                ids.add(item.getId());
            }
            return ids;
        } finally {
            tx.rollback();
        }
    }

    private List<Long> allEnumIdsByIdWalk(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Long> ids = new ArrayList<>();
            for (final EnumItem item : storage.load(EnumItem.class, tx)) {
                ids.add(item.getId());
            }
            return ids;
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("THE FILED SHAPE: the enum status — the same batch history through the enum field")
    public void enumStatus_TheTrainsBatchHistory() throws Exception {
        final Path db = tmp.resolve("tme9-enum");
        IXdFileStorage storage = open(db);

        // the exact app history, the enum field: 56 DONE + 3 DONE + 82 (2 OPEN) + 6 (3 OPEN)
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 56; i++) {
            storage.save(enumItem(TaskStatus.DONE), tx);
        }
        tx.commit();
        storage.shutdown();

        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 3; i++) {
            storage.save(enumItem(TaskStatus.DONE), tx);
        }
        tx.commit();
        storage.shutdown();

        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 82; i++) {
            storage.save(enumItem(i == 8 || i == 19 ? TaskStatus.OPEN : TaskStatus.DONE), tx);
        }
        tx.commit();
        storage.shutdown();

        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        final TaskStatus[] small = {TaskStatus.OPEN, TaskStatus.OPEN, TaskStatus.DONE, TaskStatus.OPEN,
                TaskStatus.DONE, TaskStatus.DONE};
        for (final TaskStatus status : small) {
            storage.save(enumItem(status), tx);
        }
        tx.commit();
        storage.shutdown();

        storage = open(db);
        try {
            final List<Long> equalsOpen = searchByStatusEnum(storage, IXdStorageCriterionOperator.EQUALS,
                    TaskStatus.OPEN);
            final List<Long> union = searchByStatusEnum(storage, IXdStorageCriterionOperator.IN,
                    Arrays.asList(TaskStatus.OPEN, TaskStatus.DRAFT, TaskStatus.WIP));
            final List<Long> all = allEnumIdsByIdWalk(storage);

            assertEquals(147, all.size(), "the id-index walk sees all 147");
            assertEquals(5, union.size(), "the 71 parity: the IN union sees all 5 OPEN");
            assertEquals(5, equalsOpen.size(),
                    "the single-key EQUALS(OPEN) must see all 5 — the filed shape answers 3 and loses "
                            + "the first-inserted pair; answered " + equalsOpen);
        } finally {
            storage.shutdown();
        }
    }

    private static EnumItem enumItem(final TaskStatus status) {
        final EnumItem item = new EnumItem();
        item.setStatus(status);
        return item;
    }
}