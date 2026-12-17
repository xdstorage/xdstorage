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
import io.github.xdstorage.exceptions.XdStorageException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 47 FTS: the search semantics pack on the real storage — the OR/AND query
 * modes, the limit, the class filter, the stem-based recall, the stop-word
 * queries. The fixtures reuse the round-trip's shapes (the engine metadata =
 * JVM-shared per class).
 */
@DisplayName("47 FTS: семантика поиска")
public class XdStorageFullTextSearchTest {

    @TempDir
    Path temp;

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-search-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    private void seedNotes(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction();
        storage.save(new FtsNote("note-1", "журнал и чекпоинт"));
        storage.save(new FtsNote("note-2", "журнал и recovery"));
        storage.save(new FtsNote("note-3", "другая тема"));
        storage.commitTransaction(tx);
    }

    private Collection<String> hitIds(final Collection<XdStorageStringTermsHit> hits) {
        return hits.stream().map(h -> String.valueOf(h.getObjectId())).sorted().collect(Collectors.toList());
    }

    @Test
    @DisplayName("многословный запрос (OR по умолчанию): союз заметок по любому слову")
    public void multiWordQueryIsOrByDefault() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seedNotes(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-1", "note-2"),
                    hitIds(storage.find(FtsNote.class, null, "журнал чекпоинт", 50, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("строгий AND (requireAllTerms): только заметка со всеми словами")
    public void strictAndRequiresAllTerms() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seedNotes(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-1"),
                    hitIds(storage.find(FtsNote.class, null, "журнал чекпоинт", 50, true, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("limit отсекает выдачу")
    public void limitCapsResults() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seedNotes(storage);
            // note-1..3 all share a word? seedNotes gives only two with «журнал» —
            // seed a third matching note via a dedicated storage
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-4", "журнал снова"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(2, storage.find(FtsNote.class, null, "журнал", 2, readTx).size(),
                    "limit=2 of 3 matching notes");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("классовый фильтр изолирует классы, null-класс отказывает громко")
    public void classFilterIsolatesAndNullRefuses() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал"));
            storage.save(new FtsDoc("doc-1", "журнал"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-1"),
                    hitIds(storage.find(FtsNote.class, null, "журнал", 50, readTx)),
                    "only the FtsNote matches through the class filter");
            assertEquals(java.util.Arrays.asList("doc-1"),
                    hitIds(storage.find(FtsDoc.class, null, "журнал", 50, readTx)),
                    "only the FtsDoc matches through the class filter");
            assertThrows(XdStorageException.class,
                    () -> storage.find(null, null, "журнал", 50, readTx),
                    "the null class = the loud contract refusal");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("стоп-словный запрос ничего не находит (термов нет)")
    public void stopWordOnlyQueryFindsNothing() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seedNotes(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(0, storage.find(FtsNote.class, null, "и", 50, readTx).size());
            assertEquals(0, storage.find(FtsNote.class, null, "the and", 50, readTx).size());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("словоформа запроса находит по общему стему (−ние/−ния)")
    public void inflectedQueryMatchesByStem() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "Восстановление журнала после сбоя"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Arrays.asList("note-1"),
                    hitIds(storage.find(FtsNote.class, null, "восстановления", 50, readTx)),
                    "the query inflection shares the stem with the document");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("непопадающий запрос = пусто, без фантомов")
    public void nonMatchingQueryIsEmpty() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seedNotes(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(0, storage.find(FtsNote.class, null, "несуществующееслово", 50, readTx).size());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("D-RANK: больше совпавших термов = выше в выдаче")
    public void orRankingPutsMoreMatchesFirst() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new FtsNote("note-1", "журнал"));
            storage.save(new FtsNote("note-2", "журнал чекпоинт восстановление"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final java.util.Iterator<XdStorageStringTermsHit> hits =
                    storage.find(FtsNote.class, null, "журнал чекпоинт восстановление", 50, readTx)
                            .iterator();
            assertEquals("note-2", hits.next().getObjectId(), "the 3-word match ranks first");
            assertEquals("note-1", hits.next().getObjectId(), "the 1-word match ranks second");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("громкий отказ регистрации: аннотация на не-String/не-коллекции-строк")
    public void loudRefusalForUnsupportedFieldType() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            final Exception refused = assertThrows(Exception.class,
                    () -> storage.save(new BadTypeNote("bad-1", java.util.Arrays.asList(1, 2, 3))));
            assertTrue(refused.getMessage().contains("XdStorageFullTextSearchField"),
                    "the refusal names the annotation: " + refused.getMessage());
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    /** The unsupported-shape fixture: the annotation on the non-String collection. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class BadTypeNote {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private java.util.List<Integer> numbers;

        public BadTypeNote() {
        }

        public BadTypeNote(final String id, final java.util.List<Integer> numbers) {
            this.id = id;
            this.numbers = numbers;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public java.util.List<Integer> getNumbers() { return numbers; }
        public void setNumbers(final java.util.List<Integer> numbers) { this.numbers = numbers; }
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

    /** The second FTS class for the filter isolation. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class FtsDoc {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private String text;

        public FtsDoc() {
        }

        public FtsDoc(final String id, final String text) {
            this.id = id;
            this.text = text;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getText() { return text; }
        public void setText(final String text) { this.text = text; }
    }
}
