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

package io.github.xdstorage.docs;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.IXdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.IXdStorageChildCriterionOperator;
import io.github.xdstorage.search.query.XdStorageChildCriterion;
import io.github.xdstorage.search.query.XdStorageComplexCriterion;
import io.github.xdstorage.search.query.XdStorageEnumRange;
import io.github.xdstorage.search.query.XdStorageCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SRCHGUIDE 72: THE GUIDE-RUNNER — every code example of docs/SEARCH-GUIDE.md lives
 * here as a test method, and the guide quotes this file's code VERBATIM (the
 * CANYAML bar: a guide whose examples run in the suite cannot rot silently). The
 * runner demonstrates the guide's narrative; the EXHAUSTIVE semantics matrix stays
 * in SEARCHCOV 71 (XdStorageSearchCoverageMatrixTest and the sibling 70/71 classes)
 * — the two estates are two views of one truth, not duplicates. Each guide section
 * cites its pinning test by name.
 */
@DisplayName("SRCHGUIDE 72: examples of docs/SEARCH-GUIDE.md — runnable in the suite")
public class SearchGuideExamplesTest {

    // ==== The worked domain: a tiny task manager (the enum status) ====

    /** The task lifecycle — indexed by its NAME, never by the ordinal (task 70). */
    public enum TaskStatus { TODO, IN_PROGRESS, DONE }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"}, t = 16)
    public static class Task {
        @XdStorageObjectId
        private Long id;
        private String title;
        private TaskStatus status;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
        public TaskStatus getStatus() { return status; }
        public void setStatus(final TaskStatus status) { this.status = status; }
    }

