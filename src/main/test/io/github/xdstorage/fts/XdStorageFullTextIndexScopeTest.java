/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 you may not use
 * this file except in compliance with the License.
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * FTS по имени индекса (2026-12-18, «FTS по какому-то конкретному индексу не
 * умеет искать»): фасадный find(cl, indexName, ...) принимал indexName и молча
 * игнорировал его («reserved for the multi-index future»), а атрибут index
 * аннотации собирался в метаданные и никогда не читался. КОНТРАКТ: indexName
 * скоупит выдачу — хит остаётся, только когда СОвпавший (matched) документ
 * имеет совпадение в поле, принадлежащем запрошенному индексу; null/пусто =
 * все индексы (прежнее поведение).
 */
@DisplayName("FTS: скоуп выдачи по имени индекса")
public class XdStorageFullTextIndexScopeTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class DualNote {
        @XdStorageObjectId
        private String id;

        @XdStorageFullTextSearchField(index = "alpha-index")
        private String alpha;

        @XdStorageFullTextSearchField(index = "beta-index")
        private String beta;

        public DualNote() {
        }

        public DualNote(final String id, final String alpha, final String beta) {
            this.id = id;
            this.alpha = alpha;
            this.beta = beta;
        }

        public String getId() {
            return id;
        }

        public void setId(final String id) {
            this.id = id;
        }

        public String getAlpha() {
            return alpha;
        }

        public void setAlpha(final String alpha) {
            this.alpha = alpha;
        }

        public String getBeta() {
            return beta;
        }

        public void setBeta(final String beta) {
            this.beta = beta;
        }
    }

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-scope-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    private void seed(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction();
        // dual-1: «гравитация» в alpha-поле; dual-2: «гравитация» в beta-поле
        storage.save(new DualNote("dual-1", "гравитация и чекпоинт", "другая тема"));
        storage.save(new DualNote("dual-2", "другая тема", "гравитация и орбита"));
        storage.commitTransaction(tx);
    }

    private List<String> hitIds(final Collection<XdStorageStringTermsHit> hits) {
        return hits.stream().map(h -> String.valueOf(h.getObjectId())).sorted()
                .collect(Collectors.toList());
    }

    @Test
    @DisplayName("indexName скоупит: слово из чужого индекса не протекает")
    public void indexNameScopesTheAnswers() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seed(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("dual-1"),
                    hitIds(storage.find(DualNote.class, "alpha-index", "гравитация", 50, readTx)),
                    "alpha-scope: совпадение живёт в alpha-поле только у dual-1");
            assertEquals(Arrays.asList("dual-2"),
                    hitIds(storage.find(DualNote.class, "beta-index", "гравитация", 50, readTx)),
                    "beta-scope: совпадение живёт в beta-поле только у dual-2");
            assertEquals(Arrays.asList("dual-1", "dual-2"),
                    hitIds(storage.find(DualNote.class, null, "гравитация", 50, readTx)),
                    "null = все индексы (прежнее поведение)");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("пустое имя = все индексы; неизвестное имя = пустой ответ")
    public void blankMeansAllAndUnknownMeansNone() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            seed(storage);
            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("dual-1", "dual-2"),
                    hitIds(storage.find(DualNote.class, "  ", "гравитация", 50, readTx)),
                    "blank = без фильтра");
            assertEquals(Arrays.asList(),
                    hitIds(storage.find(DualNote.class, "missing-index", "гравитация", 50, readTx)),
                    "неизвестный индекс = ничего");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }
}
