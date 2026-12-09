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
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Пин EQIN (docs/tasks/2.3.0/21): EQUALS и IN на вторичном поле нормализуют
 * enum-константу одинаково. IN шёл через лестницу compareValues (enum →
 * name-строка) и отвечал верно; EQUALS сравнивал голым equals — критерий-константа
 * enum никогда не равнялась name-строковой записи String-поля (репро ревьюера:
 * критерий State.DONE → 0 вместо 2 на четырёх записях 2×DONE/2×OPEN). Контракт
 * SEARCH-GUIDE: EQUALS отвечает и константе, и name-строке — «both forms».
 */
@DisplayName("EQIN: EQUALS and IN normalize the enum constants the same way")
public class XdStorageEqinNormalizationPinTest {

    public enum ReviewState {
        DONE, OPEN
    }

    /** The reviewer's repro shape: the String SECONDARY field holding name strings. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "eqin_idx", indexFieldNames = {"kind", "state"})
    public static class Doc {
        @XdStorageObjectId
        private String id;
        private String kind;
        private String state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public String getState() { return state; }
        public void setState(final String state) { this.state = state; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("eqin-pin-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < 4; ++n) {
                final Doc doc = new Doc();
                doc.setId(String.valueOf((char) ('a' + n)));
                doc.setKind("task");
                doc.setState(n < 2 ? "DONE" : "OPEN");
                storage.save(doc, tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private int count(final IXdFileStorage storage, final XdStoragePrimaryCriterion primary,
            final io.github.xdstorage.search.query.IXdStorageCriterion secondary) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(Doc.class, "eqin_idx", new XdStorageSearchQuery(primary, secondary),
                    tx).size();
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("EQUALS с enum-константой = 2 (было 0: строка vs константа)")
    public void equalsWithEnumConstantAnswersTheRecords() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertEquals(2, count(storage,
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "task"),
                            new io.github.xdstorage.search.query.XdStorageCriterion("state",
                                    IXdStorageCriterionOperator.EQUALS, ReviewState.DONE)),
                    "the enum-constant EQUALS on the String secondary answers the DONE records");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("контроль: IN с enum-константами = 4 (лестница IN нормализовала и раньше)")
    public void inWithEnumConstantsStaysGreen() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertEquals(4, count(storage,
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "task"),
                            new io.github.xdstorage.search.query.XdStorageCriterion("state",
                                    IXdStorageCriterionOperator.IN,
                                    Arrays.asList(ReviewState.DONE, ReviewState.OPEN))),
                    "the enum-constant IN was already normalized by the compareValues ladder");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("контроль: EQUALS name-строкой = 2 (основная форма)")
    public void equalsWithTheNameStringStaysGreen() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertEquals(2, count(storage,
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "task"),
                            new io.github.xdstorage.search.query.XdStorageCriterion("state",
                                    IXdStorageCriterionOperator.EQUALS, "DONE")),
                    "the name-string EQUALS is the primary documented form");
        } finally {
            storage.shutdown();
        }
    }
}
