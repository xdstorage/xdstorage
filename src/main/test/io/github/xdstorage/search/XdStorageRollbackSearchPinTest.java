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
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TMEFIX 82 E3 (docs/tasks/2.3.0/06): the rolled-back update/delete must restore
 * the search-index state on the open instance. The filed shape: rename the indexed
 * field → rollback → byId=true but the OLD value's index entry is gone (idx=0).
 * The insert-rollback cell = already green (kept as the control). The delete-rollback
 * = the family extension.
 */
@DisplayName("TMEFIX 82 E3: rollback restores the search-index state")
public class XdStorageRollbackSearchPinTest {

    @TempDir
    Path tmp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "doc", indexFieldNames = {"name"})
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        private String name;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
    }

    private IXdFileStorage open(final Path dir) {
        return XdStorageProvider.newOrGetFileStorage("e3-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
    }

    private long countByName(final IXdFileStorage storage, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(Doc.class, "doc", new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value), null), tx);
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("rename + rollback: the OLD value's index entry is restored (the filed shape)")
    public void renameRollback_RestoresTheOldValue() throws Exception {
        final IXdFileStorage storage = open(tmp.resolve("e3-rename"));
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc d = new Doc();
            d.setName("doc");
            storage.save(d, tx);
            storage.commitTransaction(tx);

            assertEquals(1, countByName(storage, "doc"), "the pre-rename sanity");

            // the rename + the rollback
            final IXdStorageTransaction rtx = storage.beginTransaction(60_000L);
            final Doc loaded = storage.load(Doc.class, d.getId(), rtx);
            loaded.setName("changed");
            storage.update(loaded, rtx);
            rtx.rollback();

            assertEquals(1, countByName(storage, "doc"),
                    "the rolled-back rename restores the OLD value's index entry");
            assertEquals(0, countByName(storage, "changed"), "the NEW value's index entry is gone");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("delete + rollback: the index entry is restored")
    public void deleteRollback_RestoresTheEntry() throws Exception {
        final IXdFileStorage storage = open(tmp.resolve("e3-delete"));
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc d = new Doc();
            d.setName("doc");
            storage.save(d, tx);
            storage.commitTransaction(tx);

            // the delete + the rollback
            final IXdStorageTransaction dtx = storage.beginTransaction(60_000L);
            storage.delete(storage.load(Doc.class, d.getId(), dtx), dtx);
            dtx.rollback();

            assertEquals(1, countByName(storage, "doc"), "the rolled-back delete restores the entry");
            assertEquals(0, countByName(storage, "nonexistent"), "the unrelated query = 0 (the control)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("insert + rollback: the entry is not in the index (the control — already green)")
    public void insertRollback_TheEntryIsGone() throws Exception {
        final IXdFileStorage storage = open(tmp.resolve("e3-insert"));
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc d = new Doc();
            d.setName("doc");
            storage.save(d, tx);
            tx.rollback();

            assertEquals(0, countByName(storage, "doc"), "the rolled-back insert = gone from the index");
        } finally {
            storage.shutdown();
        }
    }
}
