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
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.docs.ChildJoinProject;
import io.github.xdstorage.docs.ChildJoinStatus;
import io.github.xdstorage.docs.ChildJoinTask;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.IXdStorageChildCriterionOperator;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStorageChildCriterion;
import io.github.xdstorage.search.query.XdStorageNullCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageQueryPlan;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * APPASKS A-5 (docs/tasks/2.3.0/12): the null-criterion search. The null-valued
 * records are NOT in the index by construction (the write side skips the null
 * keys) — no query form could reach them, so the rogues/interstellar stayed
 * invisible. The standalone {@code XdStorageNullCriterion} answers honestly:
 * <b>IS NULL</b> = the null scan (the class data read + the field filter — the
 * null values are not indexed, the explain labels it {@code NULL_SCAN}); <b>IS
 * NOT NULL</b> over a declared index field = the full index walk (every indexed
 * record carries a value — the explain marks the walk); over an undeclared field
 * = the honest scan. The child join gains the same pair: the absent copies ARE
 * the null (the records without the child answer IS NULL). TDD: this file ran
 * RED against the pre-implementation tree (the criterion class did not exist —
 * the compile-red).
 */
@DisplayName("APPASKS A-5: IS NULL = the honest null scan; IS NOT NULL = the indexed walk; the child absence = null")
public class XdStorageNullCriterionTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_name", indexFieldNames = {"name"})
    public static class NullableNote {
        @XdStorageObjectId
        private Long id;
        private String name;
        private String body;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
        public String getBody() { return body; }
        public void setBody(final String body) { this.body = body; }
    }

    @TempDir
    Path temp;

    /** id-0 alpha/x; id-1 null/null; id-2 beta/null; id-3 null/y. */
    private IXdFileStorage seeded(final String name) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("null-crit-" + name
                + "-" + System.nanoTime(), temp.resolve(name).toString());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(note(0L, "alpha", "x"), tx);
            storage.save(note(1L, null, null), tx);
            storage.save(note(2L, "beta", null), tx);
            storage.save(note(3L, null, "y"), tx);
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private NullableNote note(final Long id, final String name, final String body) {
        final NullableNote n = new NullableNote();
        n.setId(id);
        n.setName(name);
        n.setBody(body);
        return n;
    }

    private List<Long> ids(final IXdFileStorage storage, final XdStorageSearchQuery query) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Long> found = new ArrayList<Long>();
            for (final NullableNote n : storage.load(NullableNote.class, "by_name", query, tx)) {
                found.add(n.getId());
            }
            Collections.sort(found);
            return found;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("IS NULL по индексному полю: null-записи найдены сканом; explain содержит NULL_SCAN")
    public void isNullScanFindsTheUnindexedRecords() throws Exception {
        final IXdFileStorage storage = seeded("isnull");
        try {
            final List<Long> found = ids(storage, new XdStorageSearchQuery(null,
                    new XdStorageNullCriterion("name", false)));
            assertEquals(java.util.Arrays.asList(1L, 3L), found,
                    "IS NULL finds the records the index cannot see (the null keys are not indexed)");
            final XdStorageQueryPlan plan = storage.explain(NullableNote.class, "by_name",
                    new XdStorageSearchQuery(null, new XdStorageNullCriterion("name", false)));
            String text = "";
            for (final String step : plan.getSteps()) {
                text += step + "\n";
            }
            assertTrue(text.contains("NULL_SCAN"), "the explain labels the null scan: " + text);
            // the count executor shares the routing
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                assertEquals(2L, storage.count(NullableNote.class, "by_name",
                        new XdStorageSearchQuery(null, new XdStorageNullCriterion("name", false)), tx));
                storage.rollbackTransaction(tx);
            } catch (final Exception countFailure) {
                storage.rollbackTransaction(tx);
                throw countFailure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("IS NOT NULL по индексному полю: через walk; explain маркирует walk")
    public void isNotNullWalksTheIndex() throws Exception {
        final IXdFileStorage storage = seeded("isnotnull");
        try {
            final List<Long> found = ids(storage, new XdStorageSearchQuery(null,
                    new XdStorageNullCriterion("name", true)));
            assertEquals(java.util.Arrays.asList(0L, 2L), found,
                    "IS NOT NULL answers the indexed (non-null) records");
            final XdStorageQueryPlan plan = storage.explain(NullableNote.class, "by_name",
                    new XdStorageSearchQuery(null, new XdStorageNullCriterion("name", true)));
            String text = "";
            for (final String step : plan.getSteps()) {
                text += step + "\n";
            }
            assertTrue(text.contains("IS NOT NULL") && (text.contains("INDEX_RANGE_WALK") || text.contains("WALK")),
                    "the explain marks the walk: " + text);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("не-индексное поле: оба направления = честный скан")
    public void undeclaredFieldScansBothDirections() throws Exception {
        final IXdFileStorage storage = seeded("unindexed");
        try {
            assertEquals(java.util.Arrays.asList(1L, 2L), ids(storage, new XdStorageSearchQuery(null,
                    new XdStorageNullCriterion("body", false))), "body IS NULL = id-1 and id-2");
            assertEquals(java.util.Arrays.asList(0L, 3L), ids(storage, new XdStorageSearchQuery(null,
                    new XdStorageNullCriterion("body", true))), "body IS NOT NULL = id-0 and id-3");
            final XdStorageQueryPlan plan = storage.explain(NullableNote.class, "by_name",
                    new XdStorageSearchQuery(null, new XdStorageNullCriterion("body", true)));
            String text = "";
            for (final String step : plan.getSteps()) {
                text += step + "\n";
            }
            assertTrue(text.contains("NULL_SCAN"), "the undeclared-field direction is the honest scan: " + text);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("регресс: EQUALS(null) по первичному полю отвечает null-записями (найденный контракт)")
    public void equalsNullAnswersTheNullKeyedRecords() throws Exception {
        final IXdFileStorage storage = seeded("equals");
        try {
            // THE FOUND CONTRACT: the primary-field null keys ARE in the tree (the
            // pre-existing seek answers them) — the guide §7's "not in the index" is
            // precise for the SECONDARY fields, not the primary. The A-5 criterion's
            // value = the honest plan labels (NULL_SCAN / the walk) + the reach into
            // the secondary and the unindexed fields the seek cannot serve.
            assertEquals(java.util.Arrays.asList(1L, 3L), ids(storage, new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, null), null)),
                    "the null-key seek answers the null-keyed records (the pre-existing contract)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("child-путь: IS NULL на child-копии = записи без этой копии")
    public void childAbsenceAnswersIsNull() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("null-crit-child-"
                + System.nanoTime(), temp.resolve("child").toString());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                final ChildJoinProject withPoints = new ChildJoinProject();
                withPoints.setId(1L);
                withPoints.setName("with-points");
                final ChildJoinTask t1 = new ChildJoinTask();
                t1.setId(10L);
                t1.setTitle("a");
                t1.setStatus(ChildJoinStatus.OPEN);
                t1.setPoints(10L);
                withPoints.addTask(t1);
                storage.save(withPoints, tx);
                final ChildJoinProject withNullPoints = new ChildJoinProject();
                withNullPoints.setId(2L);
                withNullPoints.setName("null-points");
                final ChildJoinTask t2 = new ChildJoinTask();
                t2.setId(20L);
                t2.setTitle("b");
                t2.setStatus(ChildJoinStatus.OPEN);
                t2.setPoints(null);
                withNullPoints.addTask(t2);
                storage.save(withNullPoints, tx);
                final ChildJoinProject childless = new ChildJoinProject();
                childless.setId(3L);
                childless.setName("childless");
                storage.save(childless, tx);
                storage.commitTransaction(tx);
            } catch (final Exception seedFailure) {
                storage.rollbackTransaction(tx);
                throw seedFailure;
            }
            final IXdStorageTransaction read = storage.beginTransaction(60_000L);
            try {
                assertEquals(2, storage.load(ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null,
                                new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                                        IXdStorageChildCriterionOperator.IS_NULL, null)), read).size(),
                        "IS NULL = the null-points copy AND the childless project (the absence = null)");
                assertEquals(1, storage.load(ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null,
                                new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                                        IXdStorageChildCriterionOperator.IS_NOT_NULL, null)), read).size(),
                        "IS NOT NULL = the copy with a value present");
                storage.rollbackTransaction(read);
            } catch (final Exception readFailure) {
                storage.rollbackTransaction(read);
                throw readFailure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("неизвестное поле = отказ, именующий класс и поле")
    public void unknownFieldRefusesNamingClassAndField() throws Exception {
        final IXdFileStorage storage = seeded("unknown");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageException refused = assertThrows(XdStorageException.class,
                    () -> storage.load(NullableNote.class, "by_name", new XdStorageSearchQuery(null,
                            new XdStorageNullCriterion("nonexistent", false)), tx),
                    "the unknown null-criterion field refuses");
            try {
                assertTrue(refused.getMessage().contains("nonexistent")
                                && refused.getMessage().contains("NullableNote"),
                        "the refusal names the class and the field: " + refused.getMessage());
            } finally {
                storage.rollbackTransaction(tx);
            }
        } finally {
            storage.shutdown();
        }
    }
}
