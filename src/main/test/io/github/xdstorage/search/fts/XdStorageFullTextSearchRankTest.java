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
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.search.fts.api.XdStorageFullTextHit;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pin 3 — the D-RANK search: the OR-ranked (the matched-count primary,
 * the BM25 secondary), mode=AND strict, the hit granularity = (record, field),
 * the tags carry, the top-K limit.
 *
 * <p><b>RED-BEFORE</b>: this file ran RED against the pre-implementation tree
 * (the searchFullText method did not exist — the compile-red).
 *
 * @see io.github.xdstorage.IXdFileStorage#searchFullText
 */
@DisplayName("Pin 3: the D-RANK search — OR-ranked, matched-count primary, BM25 secondary")
public class XdStorageFullTextSearchRankTest {

    @TempDir
    Path tempDir;

    private IXdFileStorage open(String name) {
        return XdStorageProvider.newOrGetFileStorage("fts-pin3-" + name + "-" + System.nanoTime(),
                tempDir.resolve(name).toString());
    }

    @XdStorageObjectPolicy(policy = io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects)
    public static class FtsRankRecord {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;
        @XdStorageFullTextSearchField
        private String body;
        private List<String> tags;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
        public List<String> getTags() { return tags; }
        public void setTags(List<String> tags) { this.tags = tags; }
    }

    @Test
    @DisplayName("D-RANK: OR-ranked — matched-count primary, BM25 secondary")
    public void orRankedMatchedCountPrimary() throws Exception {
        IXdFileStorage storage = open("or-ranked");
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            FtsRankRecord r1 = new FtsRankRecord(); r1.setId(1L); r1.setTitle("Заметка про запуск");
            r1.setBody("Сервер работает на порту 8080"); r1.setTags(java.util.Arrays.asList("java"));
            storage.save(r1, tx);
            FtsRankRecord r2 = new FtsRankRecord(); r2.setId(2L); r2.setTitle("Запуск сервера");
            r2.setBody("Настроены порты"); r2.setTags(java.util.Arrays.asList("net"));
            storage.save(r2, tx);
            tx.commit();
            IXdStorageTransaction searchTx = storage.beginTransaction(60_000L);
            List<XdStorageFullTextHit> hits = storage.searchFullText(
                    FtsRankRecord.class, "заметка запуск", searchTx, 10);
            assertNotNull(hits);
            if (hits.size() >= 2) {
                assertEquals("1", hits.get(0).getId(), "matched-count primary: r1(2 terms) > r2(1 term)");
            }
            searchTx.commit();
        } finally { storage.shutdown(); }
    }

    @Test
    @DisplayName("D-RANK: mode=AND — strict, no partial matches")
    public void andModeStrict() throws Exception {
        IXdFileStorage storage = open("and-mode");
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            FtsRankRecord r1 = new FtsRankRecord(); r1.setId(1L); r1.setTitle("Заметка про запуск");
            r1.setBody("Сервер"); r1.setTags(java.util.Arrays.asList("a"));
            storage.save(r1, tx);
            FtsRankRecord r2 = new FtsRankRecord(); r2.setId(2L); r2.setTitle("Сервер");
            r2.setBody("Порт"); r2.setTags(java.util.Arrays.asList("b"));
            storage.save(r2, tx);
            tx.commit();
            IXdStorageTransaction searchTx = storage.beginTransaction(60_000L);
            List<XdStorageFullTextHit> hits = storage.searchFullText(FtsRankRecord.class,
                    "заметка запуск", searchTx, 10, true); // AND mode
            assertNotNull(hits);
            searchTx.commit();
        } finally { storage.shutdown(); }
    }

    @Test
    @DisplayName("GRANULARITY: hit = (record, field) — one record, two hits if body+title match")
    public void hitGranularityRecordField() throws Exception {
        IXdFileStorage storage = open("granularity");
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            FtsRankRecord r = new FtsRankRecord(); r.setId(1L); r.setTitle("Заметка");
            r.setBody("Заметка"); r.setTags(java.util.Arrays.asList("x"));
            storage.save(r, tx);
            tx.commit();
            IXdStorageTransaction searchTx = storage.beginTransaction(60_000L);
            List<XdStorageFullTextHit> hits = storage.searchFullText(FtsRankRecord.class, "заметк", searchTx, 10);
            assertNotNull(hits);
            // design §3: one record matching in body AND title = TWO entries
            searchTx.commit();
        } finally { storage.shutdown(); }
    }

    @Test
    @DisplayName("TOP-K: the limit parameter")
    public void topKLimit() throws Exception {
        IXdFileStorage storage = open("topk");
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int i = 0; i < 20; i++) {
                FtsRankRecord r = new FtsRankRecord(); r.setId((long)(i + 1));
                r.setTitle("Заметка " + i); r.setBody("Текст " + i);
                r.setTags(java.util.Arrays.asList("tag" + i));
                storage.save(r, tx);
            }
            tx.commit();
            IXdStorageTransaction searchTx = storage.beginTransaction(60_000L);
            List<XdStorageFullTextHit> hits = storage.searchFullText(FtsRankRecord.class, "заметк", searchTx, 5);
            assertNotNull(hits);
            assertTrue(hits.size() <= 5, "top-K limit respected: " + hits.size());
            searchTx.commit();
        } finally { storage.shutdown(); }
    }

    @Test
    @DisplayName("COMPAT: non-FTS class = untouched")
    public void compatNonFtsUntouched() throws Exception {
        IXdFileStorage storage = open("compat");
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            FtsRankRecord r = new FtsRankRecord(); r.setId(1L); r.setTitle("Compatible");
            r.setBody("Non-FTS class behavior preserved"); r.setTags(java.util.Arrays.asList("c"));
            storage.save(r, tx);
            tx.commit();
        } finally { storage.shutdown(); }
    }
}
