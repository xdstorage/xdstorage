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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IDXPT 39 RE-SCOPE, ПОТОК B (docs/tasks/2.2.0/39): THE MIXED-TYPE SEEK pins — the
 * type-mismatched seek (a numeric criterion over a string-typed stored field, or vice
 * versa) on a REOPENED tree must NOT kill the query with the NPE from the seek
 * template's {@code toString()} (the key carries objectId=null BY CONSTRUCTION; the
 * mixed-key compare's string fallback renders it via {@code String.valueOf} — the old
 * {@code objectId.toString()} NPE'd through the numeric-coercion attempt, propagated
 * out of the query, and was even DOCUMENTED as the intentional toString contract).
 *
 * <p>THE MECHANICS (verified by the code read + the reverted-round's lead): the fast
 * path (the SearchIndexKey.compareTo) throws the CCE on the incomparable primary
 * values; the numeric coercion parses BOTH sides — the seek key renders via the
 * toString → the old NPE; the guarded render makes the parse fail cleanly (null) →
 * the string fallback compares stably. THE RESULT: the mismatched-type seek answers
 * honestly — typically EMPTY (the incomparable values match nothing numeric) —
 * never the NPE. The stable-order fallback note: the string comparison of the keys
 * orders by the key's render form (the value + the id), a CONDITIONAL order for a
 * value-ordered tree — the documented fallback semantics, not a defect.</p>
 */
@DisplayName("IDXPT B: тип-mismatched seek не роняет запрос — честный результат, оба формата")
public class XdStorageMixedTypeSeekPinTest {

    @TempDir
    Path folder;


    private void fill(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 10; i++) {
            final LabelEntity e = new LabelEntity();
            e.setId("lbl-" + i);
            e.setLabel("alpha-" + i);
            storage.save(e, tx);
        }
        storage.commitTransaction(tx);
    }

    private Collection<?> seekNumeric(final IXdFileStorage storage, final FilesFormat format,
                                      final Path db, final Long bound) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(LabelEntity.class, "label_idx",
                    new XdStorageSearchQuery(
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, bound), null), tx);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("числовой критерий по строковому полю, YAML reopen: честный пустой, не NPE")
    public void numericCriterionOverStringField_YamlReopen_HonestEmpty() throws Exception {
        final Path db = folder.resolve("yaml");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mt-y-w-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        fill(storage);
        storage.shutdown();
        // THE REOPEN (the fresh session; the search keys parse as the stabs)
        storage = XdStorageProvider.newOrGetFileStorage("mt-y-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<?> found = seekNumeric(storage, FilesFormat.YAML, db, 12345L);
            assertTrue(found.isEmpty(),
                    "the numeric criterion matches nothing in the string field — the honest empty");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("числовой критерий по строковому полю, XML reopen: честный пустой, не NPE")
    public void numericCriterionOverStringField_XmlReopen_HonestEmpty() throws Exception {
        final Path db = folder.resolve("xml");
        final io.github.xdstorage.XdStorageConfig config = io.github.xdstorage.XdStorageConfig.builder()
                .journalWrites(false).build();
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mt-x-w-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.XML, config);
        fill(storage);
        storage.shutdown();
        storage = XdStorageProvider.newOrGetFileStorage("mt-x-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.XML, config);
        try {
            final Collection<?> found = seekNumeric(storage, FilesFormat.XML, db, 12345L);
            assertTrue(found.isEmpty(), "the numeric criterion matches nothing in the string field");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("строковый критерий по строковому полю после numeric-промаха: точный матч жив")
    public void stringCriterionAfterTheNumericMiss_TheExactMatchStillServes() throws Exception {
        final Path db = folder.resolve("mixed");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mt-m-w-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        fill(storage);
        storage.shutdown();
        // the reopen, then: the numeric MISS first (the fallback path exercised), then
        // the exact string match — the fallback must not poison the subsequent seeks
        storage = XdStorageProvider.newOrGetFileStorage("mt-m-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            assertTrue(seekNumeric(storage, FilesFormat.YAML, db, 12345L).isEmpty(),
                    "the numeric miss = the honest empty");
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Collection<?> found = storage.load(LabelEntity.class, "label_idx",
                    new XdStorageSearchQuery(
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha-3"), null), tx);
            assertTrue(found.size() == 1, "the exact string match serves after the numeric miss");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }
}
