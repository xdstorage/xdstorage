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
import io.github.xdstorage.docs.ChildJoinStatus;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStorageEnumRange;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageQueryPlan;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ENUMRANGE (docs/tasks/2.3.0/01): the enum range API with the EXPLICIT order
 * contract. The tree orders the enum keys by NAME alphabetically while the enum's
 * natural compareTo orders by declaration ordinal — a range answer depends on which
 * order the caller expects, so the order is NAMED IN THE API
 * ({@code XdStorageEnumRange.byName(...)} / {@code .byOrdinal(...)} over the
 * BETWEEN operator) and the ambiguous plain-form bounds refuse loudly naming the
 * API forms. The numeric bounds over an enum tree keep the 2.2.0 loud refusal
 * (ENUMBOUNDS 73 — the genuinely foreign types). TDD: this file ran RED against
 * the pre-implementation tree (the API did not exist — the compile-red) before the
 * engine moved.
 */
@DisplayName("ENUMRANGE 01: the enum range with the explicit order — byName, byOrdinal, the loud refusals")
public class XdStorageEnumRangeTest {

    /** The declaration order (the ordinals): DRAFT=0, OPEN=1, WIP=2, DONE=3.
     *  The name-alphabetical order: DONE &lt; DRAFT &lt; OPEN &lt; WIP (the second
     *  letters: O &lt; R — DONE sorts BEFORE DRAFT). */
    public enum Stage {
        DRAFT, OPEN, WIP, DONE
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "stage_idx", indexFieldNames = {"stage"})
    public static class StageDoc {
        @XdStorageObjectId
        private String id;
        private Stage stage;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Stage getStage() { return stage; }
        public void setStage(final Stage stage) { this.stage = stage; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage seeded(final String name) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("enum-range-" + name
                        + "-" + System.nanoTime(), temp.resolve(name).toString(),
                XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Stage[] stages = {Stage.DRAFT, Stage.OPEN, Stage.WIP, Stage.DONE};
            for (int n = 0; n < stages.length; ++n) {
                final StageDoc doc = new StageDoc();
                doc.setId("id-" + n);
                doc.setStage(stages[n]);
                storage.save(doc, tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private List<String> stageIds(final IXdFileStorage storage, final XdStoragePrimaryCriterion primary)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<StageDoc> found = new ArrayList<StageDoc>(storage.load(StageDoc.class, "stage_idx",
                    new XdStorageSearchQuery(primary, null), tx));
            final List<String> ids = new ArrayList<String>();
            for (final StageDoc doc : found) {
                ids.add(doc.getId());
            }
            Collections.sort(ids);
            return ids;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    private long stageCount(final IXdFileStorage storage, final XdStoragePrimaryCriterion primary)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(StageDoc.class, "stage_idx", new XdStorageSearchQuery(primary, null), tx);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("byName: the NAME-alphabetical bounded walk — [DRAFT..OPEN] = DRAFT, DONE, OPEN (WIP sorts last)")
    public void byNameWalksTheNameOrder() throws Exception {
        final IXdFileStorage storage = seeded("byname");
        try {
            // the name order: DONE < DRAFT < OPEN < WIP (the second letters O < R).
            // [DONE..OPEN] inclusive covers DONE, DRAFT, OPEN and excludes WIP — the
            // answer a declaration-order intuition would never guess (it expects
            // {OPEN} between DONE and OPEN to be empty); the test pins the tree's
            // name order, loudly named by the API.
            final List<String> ids = stageIds(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName(Stage.DONE, Stage.OPEN)));
            assertEquals(Arrays.asList("id-0", "id-1", "id-3"), ids,
                    "byName(DONE, OPEN) = the name-alphabetical range: DONE, DRAFT, OPEN — DRAFT sorts between them");
            assertEquals(Arrays.asList("id-0", "id-1"), stageIds(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName(Stage.DRAFT, Stage.OPEN))),
                    "byName(DRAFT, OPEN) = {DRAFT, OPEN} — DONE sorts before DRAFT by name");
            // the string bounds are the same walk — one form per query, both accepted
            assertEquals(Arrays.asList("id-3"), stageIds(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName("DONE", "DONE"))),
                    "byName(DONE, DONE) = the single-name point range");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("byOrdinal: the declaration-ordinal fetch-filter — [DRAFT..DONE] = all four; [OPEN..WIP] = two")
    public void byOrdinalFiltersByTheDeclarationOrder() throws Exception {
        final IXdFileStorage storage = seeded("byordinal");
        try {
            final List<String> all = stageIds(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byOrdinal(Stage.DRAFT, Stage.DONE)));
            assertEquals(Arrays.asList("id-0", "id-1", "id-2", "id-3"), all,
                    "byOrdinal(DRAFT, DONE) = every constant of the declaration order");
            final List<String> middle = stageIds(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byOrdinal(Stage.OPEN, Stage.WIP)));
            assertEquals(Arrays.asList("id-1", "id-2"), middle,
                    "byOrdinal(OPEN, WIP) = the ordinals 1..2 — OPEN and WIP only");
            // the count executor shares the walk helpers — the same answers
            assertEquals(4L, stageCount(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byOrdinal(Stage.DRAFT, Stage.DONE))));
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("mixed bound forms refuse at construction — the message names byName/byOrdinal")
    public void mixedBoundFormsRefuseNamingTheForms() {
        // a constant on one end, a string on the other — no silent ladder guess
        final XdStorageRuntimeException byNameMixed = assertThrows(XdStorageRuntimeException.class,
                () -> XdStorageEnumRange.byName(Stage.DRAFT, "WIP"),
                "the mixed byName bounds refuse at construction");
        assertTrue(byNameMixed.getMessage().contains("byName")
                        && byNameMixed.getMessage().contains("byOrdinal"),
                "the refusal names both API forms: " + byNameMixed.getMessage());
        // a string bound has no ordinal — byOrdinal demands two constants of ONE class
        final XdStorageRuntimeException byOrdinalMixed = assertThrows(XdStorageRuntimeException.class,
                () -> XdStorageEnumRange.byOrdinal(Stage.DRAFT, "DONE"),
                "the byOrdinal string bound refuses at construction");
        assertTrue(byOrdinalMixed.getMessage().contains("byOrdinal"),
                "the refusal names the form: " + byOrdinalMixed.getMessage());
        // two different enum classes — the ordinal compare is undefined across them
        assertThrows(XdStorageRuntimeException.class,
                () -> XdStorageEnumRange.byOrdinal(Stage.DRAFT, ChildJoinStatus.OPEN),
                "the cross-class byOrdinal bounds refuse");
    }

    @Test
    @DisplayName("the plain XdStorageRange over an enum tree refuses loudly — naming the API forms")
    public void plainRangeOverEnumTreeRefusesNamingTheForms() throws Exception {
        final IXdFileStorage storage = seeded("plainrefuse");
        try {
            // the string plain form — no order named = no answer
            final Exception stringForm = assertThrows(Exception.class,
                    () -> stageCount(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("DRAFT", "WIP"))),
                    "the plain string range over an enum tree refuses");
            assertTrue(stringForm.getMessage().contains("byName") && stringForm.getMessage().contains("byOrdinal"),
                    "the refusal names the API forms: " + stringForm.getMessage());
            // the constant plain form — the same refusal
            final Exception constantForm = assertThrows(Exception.class,
                    () -> stageCount(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange(Stage.DRAFT, Stage.WIP))),
                    "the plain constant range over an enum tree refuses");
            assertTrue(constantForm.getMessage().contains("byName"),
                    "the refusal names the API forms: " + constantForm.getMessage());
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("numeric bounds over the enum tree keep the 2.2.0 loud refusal — the genuinely foreign types")
    public void numericBoundsOverEnumTreeKeepRefusing() throws Exception {
        final IXdFileStorage storage = seeded("numericrefuse");
        try {
            final Exception numeric = assertThrows(Exception.class,
                    () -> stageCount(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange(1, 3))),
                    "the numeric bounds over an enum tree refuse loudly (ENUMBOUNDS 73)");
            assertTrue(numeric.getMessage().contains("enum"),
                    "the refusal names the enum order conflict: " + numeric.getMessage());
            // the enum-range factories refuse the numeric bounds too — the construction gate
            assertThrows(XdStorageRuntimeException.class, () -> XdStorageEnumRange.byName(1, 3),
                    "the numeric byName bounds refuse at construction");
            assertThrows(XdStorageRuntimeException.class, () -> XdStorageEnumRange.byOrdinal(1, 3),
                    "the numeric byOrdinal bounds refuse at construction");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("beyond the range = empty; the degenerate (from > to) range = empty")
    public void beyondAndDegenerateRangesAnswerEmpty() throws Exception {
        final IXdFileStorage storage = seeded("beyond");
        try {
            // the names before DRAFT alphabetically — nothing
            assertEquals(Collections.emptyList(), stageIds(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName("A0", "A9"))),
                    "the name range before every stored key answers empty");
            // the ordinals beyond DONE — nothing
            assertEquals(Collections.emptyList(), stageIds(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName("X0", "Z9"))),
                    "the name range after every stored key answers empty");
            // the degenerate ordinal range: DONE(3) > OPEN(1) — the inclusive [3..1] is empty
            assertEquals(Collections.emptyList(), stageIds(storage, new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byOrdinal(Stage.DONE, Stage.OPEN))),
                    "the degenerate byOrdinal range (from > to) answers empty");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("explain(): byName = the name-ordered walk; byOrdinal = the scan-shaped ordinal filter, honestly")
    public void explainMarksThePlanHonestly() throws Exception {
        final IXdFileStorage storage = seeded("explain");
        try {
            final XdStorageQueryPlan byNamePlan = storage.explain(StageDoc.class, "stage_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName(Stage.DRAFT, Stage.OPEN)),
                            null));
            String byNameText = "";
            for (final String step : byNamePlan.getSteps()) {
                byNameText += step + "\n";
            }
            assertTrue(byNameText.contains("INDEX_RANGE_WALK") && byNameText.contains("byName"),
                    "the byName plan names the walk and the order: " + byNameText);

            final XdStorageQueryPlan byOrdinalPlan = storage.explain(StageDoc.class, "stage_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN,
                            XdStorageEnumRange.byOrdinal(Stage.DRAFT, Stage.DONE)), null));
            String byOrdinalText = "";
            for (final String step : byOrdinalPlan.getSteps()) {
                byOrdinalText += step + "\n";
            }
            assertTrue(byOrdinalText.contains("ordinal") && byOrdinalText.contains("scan-shaped"),
                    "the byOrdinal plan is honestly scan-shaped: " + byOrdinalText);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("regression: EQUALS and IN on the same enum index stay green (both forms)")
    public void equalsAndInStayGreen() throws Exception {
        final IXdFileStorage storage = seeded("regression");
        try {
            assertEquals(Collections.singletonList("id-1"), stageIds(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, Stage.OPEN)), "the EQUALS constant form");
            assertEquals(Collections.singletonList("id-1"), stageIds(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "OPEN")), "the EQUALS name form");
            assertEquals(4L, stageCount(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList(Stage.values()))),
                    "the IN constant list answers everything");
        } finally {
            storage.shutdown();
        }
    }
}
