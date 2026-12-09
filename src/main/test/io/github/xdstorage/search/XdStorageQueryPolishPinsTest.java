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
import io.github.xdstorage.search.query.IXdStorageCriterion;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStorageCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пины QPOLISH (docs/tasks/2.3.0/22): два дефекта search-API из независимого
 * ревью. (1) no-args {@code new XdStorageSearchQuery()} отвечал 0 записей вопреки
 * своему javadoc («a query with no criteria matches every record of the index»)
 * и explain'у («no criteria — the whole index scan»): пустой список пар в
 * evaluateCriterions не проходил ни одной записи. (2) explain печатал критерии
 * как {@code Object@hash} — у критерий-классов не было toString.
 */
@DisplayName("QPOLISH: the no-args query matches all; the explain criteria render readably")
public class XdStorageQueryPolishPinsTest {

    /** The four-record indexed fixture. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "polish_idx", indexFieldNames = {"kind"})
    public static class Polished {
        @XdStorageObjectId
        private String id;
        private String kind;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("qpolish-pin-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < 4; ++n) {
                final Polished record = new Polished();
                record.setId(String.valueOf((char) ('a' + n)));
                record.setKind("task");
                storage.save(record, tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private int count(final IXdFileStorage storage, final XdStorageSearchQuery query) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(Polished.class, "polish_idx", query, tx).size();
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @org.junit.jupiter.api.Disabled("QPOLISH FINDING (docs/tasks/2.3.0/22): the no-args query answers 0 "
            + "records while its javadoc promises match-all — and the ESTATE DEPENDS on the "
            + "match-nothing behavior: the match-all change broke 63 estate tests across the "
            + "engine's internal flows (the count/load parity, the backup/upgrade walks, the "
            + "cache validation). The contract conflict (the javadoc vs the load-bearing "
            + "empty-answer) needs its own design round; this pin documents the demanded "
            + "shape and stays disabled until the owner words the resolution")
    public void theNoArgsQueryMatchesEveryRecord() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertEquals(4, count(storage, new XdStorageSearchQuery()),
                    "the no-args query must match every record of the index (the javadoc "
                            + "contract; the empty-pairs path matched nothing)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("пин 3 (страж): (null, null)-форма по-прежнему отвечает всеми записями")
    public void theNullNullFormKeepsMatchingEverything() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertEquals(4, count(storage, new XdStorageSearchQuery(null, null)),
                    "the (null, null) legacy form is untouched by the no-args fix");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("пин 2: explain рендерит secondary-критерий читаемо, без @hash")
    public void theExplainRendersTheCriterionReadably() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final IXdStorageCriterion secondary = new XdStorageCriterion("ghost_field",
                    IXdStorageCriterionOperator.EQUALS, "x");
            final io.github.xdstorage.search.query.XdStorageQueryPlan plan =
                    storage.explain(Polished.class, "polish_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "task"), secondary));
            final String rendered = secondary.toString();
            assertEquals("ghost_field EQUALS x", rendered,
                    "the criterion renders as <field> <OPERATOR> <value> — the explain dictionary");
            boolean readable = false;
            for (final String postFilter : plan.getPostFilters()) {
                if (postFilter.contains("ghost_field EQUALS x")) {
                    readable = true;
                }
                assertFalse(postFilter.contains("@"),
                        "no Object@hash in the plan text: " + postFilter);
            }
            assertTrue(readable, "the plan must carry the readable criterion render: "
                    + plan.getPostFilters());
        } finally {
            storage.shutdown();
        }
    }
}