    // ==== The reference domain: a document with a mixed-content code field ====

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code", "amount"}, t = 16)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        private String code;
        private Long amount;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
        public Long getAmount() { return amount; }
        public void setAmount(final Long amount) { this.amount = amount; }
    }

    @TempDir
    Path folder;

    // ==== The plumbing (quoted in the guide's "the plumbing" block) ====

    /** Every example runs inside a transaction — the count helper of the examples. */
    private long count(final IXdFileStorage storage, final Class<?> cl, final String index,
                       final io.github.xdstorage.search.query.XdStorageNullCriterion criterion) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(cl, index, new XdStorageSearchQuery(null, criterion), tx);
        } finally {
            tx.rollback();
        }
    }

    private long count(final IXdFileStorage storage, final Class<?> cl, final String index,
                       final IXdStoragePrimaryCriterion criterion) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(cl, index, new XdStorageSearchQuery(criterion, null), tx);
        } finally {
            tx.rollback();
        }
    }

    /** Every example runs inside a transaction — the find helper of the examples. */
    private <T> List<T> find(final IXdFileStorage storage, final Class<T> cl, final String index,
                             final IXdStoragePrimaryCriterion criterion) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return new ArrayList<>(storage.load(cl, index,
                    new XdStorageSearchQuery(criterion, null), tx));
        } finally {
            tx.rollback();
        }
    }

    private IXdFileStorage openDocStorage(final String sub) throws Exception {
        return XdStorageProvider.newOrGetFileStorage("guide-doc-" + sub + "-" + System.nanoTime(),
                folder.resolve(sub).toString(), 64, FilesFormat.YAML);
    }

    /** The mixed-content seed: numeric-looking codes, capitalized and lowercase words. */
    private IXdFileStorage seededDocs(final String sub) throws Exception {
        final IXdFileStorage storage = openDocStorage(sub);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final String[][] rows = {
                {"1", "100", "10"}, {"2", "alpha", "20"}, {"3", "200", "30"},
                {"4", "Alpha", "40"}, {"5", "300", "40"}, {"6", "alpha", "50"},
                {"7", "400", "60"}, {"8", "beta", "70"}};
        for (final String[] r : rows) {
            final Doc d = new Doc();
            d.setId(Long.valueOf(r[0]));
            d.setCode(r[1]);
            d.setAmount(Long.valueOf(r[2]));
            storage.save(d, tx);
        }
        storage.commitTransaction(tx);
        return storage;
    }

    /** The homogeneous numeric-string tree: only numeric-looking codes of one width. */
    private IXdFileStorage seededNumericDocs(final String sub) throws Exception {
        final IXdFileStorage storage = openDocStorage(sub);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (final long code : new long[]{100, 200, 300, 400, 500}) {
            final Doc d = new Doc();
            d.setId(code);
            d.setCode(String.valueOf(code));
            d.setAmount(code);
            storage.save(d, tx);
        }
        storage.commitTransaction(tx);
        return storage;
    }

    private IXdFileStorage openTaskStorage(final String sub) throws Exception {
        return XdStorageProvider.newOrGetFileStorage("guide-task-" + sub + "-" + System.nanoTime(),
                folder.resolve(sub).toString(), 64, FilesFormat.YAML);
    }

    private IXdFileStorage seededTasks(final String sub) throws Exception {
        final IXdFileStorage storage = openTaskStorage(sub);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        seedTasks(storage, tx);
        storage.commitTransaction(tx);
        return storage;
    }

    private void seedTasks(final IXdFileStorage storage, final IXdStorageTransaction tx)
            throws Exception {
        final Object[][] tasks = {
                {1L, "write the guide", TaskStatus.TODO},
                {2L, "review the pins", TaskStatus.TODO},
                {3L, "file the matrix", TaskStatus.IN_PROGRESS},
                {4L, "ship 2.1", TaskStatus.DONE}};
        for (final Object[] t : tasks) {
            final Task task = new Task();
            task.setId((Long) t[0]);
            task.setTitle((String) t[1]);
            task.setStatus((TaskStatus) t[2]);
            storage.save(task, tx);
        }
    }

    // ==== The query reference (§3 of the guide) ====

    @Test
    @DisplayName("EQUALS: the exact match, case-sensitive")
    public void equalsIsCaseSensitiveExactMatch() throws Exception {
        final IXdFileStorage storage = seededDocs("eq");
        try {
            // [guide: equals]
            assertEquals(2, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha")));
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "Alpha")));
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "100")));
            assertEquals(0, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "ALPHA")));
            // [guide: equals]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("RANGE on a numeric-content tree: the exact bounds semantics")
    public void rangeBoundsOnANumericTree() throws Exception {
        final IXdFileStorage storage = seededNumericDocs("range");
        try {
            // [guide: range-bounds]
            assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("200", "400"))),
                    "BETWEEN includes both bounds");
            assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GT, "200")), "GT excludes the lower bound");
            assertEquals(4, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GTE, "200")), "GTE includes the lower bound");
            assertEquals(2, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.LT, "300")), "LT excludes the upper bound");
            assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.LTE, "300")), "LTE includes the upper bound");
            // [guide: range-bounds]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a mixed-content tree walks in STRING order — the words sort after the digits")
    public void mixedTreeRangeWalksInStringOrder() throws Exception {
        final IXdFileStorage storage = seededDocs("mixed");
        try {
            // [guide: mixed-order]
            // the string order of the seeded tree:
            //   100 < 200 < 300 < 400 < Alpha < alpha < alpha < beta
            assertEquals(6, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GT, "200")),
                    "GT 200 = the string-order successors of \"200\" — digits and words alike");
            // [guide: mixed-order]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a foreign-typed EQUALS answers the honest empty — never an error")
    public void foreignTypedEqualsAnswersHonestEmpty() throws Exception {
        final IXdFileStorage storage = openDocStorage("foreign");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < 10; i++) {
                final Doc d = new Doc();
                d.setId((long) (i + 1));
                d.setCode("alpha-" + i);
                storage.save(d, tx);
            }
            storage.commitTransaction(tx);

            // [guide: foreign-typed]
            assertEquals(0, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 12345L)),
                    "a numeric bound over word-shaped strings matches nothing — the honest empty");
            assertEquals(1, find(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha-3")).size(),
                    "the exact string match still serves after the numeric miss");
            // [guide: foreign-typed]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a numeric form coerces across the storage types (the ladder's numeric pair)")
    public void numericFormMatchesAcrossTypes() throws Exception {
        final IXdFileStorage storage = seededNumericDocs("coerce");
        try {
            // [guide: numeric-coercion]
            // the tree stores the codes as STRINGS; the criterion is a Long — both
            // sides parse as numbers, so the ladder compares them numerically
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 300L)));
            // [guide: numeric-coercion]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("IN = the union of the per-value EQUALS answers")
    public void inIsTheUnionOfEquals() throws Exception {
        final IXdFileStorage storage = seededDocs("in");
        try {
            // [guide: in]
            assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList("alpha", "beta"))));
            assertEquals(2, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "alpha")));
            assertEquals(1, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "beta")));
            // [guide: in]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ORDER BY + offset/limit: the page, the LIMIT 0")
    public void orderedPageWithOffsetAndLimit() throws Exception {
        final IXdFileStorage storage = seededDocs("page");
        try {
            // [guide: paging]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageSearchQuery page2 = new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), null)
                    .orderByPrimary(false)   // false = ascending
                    .limit(2)
                    .offset(1);
            final List<Doc> docs = new ArrayList<>(storage.load(Doc.class, "code_idx", page2, tx));
            tx.rollback();
            assertEquals(2, docs.size());
            assertEquals("200", docs.get(0).getCode(), "the offset skipped the first in order");
            assertEquals("300", docs.get(1).getCode());

            final IXdStorageTransaction tx0 = storage.beginTransaction(60_000L);
            final XdStorageSearchQuery emptyPage = new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), null)
                    .orderByPrimary(false)
                    .limit(0);
            assertEquals(0, storage.load(Doc.class, "code_idx", emptyPage, tx0).size(),
                    "LIMIT 0 = the legal empty page");
            tx0.rollback();
            // [guide: paging]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("AND: the primary criterion + the secondary field criterion")
    public void andCombinesPrimaryWithFieldCriterion() throws Exception {
        final IXdFileStorage storage = seededDocs("and");
        try {
            // [guide: and]
            final XdStorageSearchQuery both = new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha"),
                    new XdStorageCriterion("amount", IXdStorageCriterionOperator.EQUALS, 20L));
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final List<Doc> docs = new ArrayList<>(storage.load(Doc.class, "code_idx", both, tx));
            tx.rollback();
            assertEquals(1, docs.size());
            assertEquals(20L, docs.get(0).getAmount());

            // the composite form: AND/OR/NOT over field criteria
            final XdStorageComplexCriterion midAmount =
                    new XdStorageComplexCriterion(new XdStorageCriterion(
                            "amount", IXdStorageCriterionOperator.GTE, 30L))
                            .and(new XdStorageCriterion("amount", IXdStorageCriterionOperator.LTE, 50L));
            final XdStorageSearchQuery composite = new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), midAmount);
            final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            final List<Doc> mids = new ArrayList<>(storage.load(Doc.class, "code_idx", composite, tx2));
            tx2.rollback();
            assertEquals(4, mids.size(), "amounts 30, 40, 40, 50");
            // [guide: and]
        } finally {
            storage.shutdown();
        }
    }

    // ==== The enum semantics (§5 of the guide) ====

    @Test
    @DisplayName("an enum criterion answers by BOTH forms: the constant and its name")
    public void enumEqualsAnswersBothForms() throws Exception {
        final IXdFileStorage storage = seededTasks("enum-eq");
        try {
            // [guide: enum-equals]
            assertEquals(2, find(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
                    "the enum constant form");
            assertEquals(2, find(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "TODO")).size(),
                    "the name-string form — the same records");
            // [guide: enum-equals]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the enum bounds beyond EQUALS: IN answers both forms, RANGE refuses loudly in both (ENUMBOUNDS 73)")
    public void enumRangeBoundsAreNotServed() throws Exception {
        final IXdFileStorage storage = seededTasks("enum-range");
        try {
            // EQUALS: both forms serve (the constant and its name) — see enum-equals
            assertEquals(2, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)));
            // [guide: enum-in]
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN,
                    Arrays.asList(TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE))),
                    "the whole set answers through the enum IN");
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN,
                    Arrays.asList("TODO", "IN_PROGRESS", "DONE"))),
                    "the name-string IN list answers the same records (the ladder — task 73)");
            // [guide: enum-in]
            // [guide: enum-range-trap]
            // RANGE bounds refuse LOUDLY on an enum index in BOTH forms (ENUMBOUNDS 73):
            // the tree orders the enum keys by NAME alphabetically while the enum's
            // natural compareTo orders by declaration ordinal — a range answer depends
            // on which order the caller expects, so the UNNAMED-ORDER bounds refuse
            // instead of guessing (ENUMRANGE 01 named the order in the API: byName /
            // byOrdinal — see the enum-range blocks below). The one-sided range bounds
            // keep refusing — no order form exists for them. EQUALS / IN serve both
            // forms. EXSURF 78: the range refusal = an OPERATION failure — the checked bucket
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, TaskStatus.DONE)),
                    "the enum-object range bound refuses loudly — the orders disagree (task 73)");
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, "DONE")),
                    "the string range bound refuses loudly — the same refusal in both forms");
            // [guide: enum-range-trap]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the enum range names its order in the API: byName = the walk, byOrdinal = the filter (ENUMRANGE 01)")
    public void enumRangeExplicitOrdersServe() throws Exception {
        final IXdFileStorage storage = seededTasks("enum-range-api");
        try {
            // [guide: enum-range-byname]
            // byName = the NAME-alphabetical bounded walk (the tree's own order):
            // DONE < IN_PROGRESS < TODO — the inclusive [DONE..TODO] covers all three names
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN,
                            XdStorageEnumRange.byName(TaskStatus.DONE, TaskStatus.TODO))),
                    "byName = the name-alphabetical walk — the tree's own order");
            // [guide: enum-range-byname]
            // [guide: enum-range-byordinal]
            // byOrdinal = the DECLARATION-ordinal fetch-filter over the walk (the
            // scan-shaped plan in explain()): TODO(0)..IN_PROGRESS(1) = 3 records
            assertEquals(3, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN,
                            XdStorageEnumRange.byOrdinal(TaskStatus.TODO, TaskStatus.IN_PROGRESS))),
                    "byOrdinal = the declaration-ordinal filter — TODO and IN_PROGRESS");
            // [guide: enum-range-byordinal]
            // [guide: enum-range-refuse]
            // the ambiguous plain-form bounds refuse loudly — the message names the forms
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("DONE", "TODO"))),
                    "the unnamed-order range refuses naming byName/byOrdinal");
            // [guide: enum-range-refuse]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the null criterion: IS NULL = the honest scan, IS NOT NULL = the walk (APPASKS A-5)")
    public void nullCriterionScanAndWalkServe() throws Exception {
        final IXdFileStorage storage = openDocStorage("null-criterion");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc coded = new Doc();
            coded.setId(1L);
            coded.setCode("700");
            coded.setAmount(1L);
            storage.save(coded, tx);
            final Doc uncoded = new Doc();
            uncoded.setId(2L);
            uncoded.setCode(null);
            storage.save(uncoded, tx);
            storage.commitTransaction(tx);

            // [guide: null-criterion]
            // IS NULL = the honest scan: the records the index cannot see answer
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new io.github.xdstorage.search.query.XdStorageNullCriterion("code", false)),
                    "IS NULL reaches the null-valued records (the scan)");
            // IS NOT NULL = the full index walk over the declared field
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new io.github.xdstorage.search.query.XdStorageNullCriterion("code", true)),
                    "IS NOT NULL walks the index");
            // [guide: null-criterion]
        } finally {
            storage.shutdown();
        }
    }

    // ==== null values (§5 of the guide) ====

    @Test
    @DisplayName("a null indexed value skips the search but the record still loads")
    public void nullIndexedValuesSkipSearchServeLoad() throws Exception {
        final IXdFileStorage storage = openDocStorage("nulls");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc coded = new Doc();
            coded.setId(1L);
            coded.setCode("700");
            coded.setAmount(1L);
            storage.save(coded, tx);
            final Doc uncoded = new Doc();
            uncoded.setId(2L);
            uncoded.setCode(null);
            storage.save(uncoded, tx);
            storage.commitTransaction(tx);

            // [guide: nulls]
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "700")));
            final IXdStorageTransaction all = storage.beginTransaction(60_000L);
            assertEquals(2, storage.load(Doc.class, all).size(),
                    "the null-code record is not in the index — but the data side serves it");
            all.rollback();
            // [guide: nulls]
        } finally {
            storage.shutdown();
        }
    }

    // ==== The lifecycle recipes (§6 of the guide) ====

    @Test
    @DisplayName("an index on an empty class answers empty; the first record is indexed")
    public void indexOnEmptyClassAnswersEmpty() throws Exception {
        final IXdFileStorage storage = openTaskStorage("empty");
        try {
            // [guide: lifecycle-empty]
            assertEquals(0, find(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
                    "the empty tree answers empty — not an error, not a scan");

            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task first = new Task();
            first.setId(1L);
            first.setTitle("first");
            first.setStatus(TaskStatus.TODO);
            storage.save(first, tx);
            storage.commitTransaction(tx);

            assertEquals(1, find(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
                    "the first record is indexed");
            // [guide: lifecycle-empty]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("update moves the index entry — the old value answers empty")
    public void updateMovesTheIndexEntry() throws Exception {
        final IXdFileStorage storage = seededTasks("update");
        try {
            // [guide: lifecycle-update]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task task = storage.load(Task.class, 1L, tx);
            task.setStatus(TaskStatus.DONE);
            storage.update(task, tx);
            storage.commitTransaction(tx);

            assertEquals(1, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "one TODO remains — the moved entry left the old value");
            assertEquals(1, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.IN_PROGRESS)),
                    "the untouched record keeps its entry");
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
                    "the moved entry serves under the new value");
            // [guide: lifecycle-update]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("delete removes the index entry; the untouched records survive")
    public void deleteRemovesTheIndexEntry() throws Exception {
        final IXdFileStorage storage = seededTasks("delete");
        try {
            // [guide: lifecycle-delete]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task doomed = new Task();
            doomed.setId(4L);
            storage.delete(doomed, tx);
            storage.commitTransaction(tx);

            assertEquals(0, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
                    "the deleted record is out of the index");
            assertEquals(3, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList(
                            TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE))),
                    "the untouched records keep their entries");
            // [guide: lifecycle-delete]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a rolled-back save leaves no index dirt")
    public void rollbackLeavesNoIndexDirt() throws Exception {
        final IXdFileStorage storage = seededTasks("rollback");
        try {
            // [guide: lifecycle-rollback]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task ghost = new Task();
            ghost.setId(9L);
            ghost.setTitle("ghost");
            ghost.setStatus(TaskStatus.TODO);
            storage.save(ghost, tx);
            storage.rollbackTransaction(tx);

            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the rolled-back record never entered the index");
            // [guide: lifecycle-rollback]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("reopen serves the index — the search state is durable")
    public void reopenServesTheIndex() throws Exception {
        final Path db = folder.resolve("reopen");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "guide-reopen-w-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            seedTasks(storage, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        storage = XdStorageProvider.newOrGetFileStorage(
                "guide-reopen-r-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            // [guide: lifecycle-reopen]
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the index serves after the restart");
            // [guide: lifecycle-reopen]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a torn search tree self-heals at the first find (the 62 rebuild)")
    public void tornSearchTreeSelfHealsAtFirstFind() throws Exception {
        final Path db = folder.resolve("torn");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "guide-torn-w-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            seedTasks(storage, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // tear the search tree header (the crash shape)
        final Path header = db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-Task-by_status.yaml");
        assertTrue(Files.exists(header), "the search tree header exists");
        final byte[] all = Files.readAllBytes(header);
        Files.write(header, Arrays.copyOf(all, all.length / 3));

        storage = XdStorageProvider.newOrGetFileStorage(
                "guide-torn-r-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            // [guide: lifecycle-torn]
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the first find detects the torn tree and rebuilds it from the data");
            // [guide: lifecycle-torn]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("MVCC: the settled writes are exact — the rollback adds nothing, the commit joins")
    public void mvccSettledWritesAreExact() throws Exception {
        final IXdFileStorage storage = seededTasks("mvcc");
        try {
            // [guide: mvcc-settled]
            // tx B stages a same-status task and rolls back — nothing inflates
            final IXdStorageTransaction staged = storage.beginTransaction(60_000L);
            final Task abandoned = new Task();
            abandoned.setId(9L);
            abandoned.setTitle("abandoned");
            abandoned.setStatus(TaskStatus.TODO);
            storage.save(abandoned, staged);
            staged.rollback();
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the rollback added nothing");

            // tx B': stage + commit — the record joins the answers
            final IXdStorageTransaction committed = storage.beginTransaction(60_000L);
            final Task real = new Task();
            real.setId(10L);
            real.setTitle("real");
            real.setStatus(TaskStatus.TODO);
            storage.save(real, committed);
            storage.commitTransaction(committed);
            assertEquals(3, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the committed record joins the count");
            // [guide: mvcc-settled]
        } finally {
            storage.shutdown();
        }
    }

    // ==== The worked example (§7 of the guide): the whole story in one flow ====

    @Test
    @DisplayName("the task-manager walkthrough: open → save → search → update → reopen")
    public void taskManagerWalkthrough() throws Exception {
        final Path db = folder.resolve("walkthrough");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "guide-walk-w-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            // [guide: walkthrough-part1]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (final Object[] t : new Object[][]{
                    {1L, "write the guide", TaskStatus.TODO},
                    {2L, "review the pins", TaskStatus.TODO},
                    {3L, "file the matrix", TaskStatus.IN_PROGRESS},
                    {4L, "ship 2.1", TaskStatus.DONE}}) {
                final Task task = new Task();
                task.setId((Long) t[0]);
                task.setTitle((String) t[1]);
                task.setStatus((TaskStatus) t[2]);
                storage.save(task, tx);
            }
            tx.commit();

            // the board: every task, IN over the enum constants = the whole set
            final IXdStorageTransaction query = storage.beginTransaction(60_000L);
            final long total = storage.count(Task.class, "by_status",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.IN, Arrays.asList(
                                    TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE)), null), query);
            query.rollback();
            assertEquals(4, total, "the whole set answers through the enum IN");
            // how many are still open? (the enum constant or its name — both answer)
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "TODO")));
            // [guide: walkthrough-part1]
        } finally {
            storage.shutdown();
        }

        storage = XdStorageProvider.newOrGetFileStorage(
                "guide-walk-r-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            // [guide: walkthrough-part2]
            // a task moves on: TODO → DONE (the index entry moves with it)
            final IXdStorageTransaction work = storage.beginTransaction(60_000L);
            final Task done = storage.load(Task.class, 1L, work);
            done.setStatus(TaskStatus.DONE);
            storage.update(done, work);
            storage.commitTransaction(work);

            assertEquals(1, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "one TODO left");
            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
                    "two DONE now — the moved entry serves");
            // [guide: walkthrough-part2]
        } finally {
            storage.shutdown();
        }
    }
    // ==== Searching through children (§5 of the guide) ====

    private ChildJoinTask task(final Long id, final String title, final ChildJoinStatus status,
                               final Long points) {
        final ChildJoinTask t = new ChildJoinTask();
        t.setId(id);
        t.setTitle(title);
        t.setStatus(status);
        t.setPoints(points);
        return t;
    }

    /** The child-join seed: two projects — one with alpha/alpha/beta tasks, one childless. */
    private IXdFileStorage seededChildJoin(final Path db) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "guide-join-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinProject withKids = new ChildJoinProject();
        withKids.setId(1L);
        withKids.setName("alpha-project");
        withKids.addTask(task(10L, "alpha", ChildJoinStatus.OPEN, 10L));
        withKids.addTask(task(11L, "alpha", ChildJoinStatus.CLOSED, 20L));
        withKids.addTask(task(12L, "beta", ChildJoinStatus.OPEN, 30L));
        storage.save(withKids, tx);
        final ChildJoinProject childless = new ChildJoinProject();
        childless.setId(2L);
        childless.setName("quiet-project");
        storage.save(childless, tx);
        storage.commitTransaction(tx);
        return storage;
    }

    @Test
    @DisplayName("the child join: ANY matched child answers the parent once")
    public void childJoinAnswersThroughAnyMatchedChild() throws Exception {
        final Path db = folder.resolve("childjoin");
        final IXdFileStorage storage = seededChildJoin(db);
        try {
            // [guide: child-join]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageChildCriterion byTask = new XdStorageChildCriterion(
                    "tasks", ChildJoinTask.class, "title",
                    IXdStorageChildCriterionOperator.CONTAINS, "alpha");
            final List<ChildJoinProject> hits = new ArrayList<>(storage.load(
                    ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null, byTask), tx));
            tx.rollback();
            assertEquals(1, hits.size(), "two children match — the parent answers once");
            assertEquals("alpha-project", hits.get(0).getName());
            // [guide: child-join]
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the child criterion normalizes like the primary path (the ladder; CHILDGAPS 76)")
    public void childJoinTypesNormalize() throws Exception {
        final Path db = folder.resolve("childjoin-types");
        final IXdFileStorage storage = seededChildJoin(db);
        try {
            // [guide: child-types]
            // the enum child field: BOTH forms match (the ladder — see §4)
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("status", ChildJoinStatus.OPEN)));
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("status", "OPEN")));
            // a numeric child field answers numerically; a numeric-typed value
            // coerces against a numeric-looking String copy
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("points", 10L)));
            // [guide: child-types]
        } finally {
            storage.shutdown();
        }
    }

    /** The count helper for the child criteria: the child criterion rides as the
     * second (AND) argument of the query — a null primary scans the whole index. */
    private long count(final IXdFileStorage storage, final Class<?> cl, final String index,
                       final XdStorageChildCriterion criterion) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(cl, index, new XdStorageSearchQuery(null, criterion), tx);
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("the child join answers IN and the range family over the copies (CHILDRANGE 02)")
    public void childRangeThroughJoinServes() throws Exception {
        final Path db = folder.resolve("childjoin-range");
        final IXdFileStorage storage = seededChildJoin(db);
        try {
            // [guide: child-range]
            // IN over the copies: the ladder membership — any matched child answers
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "status",
                            IXdStorageChildCriterionOperator.IN,
                            Arrays.asList(ChildJoinStatus.OPEN, ChildJoinStatus.CLOSED))),
                    "the IN membership over the copies");
            // [guide: child-range]
            // [guide: child-range]
            // the range family over the copies: the per-record filter, both ends inclusive
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(15L, 25L))),
                    "points BETWEEN [15..25] = the alpha-CLOSED child (20)");
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.GT, 15L)),
                    "points > 15 = the 20 and the 30 copies");
            assertEquals(0, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.LT, 10L)),
                    "no copy below 10 — the childless project answers nothing");
            // [guide: child-range]
        } finally {
            storage.shutdown();
        }
    }

    /** The child criterion against the project's tasks (the examples' shape). */
    private XdStorageChildCriterion childTaskCriterion(final String field, final Object value) {
        return new XdStorageChildCriterion("tasks", ChildJoinTask.class, field,
                IXdStorageChildCriterionOperator.CONTAINS, value);
    }

    @Test
    @DisplayName("the child join survives the reopen and the id dance (the deferred ids confer)")
    public void childJoinIdDanceAndReopen() throws Exception {
        final Path db = folder.resolve("childjoin-dance");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "guide-join-w-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            // [guide: child-dance]
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ChildJoinProject deferred = new ChildJoinProject();
            deferred.setName("dance-project");
            deferred.addTask(task(null, "dance-alpha", ChildJoinStatus.OPEN, 1L));
            deferred.addTask(task(500L, "dance-explicit", ChildJoinStatus.OPEN, 2L));
            storage.save(deferred, tx);
            storage.commitTransaction(tx);

            assertEquals(1, joinProjectOnce(storage, "dance-alpha", "dance-project"),
                    "the deferred child id conferred at the commit");
            assertEquals(1, joinProjectOnce(storage, "dance-explicit", "dance-project"),
                    "the explicit child id served");
            // [guide: child-dance]
        } finally {
            storage.shutdown();
        }

        storage = XdStorageProvider.newOrGetFileStorage(
                "guide-join-r-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML);
        try {
            assertEquals(1, joinProjectOnce(storage, "dance-alpha", "dance-project"),
                    "the join serves after the restart");
        } finally {
            storage.shutdown();
        }
    }

    private int joinProjectOnce(final IXdFileStorage storage, final String title,
                                final String expectedName) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final XdStorageChildCriterion crit = new XdStorageChildCriterion(
                    "tasks", ChildJoinTask.class, "title",
                    IXdStorageChildCriterionOperator.CONTAINS, title);
            final List<ChildJoinProject> hits = new ArrayList<>(storage.load(
                    ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null, crit), tx));
            assertEquals(1, hits.size());
            assertEquals(expectedName, hits.get(0).getName());
            return hits.size();
        } finally {
            tx.rollback();
        }
    }
}
