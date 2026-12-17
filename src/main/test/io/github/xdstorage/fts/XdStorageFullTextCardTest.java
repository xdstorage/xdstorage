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
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 47 FTS v3 «карточка знаний» (the maintainer's format, 2026-12-17): the hit =
 * the compact knowledge card for the context-limited models — the id, the title
 * (the slug), the matched words with the per-document counts, the tags, the
 * sentences containing the matches. THE REASON: «не перегружать ограниченные
 * модели объемом знаний» — the body never rides the search answer.
 */
@DisplayName("47 FTS v3: карточка знаний в выдаче")
public class XdStorageFullTextCardTest {

    @TempDir
    Path temp;

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-card-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    @Test
    @DisplayName("карточка: id + заголовок(slug) + слова со счётчиками + теги + предложения")
    public void cardShapeComplete() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new CardNote("note-1", "note-1-slug",
                    "Восстановление журнала после сбоя. Журнал пишется при каждом чекпоинте. Другая тема.",
                    Arrays.asList("journal", "recovery")));
            storage.save(new CardNote("note-2", "note-2-slug",
                    "Совсем другой текст про индексы.",
                    Arrays.asList("indexes")));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final XdStorageStringTermsHit hit = storage.find(CardNote.class, null, "журнал", 10, readTx)
                    .iterator().next();
            storage.rollbackTransaction(readTx);

            assertEquals("note-1", hit.getObjectId(), "the matched note");
            assertEquals("note-1-slug", hit.getTitle(), "the slug = the title");
            // the honest per-FORM counts: the description carries «журнала», the body «Журнал» —
            // different forms of the same root, counted separately (the v3 format: which WORDS
            // matched and how many times each)
            assertEquals(Integer.valueOf(1), hit.getWordCounts().get("журнал"));
            assertEquals(Integer.valueOf(1), hit.getWordCounts().get("журнала"));
            assertEquals(Arrays.asList("journal", "recovery"), hit.getTags());
            // both matched sentences present; the non-matching «Другая тема.» filtered
            assertEquals(2, hit.getSentences().size(), "the matched sentences only");
            assertTrue(hit.getSentences().get(0).contains("Восстановление журнала")
                    || hit.getSentences().get(0).contains("Журнал пишется"),
                    "the matched sentences present");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("карточка: предложения каппируются на 5")
    public void sentencesCappedAtFive() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final StringBuilder body = new StringBuilder();
            for (int i = 1; i <= 8; i++) {
                body.append("Журнал номер ").append(i).append(" заполнен. ");
            }
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new CardNote("note-1", "note-1-slug",
                    body.toString().trim(), Arrays.asList("journal")));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final XdStorageStringTermsHit hit = storage.find(CardNote.class, null, "журнал", 10, readTx)
                    .iterator().next();
            storage.rollbackTransaction(readTx);

            assertEquals(5, hit.getSentences().size(), "the sentence cap = 5");
            assertEquals(8, hit.getWordCounts().get("журнал"), "the counts = honest regardless of the cap");
        } finally {
            storage.shutdown();
        }
    }

    /** The card fixture: the slug (the title-analog) + the tags + the FTS body. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class CardNote {
        @XdStorageObjectId
        private String id;
        private String slug;
        @XdStorageFullTextSearchField
        private String text;
        private List<String> tags;

        public CardNote() {
        }

        public CardNote(final String id, final String slug, final String text, final List<String> tags) {
            this.id = id;
            this.slug = slug;
            this.text = text;
            this.tags = tags;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(final String slug) { this.slug = slug; }
        public String getText() { return text; }
        public void setText(final String text) { this.text = text; }
        public List<String> getTags() { return tags; }
        public void setTags(final List<String> tags) { this.tags = tags; }
    }
}
