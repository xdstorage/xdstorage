/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 47 FTS: the lifecycle pack — the upsert retraction (the before-image diff),
 * the delete natural drop (the MVCC-consistent posting resolution), the re-save
 * resurrection, the reopen stability, the cross-storage isolation.
 */
@DisplayName("47 FTS: жизненный цикл индекса")
public class XdStorageFullTextLifecycleTest {

    @TempDir
    Path temp;

    private IXdFileStorage storage(final String sub) {
        return XdStorageProvider.newOrGetFileStorage("fts-life-" + sub + "-" + System.nanoTime(),
                temp.resolve(sub).toString(), XdStorageConfig.builder().build());
    }

    private Collection<String> hitIds(final Collection<XdStorageStringTermsHit> hits) {
        return hits.stream().map(h -> String.valueOf(h.getObjectId())).sorted().collect(Collectors.toList());
    }

    @Test
    @DisplayName("upsert: новый текст находится, старый — больше нет")
    public void upsertRetractsOldTerms() throws Exception {
        final IXdFileStorage storage = storage("upsert");
        try {
            final IXdStorageTransaction tx1 = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал устаревший"));
            storage.commitTransaction(tx1);

            // the canonical change flow: the re-save of the same id = the engine's
            // first-committer-wins refusal; the change = update()
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            storage.update(new FtsNote("note-1", "чекпоинт свежий"));
            storage.commitTransaction(tx2);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList(), hitIds(storage.find(FtsNote.class, null, "журнал", 50, readTx)),
                    "the old text's terms must be retracted");
            assertEquals(java.util.Arrays.asList("note-1"),
                    hitIds(storage.find(FtsNote.class, null, "чекпоинт", 50, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("delete: заметка выпадает из выдачи естественно (MVCC-резолв постинга)")
    public void deleteDropsFromResultsNaturally() throws Exception {
        final IXdFileStorage storage = storage("delete");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал восстановления"));
            storage.save(new FtsNote("note-2", "журнал и чекпоинт"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction delTx = storage.beginTransaction();
            storage.delete(new FtsNote("note-1", null));
            storage.commitTransaction(delTx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-2"),
                    hitIds(storage.find(FtsNote.class, null, "журнал", 50, readTx)),
                    "the deleted note's posting resolves to nothing");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

            @Test
    @DisplayName("reopen после upsert: новый текст жив, старый не воскресает")
    public void reopenAfterUpsert() throws Exception {
        final IXdFileStorage storage = storage("reopen-upsert");
        try {
            final IXdStorageTransaction tx1 = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал старое"));
            storage.commitTransaction(tx1);
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            storage.update(new FtsNote("note-1", "чекпоинт новое"));
            storage.commitTransaction(tx2);
        } finally {
            storage.shutdown();
        }

        final IXdFileStorage reopened = storage("reopen-upsert");
        try {
            final IXdStorageTransaction readTx = reopened.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-1"),
                    hitIds(reopened.find(FtsNote.class, null, "чекпоинт", 50, readTx)));
            assertEquals(java.util.Arrays.asList(),
                    hitIds(reopened.find(FtsNote.class, null, "журнал", 50, readTx)),
                    "the retracted terms must not resurrect across the restart");
            reopened.rollbackTransaction(readTx);
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("свежая база: поиск пуст")
    public void freshStorageSearchEmpty() throws Exception {
        final IXdFileStorage storage = storage("fresh");
        try {
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(0, storage.find(FtsNote.class, null, "журнал", 50, readTx).size());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("две базы изолированы: заметка одной не видна другой")
    public void secondStorageIsolated() throws Exception {
        final IXdFileStorage first = storage("iso-a");
        final IXdFileStorage second = storage("iso-b");
        try {
            final IXdStorageTransaction tx = first.beginTransaction();
            first.save(new FtsNote("note-1", "журнал"));
            first.commitTransaction(tx);

            final IXdStorageTransaction readTx = second.beginTransaction();
            assertEquals(0, second.find(FtsNote.class, null, "журнал", 50, readTx).size(),
                    "the per-instance manager must not leak across the storages");
            second.rollbackTransaction(readTx);
        } finally {
            first.shutdown();
            second.shutdown();
        }
    }

            @Test
    @DisplayName("двойной reopen: rebuild-at-open идемпотентен")
    public void reopenTwiceStable() throws Exception {
        final IXdFileStorage first = storage("twice");
        try {
            final IXdStorageTransaction tx = first.beginTransaction();
            first.save(new FtsNote("note-1", "восстановление журнала"));
            first.commitTransaction(tx);
        } finally {
            first.shutdown();
        }

        IXdFileStorage second = storage("twice");
        try {
            final IXdStorageTransaction readTx = second.beginTransaction();
            assertEquals(1, second.find(FtsNote.class, null, "восстановление", 50, readTx).size());
            second.rollbackTransaction(readTx);
        } finally {
            second.shutdown();
        }

        IXdFileStorage third = storage("twice");
        try {
            final IXdStorageTransaction readTx = third.beginTransaction();
            assertEquals(1, third.find(FtsNote.class, null, "восстановление", 50, readTx).size(),
                    "the reopen idempotent: no phantom, no loss");
            third.rollbackTransaction(readTx);
        } finally {
            third.shutdown();
        }
    }

    @Test
    @DisplayName("статус: MISSING на свежей базе → BUILT после save, счётчик честный")
    public void statusLifecycle() throws Exception {
        final IXdFileStorage storage = storage("status");
        try {
            assertEquals(io.github.xdstorage.fts.XdStorageFullTextStatus.State.MISSING,
                    storage.fullTextStatus(FtsNote.class).getState(),
                    "the fresh base = no trie");

            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал"));
            storage.save(new FtsNote("note-2", "чекпоинт"));
            storage.commitTransaction(tx);

            final io.github.xdstorage.fts.XdStorageFullTextStatus status =
                    storage.fullTextStatus(FtsNote.class);
            assertEquals(io.github.xdstorage.fts.XdStorageFullTextStatus.State.BUILT, status.getState());
            assertEquals(2, status.getDocumentCount(), "the distinct documents of the class");
            assertTrue(status.getFields().contains("text"), "the annotated fields listed");
        } finally {
            storage.shutdown();
        }
    }

    /** The FTS-entity fixture: the annotated String field. */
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
}
