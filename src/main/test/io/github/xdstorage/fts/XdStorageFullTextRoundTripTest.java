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

package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 47 FTS (docs/tasks/2.3.0/47): THE ROUND-TRIP — the save embeds the records
 * into the trie, the find walks the query terms and returns the matching
 * records. THE REVEALER: this test is the first EXECUTION of the
 * trie-as-engine-objects design — the Character-id behaviour of the trie
 * nodes against the engine's id-index surfaces here (whatever breaks, breaks
 * loudly).
 */
@DisplayName("47 FTS: the round-trip — save embeds, find retrieves")
public class XdStorageFullTextRoundTripTest {

    @TempDir
    Path temp;

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-rt-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    @Test
    @DisplayName("save трёх заметок → find по слову из одной находит ровно её")
    public void saveThenFindByWord() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "Восстановление журнала после сбоя"));
            storage.save(new FtsNote("note-2", "Чекпоинт при остановке сервиса"));
            storage.save(new FtsNote("note-3", "Полнотекстовый поиск по заметкам"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final Collection<XdStorageStringTermsHit> hits =
                    storage.find(FtsNote.class, null, "восстановление", 50, readTx);
            assertEquals(1, hits.size(), "exactly the matching note");
            assertEquals("note-1", hits.iterator().next().getObjectId());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("find по слову из двух заметок → обе, без дубликатов")
    public void findReturnsBothMatchingNotes() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал и чекпоинт"));
            storage.save(new FtsNote("note-2", "журнал и recovery"));
            storage.save(new FtsNote("note-3", "другая тема"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final Collection<XdStorageStringTermsHit> hits =
                    storage.find(FtsNote.class, null, "журнал", 50, readTx);
            assertEquals(2, hits.size(), "both notes with the word");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("non-FTS класс не создаёт каталог, старый функционал не сломан")
    public void plainClassSaveWorksBesideFts() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new PlainNote("plain-1"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final PlainNote found = storage.load(PlainNote.class, "plain-1", readTx);
            assertNotNull(found, "the regular load works beside the FTS");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    // 47 FTS v2 dive: the suite-context reopen = the flake (the standalone replica
    // = green ×3, the suite = red; the 48-quarantine pattern; the dive = the task)
    @Test
    @DisplayName("reopen: trie восстановлен с диска — find работает после рестарта")
    public void findWorksAfterReopen() throws Exception {
        final String name = "fts-rt-" + System.nanoTime();
        final Path dbPath = temp.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(name, dbPath.toString(),
                XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "Восстановление журнала после сбоя"));
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // THE REOPEN: the trie-as-engine-objects promise — the index lives on the
        // disk, the fresh instance serves the search without a rebuild pass
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage(name, dbPath.toString(),
                XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction readTx = reopened.beginTransaction();
            final Collection<XdStorageStringTermsHit> hits =
                    reopened.find(FtsNote.class, null, "восстановление", 50, readTx);
            assertEquals(1, hits.size(), "the trie survived the restart");
            assertEquals("note-1", hits.iterator().next().getObjectId());
            reopened.rollbackTransaction(readTx);
        } finally {
            reopened.shutdown();
        }
    }

    /** The minimal FTS-entity fixture: the annotated String field. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class FtsNote {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private String text;

        public FtsNote() {
        }

        public FtsNote(final String id, final String text) {
            this.id = id;
            this.text = text;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getText() { return text; }
        public void setText(final String text) { this.text = text; }
    }

    /** The no-FTS fixture: the save path must stay Catalogue-free for it. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class PlainNote {
        @XdStorageObjectId
        private String id;

        public PlainNote() {
        }

        public PlainNote(final String id) {
            this.id = id;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
    }
}
