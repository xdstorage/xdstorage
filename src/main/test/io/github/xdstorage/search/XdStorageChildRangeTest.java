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
import io.github.xdstorage.docs.ChildJoinProject;
import io.github.xdstorage.docs.ChildJoinStatus;
import io.github.xdstorage.docs.ChildJoinTask;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageChildCriterionOperator;
import io.github.xdstorage.search.query.XdStorageChildCriterion;
import io.github.xdstorage.search.query.XdStorageQueryPlan;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CHILDRANGE (docs/tasks/2.3.0/02): the range/IN operators through the child join.
 * The child copies live INSIDE the parent's index record (the flattened-copy model)
 * — there is no child-side tree to walk, so IN and GT/GTE/LT/LTE/BETWEEN evaluate
 * as the PER-RECORD FILTER over the copies (the scan-shaped semantics, labeled
 * honestly by explain()); the null copies never pass (the range-operator contract
 * mirrored); the EQUALS ladder is untouched. TDD: this file ran RED against the
 * pre-implementation tree (the operators did not exist — the compile-red) before
 * the engine moved.
 */
@DisplayName("CHILDRANGE 02: IN and the range family through the child join — the per-record filters over the copies")
public class XdStorageChildRangeTest {

    @TempDir
    Path folder;

    /** The three projects: p1 = 10/alpha/OPEN/10 + 11/alpha/CLOSED/20 + 12/beta/OPEN/30;
     *  p2 = 20/gamma/OPEN/40; p3 = 30/delta/OPEN/null (the null-copy cell). */
    private IXdFileStorage seeded(final String name) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("child-range-" + name,
                folder.resolve(name).toString());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final ChildJoinProject p1 = new ChildJoinProject();
            p1.setId(1L);
            p1.setName("proj-a");
            p1.addTask(task(10L, "alpha", ChildJoinStatus.OPEN, 10L));
            p1.addTask(task(11L, "alpha", ChildJoinStatus.CLOSED, 20L));
            p1.addTask(task(12L, "beta", ChildJoinStatus.OPEN, 30L));
            storage.save(p1, tx);
            final ChildJoinProject p2 = new ChildJoinProject();
            p2.setId(2L);
            p2.setName("proj-b");
            p2.addTask(task(20L, "gamma", ChildJoinStatus.OPEN, 40L));
            storage.save(p2, tx);
            final ChildJoinProject p3 = new ChildJoinProject();
            p3.setId(3L);
            p3.setName("proj-c");
            p3.addTask(task(30L, "delta", ChildJoinStatus.OPEN, null));
            storage.save(p3, tx);
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private ChildJoinTask task(final Long id, final String title, final ChildJoinStatus status,
            final Long points) {
        final ChildJoinTask t = new ChildJoinTask();
        t.setId(id);
        t.setTitle(title);
        t.setStatus(status);
        t.setPoints(points);
        return t;
    }

