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
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * APPASKS A-6 (docs/tasks/2.3.0/12; the design = 32's appendix, the owner's go):
 * the DEFERRED-INDEX batch save. {@code save(Collection, tx, deferIndexes=true)}
 * lands the records data-only, then builds the indexes ONCE for the whole batch —
 * the per-index resource lock hoisted out of the loop (the measured 13× gap
 * between the per-record maintenance and the rebuild's bulk insert), the unique
 * pre-checks run BEFORE the build (the in-batch duplicates and the committed
 * holders both veto — the whole batch, the recorded granularity loss). After the
 * deferred save returns (still inside the transaction) the indexes serve. TDD:
 * this file ran RED against the pre-implementation tree (the overload did not
 * exist — the compile-red).
 */
@DisplayName("A-6: the deferred-index batch save — data-only land, the one-shot build, the batch-level unique veto")
public class XdStorageDeferredSaveTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_code", indexFieldNames = {"code"})
    public static class DeferredDoc {
        @XdStorageObjectId
        private Long id;
        private String code;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_name", indexFieldNames = {"name"}, unique = true)
    public static class DeferredUnique {
        @XdStorageObjectId
        private Long id;
        private String name;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage open(final String name) {
        return XdStorageProvider.newOrGetFileStorage("deferred-" + name + "-" + System.nanoTime(),
                temp.resolve(name).toString(), XdStorageConfig.builder().build());
    }

    private List<DeferredDoc> docs(final int n) {
        final List<DeferredDoc> batch = new ArrayList<>();
        for (int i = 0; i < n; ++i) {
            final DeferredDoc doc = new DeferredDoc();
            doc.setCode("c-" + i);
            batch.add(doc);
        }
        return batch;
    }

    @Test
    @DisplayName("deferred save: после возврата индексы отвечают в той же tx; после reopen — тоже")
    public void deferredBatchIndexesServeInTxAndAfterReopen() throws Exception {
        final IXdFileStorage storage = open("serve");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(600_000L);
            try {
                storage.save(docs(50), tx, true);
                // the indexes serve inside the same transaction after the deferred save
                assertEquals(50L, storage.count(DeferredDoc.class, "by_code", new XdStorageSearchQuery(), tx),
                        "the one-shot build serves in the caller's tx");
                final List<DeferredDoc> hits = new ArrayList<DeferredDoc>(storage.load(DeferredDoc.class,
                        "by_code", new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.EQUALS, "c-7"), null), tx));
                assertEquals(1, hits.size(), "the point seek answers after the deferred build");
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            storage.shutdown();

            final IXdFileStorage reopened = open("serve");
            try {
                final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
                try {
                    assertEquals(50, reopened.load(DeferredDoc.class, "by_code", new XdStorageSearchQuery(), read)
                            .size(), "the deferred batch survives the reopen with its indexes");
                    reopened.rollbackTransaction(read);
                } catch (final Exception readFailure) {
                    reopened.rollbackTransaction(read);
                    throw readFailure;
                }
            } finally {
                reopened.shutdown();
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("unique-veto: дубликат ВНУТРИ батча = отказ; против закоммиченного = отказ; оба вето на весь батч")
    public void deferredUniqueVetoCoversBatchAndCommitted() throws Exception {
        final IXdFileStorage storage = open("unique");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(600_000L);
            final XdStorageException inBatch = assertThrows(XdStorageException.class,
                    () -> {
                        final List<DeferredUnique> batch = new ArrayList<DeferredUnique>();
                        for (int i = 0; i < 3; ++i) {
                            final DeferredUnique r = new DeferredUnique();
                            r.setName("same-name");
                            batch.add(r);
                        }
                        storage.save(batch, tx, true);
                    }, "the in-batch duplicate vetoes the whole batch");
            try {
                assertTrue(inBatch.getMessage().contains("already holds"),
                        "the veto names the holder: " + inBatch.getMessage());
            } finally {
                storage.rollbackTransaction(tx);
            }
            // the whole batch vetoed = nothing landed
            final IXdStorageTransaction check = storage.beginTransaction(60_000L);
            try {
                assertEquals(0, storage.load(DeferredUnique.class, "by_name", new XdStorageSearchQuery(), check)
                        .size(), "the vetoed batch landed nothing");
                storage.rollbackTransaction(check);
            } catch (final Exception checkFailure) {
                storage.rollbackTransaction(check);
                throw checkFailure;
            }
            // the committed holder vetoes the batch record with the same key
            final IXdStorageTransaction seed = storage.beginTransaction(600_000L);
            try {
                final List<DeferredUnique> seedBatch = new ArrayList<DeferredUnique>();
                final DeferredUnique holder = new DeferredUnique();
                holder.setName("holder-name");
                seedBatch.add(holder);
                final DeferredUnique other = new DeferredUnique();
                other.setName("other-name");
                seedBatch.add(other);
                storage.save(seedBatch, seed, true);
                storage.commitTransaction(seed);
            } catch (final Exception failure) {
                storage.rollbackTransaction(seed);
                throw failure;
            }
            final IXdStorageTransaction second = storage.beginTransaction(600_000L);
            final XdStorageException vsCommitted = assertThrows(XdStorageException.class,
                    () -> {
                        final List<DeferredUnique> batch = new ArrayList<DeferredUnique>();
                        final DeferredUnique clashing = new DeferredUnique();
                        clashing.setName("holder-name");
                        batch.add(clashing);
                        storage.save(batch, second, true);
                    }, "the committed holder vetoes the deferred batch");
            try {
                assertTrue(vsCommitted.getMessage().contains("holder-name"),
                        "the veto carries the value: " + vsCommitted.getMessage());
            } finally {
                storage.rollbackTransaction(second);
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("скорость: deferred быстрее per-record индексного обслуживания на 500 записях")
    public void deferredBatchIsFasterThanPerRecordMaintenance() throws Exception {
        final IXdFileStorage storage = open("speed");
        try {
            long withBest = Long.MAX_VALUE;
            long deferredBest = Long.MAX_VALUE;
            for (int run = 0; run < 3; ++run) {
                final List<DeferredDoc> plainBatch = docs(500);
                final IXdStorageTransaction with = storage.beginTransaction(600_000L);
                final long w1 = System.nanoTime();
                storage.save(plainBatch, with, false);
                withBest = Math.min(withBest, System.nanoTime() - w1);
                storage.commitTransaction(with);

                final List<DeferredDoc> deferredBatch = docs(500);
                final IXdStorageTransaction deferred = storage.beginTransaction(600_000L);
                final long w2 = System.nanoTime();
                storage.save(deferredBatch, deferred, true);
                deferredBest = Math.min(deferredBest, System.nanoTime() - w2);
                storage.commitTransaction(deferred);
            }
            assertTrue(deferredBest < withBest,
                    "the deferred wall (" + deferredBest / 1_000_000 + " ms) beats the per-record maintenance ("
                            + withBest / 1_000_000 + " ms) on the same volume");
        } finally {
            storage.shutdown();
        }
    }
}
