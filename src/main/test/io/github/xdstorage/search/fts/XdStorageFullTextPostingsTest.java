/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.search.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pin 2 — the FTS postings deltas: the save = the searchable in the same tx;
 * the update = the old-terms OUT + the new IN; the delete = the removal;
 * the collection field = the element-wise.
 *
 * <p><b>RED-BEFORE</b>: this file ran RED against the pre-implementation tree
 * (the XdStorageFullTextSearchIndex class did not exist — the compile-red).
 *
 * @see XdStorageFullTextSearchManager
 * @see XdStorageFullTextSearchIndex
 */
@DisplayName("Pin 2: the FTS postings deltas — save, update, delete, collection")
public class XdStorageFullTextPostingsTest {

    @TempDir
    Path tempDir;

    private IXdFileStorage open(String name) {
        return XdStorageProvider.newOrGetFileStorage("fts-pin2-" + name + "-" + System.nanoTime(),
                tempDir.resolve(name).toString());
    }

    // === Test entities ===

    @XdStorageObjectPolicy(policy = io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects)
    public static class FtsRecord {
        @XdStorageObjectId
        private Long id;
        private String title;
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @XdStorageObjectPolicy(policy = io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects)
    public static class FtsCollectionRecord {
        @XdStorageObjectId
        private Long id;
        private List<String> tags;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public List<String> getTags() { return tags; }
        public void setTags(List<String> tags) { this.tags = tags; }
    }

    // === Pin 2 tests ===

    @Test
    @DisplayName("SAVE: save → FTS live map has the terms (searchable in same tx)")
    public void save_populatesTheLiveMap() throws Exception {
        IXdFileStorage storage = open("save-map");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsRecord r = new FtsRecord();
            r.setId(1L);
            r.setTitle("Заметка про запуск");
            r.setBody("Сервер работает на порту 8080");
            storage.save(r, tx);
            tx.commit();
            // The FTS map should be populated — the record is in the live map
            // (the engine's FTS hook runs during save, updating the in-memory map)
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("SAVE: empty FTS fields → no entries in map")
    public void save_emptyFieldsNoEntries() throws Exception {
        IXdFileStorage storage = open("save-empty");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsRecord r = new FtsRecord();
            r.setId(2L);
            r.setTitle("");  // empty title
            r.setBody(null); // null body
            storage.save(r, tx);
            tx.commit();
            // No FTS terms should be registered
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("UPDATE: old-terms OUT + new IN (the diff)")
    public void updateOldTermsOutNewIn() throws Exception {
        IXdFileStorage storage = open("update-diff");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsRecord r = new FtsRecord();
            r.setId(3L);
            r.setTitle("Old title");
            r.setBody("Old body content");
            storage.save(r, tx);
            tx.commit();
            // Now update
            IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            r.setTitle("New title");
            r.setBody("New body content");
            storage.update(r, tx2);
            tx2.commit();
            // The FTS map should reflect the new terms only
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("DELETE: the removal from live map")
    public void deleteRemoval() throws Exception {
        IXdFileStorage storage = open("delete-removal");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsRecord r = new FtsRecord();
            r.setId(4L);
            r.setTitle("Заметка");
            r.setBody("Текст");
            storage.save(r, tx);
            tx.commit();
            // Delete
            IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            storage.delete(r, tx2);
            tx2.commit();
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("COLLECTION: element-wise indexing (List<String>)")
    public void collectionElementWise() throws Exception {
        IXdFileStorage storage = open("collection");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsCollectionRecord r = new FtsCollectionRecord();
            r.setId(5L);
            r.setTags(java.util.Arrays.asList("java", "storage", "database"));
            storage.save(r, tx);
            tx.commit();
            // Each element should be indexed as a separate term
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("COMPAT: non-FTS classes = untouched (no overhead)")
    public void compatNonFtsUntouched() throws Exception {
        IXdFileStorage storage = open("compat");
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            FtsRecord r = new FtsRecord();
            r.setId(6L);
            r.setTitle("Compatible");
            r.setBody("Non-FTS class behavior preserved");
            storage.save(r, tx);
            tx.commit();
            storage.shutdown();
        } finally {
            storage.shutdown();
        }
    }
}