    private int joinProjects(final IXdFileStorage st, final XdStorageChildCriterion crit) throws Exception {
        final IXdStorageTransaction tx = st.beginTransaction(60_000L);
        try {
            return st.load(ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null, crit), tx).size();
        } finally {
            tx.rollback();
        }
    }

    private XdStorageChildCriterion childTaskCriterion(final String fieldName,
            final IXdStorageChildCriterionOperator operator, final Object value) {
        return new XdStorageChildCriterion("tasks", ChildJoinTask.class, fieldName, operator, value);
    }

    @Test
    @DisplayName("IN через join: статус ∈ (OPEN, CLOSED) = оба; ∈ (CLOSED) = один")
    public void inThroughJoinAnswersTheMembership() throws Exception {
        final IXdFileStorage storage = seeded("in");
        try {
            assertEquals(3, joinProjects(storage, childTaskCriterion("status",
                            IXdStorageChildCriterionOperator.IN, Arrays.asList(ChildJoinStatus.OPEN,
                                    ChildJoinStatus.CLOSED))),
                    "the IN membership answers every project with a matching child — all three carry one");
            assertEquals(1, joinProjects(storage, childTaskCriterion("status",
                            IXdStorageChildCriterionOperator.IN,
                            Arrays.asList(ChildJoinStatus.CLOSED))),
                    "the single-element IN = the union-of-EQUALS cell");
            // the name-string elements ride the same ladder as the EQUALS join
            assertEquals(1, joinProjects(storage, childTaskCriterion("status",
                            IXdStorageChildCriterionOperator.IN, Arrays.asList("CLOSED"))),
                    "the IN elements normalize through the ladder — the name-string form answers alike");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("GT/GTE/LT/LTE по числовому child-полю: points > 10, > 30, >= 30, < 30, <= 20")
    public void rangeOperatorsAnswerOverTheCopies() throws Exception {
        final IXdFileStorage storage = seeded("range");
        try {
            assertEquals(2, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.GT, 10L)),
                    "points > 10 = p1 (20, 30) + p2 (40)");
            assertEquals(1, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.GT, 30L)),
                    "points > 30 = p2 only (40)");
            assertEquals(2, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.GTE, 30L)),
                    "points >= 30 = p1 (30) + p2 (40) — the lower bound inclusive");
            assertEquals(1, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.LT, 30L)),
                    "points < 30 = p1 (10, 20)");
            assertEquals(1, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.LTE, 20L)),
                    "points <= 20 = p1 (10, 20) — the upper bound inclusive");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("BETWEEN по child-полю: оба конца включительно — зеркально primary")
    public void betweenInclusiveOnBothEnds() throws Exception {
        final IXdFileStorage storage = seeded("between");
        try {
            assertEquals(1, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(10L, 30L))),
                    "[10..30] inclusive = p1 only (10, 20, 30; the 40 of p2 is outside)");
            assertEquals(2, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(20L, 40L))),
                    "[20..40] inclusive = p1 (20, 30) + p2 (40)");
            assertEquals(0, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(31L, 39L))),
                    "the empty window answers nothing");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("explain() маркирует child-фильтр как scan — не walk")
    public void explainLabelsTheChildFilterAsScan() throws Exception {
        final IXdFileStorage storage = seeded("explain");
        try {
            final XdStorageQueryPlan plan = storage.explain(ChildJoinProject.class, "proj_idx",
                    new XdStorageSearchQuery(null, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(10L, 30L))));
            String text = "";
            for (final String postFilter : plan.getPostFilters()) {
                text += postFilter + "\n";
            }
            assertTrue(text.contains("child filter") && text.contains("scan"),
                    "the child filter is labeled the scan honestly: " + text);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("null-копии никогда не проходят (зеркально primary-контракту)")
    public void nullCopiesNeverPass() throws Exception {
        final IXdFileStorage storage = seeded("nulls");
        try {
            // p1 (10/20/30) and p2 (40) sit inside [1..100]; p3's only child carries
            // points = null — the answer is 2, NOT 3: the null copy never passes
            assertEquals(2, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(1L, 100L))),
                    "the null points copy never satisfies BETWEEN — p3 stays out");
            // the window above every present copy: p1 max 30, p2 max 40, p3 = null —
            // the answer 0 proves the null copy passed nothing
            assertEquals(0, joinProjects(storage, childTaskCriterion("points",
                            IXdStorageChildCriterionOperator.GT, 100L)),
                    "no copy exceeds 100 — the null copy contributes nothing");
            // the same p3 child's STATUS is present — the IN on another field answers
            assertEquals(3, joinProjects(storage, childTaskCriterion("status",
                            IXdStorageChildCriterionOperator.IN, Arrays.asList(ChildJoinStatus.OPEN))),
                    "the null in ONE field does not disable the other fields' filters");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("регресс: EQUALS через join не сломан (контант и name-строка)")
    public void equalsJoinStaysGreen() throws Exception {
        final IXdFileStorage storage = seeded("equals");
        try {
            assertEquals(1, joinProjects(storage, childTaskCriterion("title",
                            IXdStorageChildCriterionOperator.EQUALS, "alpha")),
                    "the EQUALS join answers p1 (two alpha children, deduped once)");
            assertEquals(1, joinProjects(storage, childTaskCriterion("status",
                            IXdStorageChildCriterionOperator.EQUALS, ChildJoinStatus.CLOSED)),
                    "the EQUALS enum-constant join answers p1");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("необъявленное child-поле = громкий отказ — новые операторы ride the same gate")
    public void undeclaredChildFieldRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seeded("gate");
        try {
            final XdStorageException refused = assertThrows(XdStorageException.class,
                    () -> joinProjects(storage, childTaskCriterion("nonexistent",
                            IXdStorageChildCriterionOperator.GT, 1L)),
                    "the new operator rides the 76 declaration gate");
            assertTrue(refused.getMessage().contains("undeclared")
                            && refused.getMessage().contains("nonexistent"),
                    "the refusal names the undeclared field: " + refused.getMessage());
        } finally {
            storage.shutdown();
        }
    }
}
