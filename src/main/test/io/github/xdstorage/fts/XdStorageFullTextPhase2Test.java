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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 47 FTS phase-2 (the maintainer's «Нужно сделать! Это хорошие фичи»): the
 * Damerau-fuzzy with the length tiers, the BM25 scoring (the tf-monotone),
 * the best-field attribution — all query-time over the v2.1 catalogue.
 */
@DisplayName("47 FTS phase-2: fuzzy + BM25 + per-field")
public class XdStorageFullTextPhase2Test {

    @TempDir
    Path temp;

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-p2-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    /** The fixture: the description + the body, both FTS. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class P2Note {
        @XdStorageObjectId
        private String id;
        private String slug;
        @XdStorageFullTextSearchField
        private String description;
        @XdStorageFullTextSearchField
        private String body;

        public P2Note() {
        }

        public P2Note(final String id, final String slug, final String description, final String body) {
            this.id = id;
            this.slug = slug;
            this.description = description;
            this.body = body;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(final String slug) { this.slug = slug; }
        public String getDescription() { return description; }
        public void setDescription(final String description) { this.description = description; }
        public String getBody() { return body; }
        public void setBody(final String body) { this.body = body; }
    }

    @Test
    @DisplayName("fuzzy: опечатка (6 букв, 1 правка) находит, маркер fuzzy=true")
    public void typoFindsWithFuzzyMarker() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new P2Note("note-1", "n1", "Восстановление журнала после сбоя", "тело"));
            storage.commitTransaction(tx);

            // «восстоновление» = 6+ chars, 1 edit from «восстановление» → the root «восстановлен»
            final IXdStorageTransaction readTx = storage.beginTransaction();
            final XdStorageStringTermsHit hit = storage.find(P2Note.class, null, "восстоновление", 10, readTx)
                    .iterator().next();
            storage.rollbackTransaction(readTx);

            assertEquals("note-1", hit.getObjectId(), "the typo finds the note");
            assertTrue(hit.isFuzzy(), "the fuzzy marker = true");
            assertTrue(hit.getWords().contains("восстановлен"), "the matched root named");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("fuzzy-дисциплина: короткое слово (≤4) с 1 правкой НЕ матчится")
    public void shortStaysExact() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new P2Note("note-1", "n1", "журнал учёта", "тело"));
            storage.commitTransaction(tx);

            // «журнал» → «журнао» = 5 chars, 1 edit → tier=1 → matches
            // «журн» = 4 chars vs «журна» = 1 edit → tier=0 → EXACT only → no match
            final IXdStorageTransaction readTx = storage.beginTransaction();
            final int withFive = storage.find(P2Note.class, null, "журнао", 10, readTx).size();
            final int withFour = storage.find(P2Note.class, null, "журна", 10, readTx).size();
            storage.rollbackTransaction(readTx);

            assertEquals(1, withFive, "5 chars + 1 edit = the fuzzy tier allows");
            assertEquals(0, withFour, "4 chars = exact only (the tier 0)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("чистый запрос: fuzzy=false")
    public void exactQueryNotFuzzy() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new P2Note("note-1", "n1", "восстановление журнала", "тело"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final XdStorageStringTermsHit hit = storage.find(P2Note.class, null, "восстановление", 10, readTx)
                    .iterator().next();
            storage.rollbackTransaction(readTx);
            assertFalse(hit.isFuzzy(), "the exact = not fuzzy");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("BM25: больше вхождений корня = выше ранг и больший score")
    public void bm25MonotoneInTf() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final StringBuilder many = new StringBuilder();
            for (int i = 0; i < 5; i++) {
                many.append("журнал упоминается раз номер ").append(i).append(". ");
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new P2Note("tf-5", "tf5", many.toString(), "без слова"));
            storage.save(new P2Note("tf-1", "tf1", "журнал один раз", "тоже без"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final java.util.List<XdStorageStringTermsHit> hits = new java.util.ArrayList<>(
                    storage.find(P2Note.class, null, "журнал", 10, readTx));
            storage.rollbackTransaction(readTx);

            assertEquals(2, hits.size());
            assertEquals("tf-5", hits.get(0).getObjectId(),
                    "the tf-5 doc ranks first (the BM25 monotone in tf)");
            assertTrue(hits.get(0).getScore() > hits.get(1).getScore(),
                    "the score monotone: " + hits.get(0).getScore() + " > " + hits.get(1).getScore());
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("per-field: матч в body → field=body; в description → field=description")
    public void bestFieldAttribution() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new P2Note("body-note", "bn", "нейтральное описание", "чекпоинт пишется в журнал"));
            storage.save(new P2Note("desc-note", "dn", "чекпоинт в описании", "никаких совпадений тут"));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final XdStorageStringTermsHit bodyHit = storage.find(P2Note.class, null, "чекпоинт", 10, readTx)
                    .stream().filter(h -> "body-note".equals(h.getObjectId())).findFirst().get();
            final XdStorageStringTermsHit descHit = storage.find(P2Note.class, null, "чекпоинт", 10, readTx)
                    .stream().filter(h -> "desc-note".equals(h.getObjectId())).findFirst().get();
            storage.rollbackTransaction(readTx);

            assertEquals("body", bodyHit.getField(), "the body-only match = body");
            assertEquals("description", descHit.getField(), "the description-only match = description");
        } finally {
            storage.shutdown();
        }
    }
}
