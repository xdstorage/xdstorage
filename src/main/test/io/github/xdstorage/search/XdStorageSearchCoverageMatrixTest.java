package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.IXdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SEARCHCOV 71: THE TYPES × CRITERIA COVERAGE MATRIX (the matrix block 1-2). Every
 * cell: count(EQUALS/RANGE/IN) == find(...).size == the brute-force in-memory filter.
 * The types: the numeric strings (the numeric-coercion ladder), the words (the string
 * fallback), the nulls (the records with null indexed values — the write side skips
 * them; the searches must not count them). The criteria: EQUALS, the RANGE family
 * (GT/GTE/LT/LTE/BETWEEN — the included/excluded bounds), IN, the ORDER BY + the
 * paging (LIMIT/OFFSET/LIMIT 0).
 */
@DisplayName("SEARCHCOV 71: матрица типы × критерии — count == find == brute-force в каждой ячейке")
public class XdStorageSearchCoverageMatrixTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code"}, t = 16)
    public static class Row {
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


    /** TME9 (docs/tasks/2.3.0/07): the enum dimension — the declaration order (DRAFT, OPEN, WIP, DONE)
     * differs from the name-alphabetical order (DRAFT, DONE, OPEN, WIP); the search contract = by name. */
    public enum GrowthStatus {
        DRAFT, OPEN, WIP, DONE
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
    public static class GrowthRow {
        @XdStorageObjectId
        private Long id;
        private GrowthStatus status;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public GrowthStatus getStatus() { return status; }
        public void setStatus(final GrowthStatus status) { this.status = status; }
    }

    @TempDir
    Path folder;

    private static final String[] CODES = {
            "100", "alpha", "200", "Alpha", "300", "alpha", "400", "beta", "alpha", "500"
    };

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cov-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        int n = 0;
        for (final String code : CODES) {
            final Row r = new Row();
            r.setId((long) (1 + n));
            r.setCode(code);
            r.setAmount((long) (n * 10));
            storage.save(r, tx);
            n++;
        }
        storage.commitTransaction(tx);
        return storage;
    }

    private int bruteForce(final IXdFileStorage storage, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            int n = 0;
            for (final Row r : storage.load(Row.class, tx)) {
                if (value.equals(r.getCode())) n++;
            }
            return n;
        } finally {
            tx.rollback();
        }
    }

    private long countOf(final IXdFileStorage storage, final IXdStoragePrimaryCriterion c) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(Row.class, "code_idx",
                    new XdStorageSearchQuery(c, null), tx);
        } finally {
            tx.rollback();
        }
    }

    private java.util.Collection<Row> findOf(final IXdFileStorage storage,
                                             final IXdStoragePrimaryCriterion c) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(Row.class, "code_idx", new XdStorageSearchQuery(c, null), tx);
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("EQUALS: count == find == brute-force на каждом значении (числовые и словесные)")
    public void equalsCells_TheParity() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            for (final String value : new String[]{"100", "alpha", "200", "Alpha", "300", "beta", "500"}) {
                final long count = countOf(storage, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, value));
                final java.util.Collection<Row> found = findOf(storage, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, value));
                final int brute = bruteForce(storage, value);
                assertEquals(brute, count, value + ": the count");
                assertEquals(brute, found.size(), value + ": the find size");
                for (final Row r : found) {
                    assertEquals(value, r.getCode(), value + ": the record's code");
                }
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("RANGE на гомогенном числовом дереве: BETWEEN включён; GT/GTE/LT/LTE включённость")
    public void homogeneousNumericRange_TheBoundsSemantics() throws Exception {
        // the HOMOGENEOUS numeric tree: only the numeric-looking keys — the numeric
        // ladder applies and the range bounds behave exactly as the numbers do
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cov-num-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (final long code : new long[]{100, 200, 300, 400, 500}) {
                final Row r = new Row();
                r.setId(code);
                r.setCode(String.valueOf(code));
                r.setAmount(code);
                storage.save(r, tx);
            }
            storage.commitTransaction(tx);

            assertEquals(3, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("200", "400"))),
                    "BETWEEN includes both bounds");
            assertEquals(3, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GT, "200")), "GT excludes the bound");
            assertEquals(4, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GTE, "200")), "GTE includes the bound");
            assertEquals(2, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.LT, "300")), "LT excludes the bound");
            assertEquals(3, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.LTE, "300")), "LTE includes the bound");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("RANGE на MIXED-дереве = tree-order семантика (числа, затем слова по алфавиту) — задокументировано")
    public void mixedTreeRange_TheTreeOrderSemantics() throws Exception {
        IXdFileStorage storage = seeded();
        try {
            // the mixed tree's own order = the pure STRING order via the ladder's
            // fallback (the numeric-coercion pair requires BOTH sides numeric; the words
            // break that): 100 < 200 < 300 < 400 < 500 < Alpha < alpha < beta. GT "200"
            // = everything the string order places after "200" = 10 total − 100 − 200
            // = 8 records. THE DOCUMENTED SEMANTICS: on a mixed-content tree the range
            // = the tree-order walk; the strictly-numeric filter = the caller's
            // in-memory post-filter.
            final long gt200 = countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GT, "200"));
            assertEquals(8, gt200,
                    "the mixed tree: GT 200 = the string-order successors (everything but 100/200) "
                            + "— the documented tree-order semantics");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("IN: каждое значение списка даёт тот же результат, что и его EQUALS")
    public void inCell_MatchesThePerValueEquals() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final long inCount = countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, java.util.Arrays.asList("alpha", "beta")));
            final long alphaEq = countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "alpha"));
            final long betaEq = countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "beta"));
            assertEquals(alphaEq + betaEq, inCount, "IN = the union of the per-value EQUALS");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ORDER BY + paging: LIMIT 0 = пусто; OFFSET сдвигает; сортировка стабильна")
    public void shapingCells_ThePagingAndOrder() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageSearchQuery query = new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GTE, "100"), null).orderByPrimary(false).limit(2).offset(1);
            final java.util.List<Row> page = new ArrayList<>(storage.load(Row.class, "code_idx", query, tx));
            tx.rollback();
            assertEquals(2, page.size(), "the LIMIT 2 serves 2");
            // the sorted walk: the page after the offset starts at 200 (100 skipped by the offset)
            assertEquals("200", page.get(0).getCode(), "the offset skips 100");
            assertEquals("300", page.get(1).getCode(), "the next in the sorted order");

            final IXdStorageTransaction tx0 = storage.beginTransaction(60_000L);
            final XdStorageSearchQuery limit0 = new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.GTE, "100"), null).orderByPrimary(false).limit(0);
            final List<Row> empty = new ArrayList<>(storage.load(Row.class, "code_idx", limit0, tx0));
            tx0.rollback();
            assertEquals(0, empty.size(), "LIMIT 0 = the empty page");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("null-значения индексируемого поля: записи сохранены, поиска не участвуют, load цел")
    public void nullIndexedValues_SkippedFromSearch_TheLoadsServe() throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cov-null-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Row withCode = new Row();
            withCode.setId(1L);
            withCode.setCode("700");
            storage.save(withCode, tx);
            final Row nullCode = new Row();
            nullCode.setId(2L);
            nullCode.setCode(null);
            storage.save(nullCode, tx);
            storage.commitTransaction(tx);

            assertEquals(1, countOf(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "700")), "the indexed value serves");

            // the full load serves BOTH records (the null-code record = the data side intact)
            final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            final List<Row> all = new ArrayList<>(storage.load(Row.class, tx2));
            tx2.rollback();
            assertEquals(2, all.size(), "both records serve through the full load");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("empty-tree: find по индексу пустого класса = пустой результат (не full-scan, не отказ)")
    public void emptyTree_FindAnswersEmpty() throws Exception {
        // the index created over a class with NO records yet: the first find = the empty cell
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cov-empty-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final List<Row> before = new ArrayList<>(storage.load(Row.class, "code_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "anything"), null), tx));
            assertEquals(0, before.size(), "the empty tree = the empty result");

            // the first record lands and IS indexed (the lifecycle block 4)
            final Row first = new Row();
            first.setId(1L);
            first.setCode("first");
            storage.save(first, tx);
            storage.commitTransaction(tx);

            final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            final List<Row> after = new ArrayList<>(storage.load(Row.class, "code_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "first"), null), tx2));
            tx2.rollback();
            assertEquals(1, after.size(), "the first record IS indexed");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("TME9 coverage: ENUM + growth+reopen — IN == union(EQUALS) on every value")
    public void enumGrowthReopen_TheParity() throws Exception {
        // THE GAPPED CELL: the enum-keyed index grows through the transactions with the
        // reopens between them (the app's one-process-per-command shape). The pre-TME9
        // engine built the live tree in the enum declaration order and navigated the
        // reloaded tree alphabetically — the single-key EQUALS lost the first-inserted
        // entries while the IN union saw them.
        final Path db = folder.resolve("growth");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cov-growth-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 56; i++) {
            storage.save(growthRow(GrowthStatus.DONE), tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        storage = XdStorageProvider.newOrGetFileStorage("cov-growth-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 82; i++) {
            storage.save(growthRow(i % 9 == 0 || i % 21 == 0 ? GrowthStatus.OPEN : GrowthStatus.DONE), tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        storage = XdStorageProvider.newOrGetFileStorage("cov-growth-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        tx = storage.beginTransaction(60_000L);
        for (final GrowthStatus st : new GrowthStatus[]{GrowthStatus.OPEN, GrowthStatus.OPEN,
                GrowthStatus.DONE, GrowthStatus.OPEN, GrowthStatus.DRAFT, GrowthStatus.WIP}) {
            storage.save(growthRow(st), tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        storage = XdStorageProvider.newOrGetFileStorage("cov-growth-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        try {
            final List<GrowthStatus> values = Arrays.asList(GrowthStatus.DRAFT, GrowthStatus.OPEN,
                    GrowthStatus.WIP, GrowthStatus.DONE);
            for (final GrowthStatus value : values) {
                final int viaEquals = findOfEnum(storage,
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value)).size();
                final int viaInMember = findOfEnum(storage, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.IN, java.util.Collections.singletonList(value))).size();
                final int brute = bruteForceEnum(storage, value);
                assertEquals(brute, viaEquals,
                        "EQUALS(" + value + ") must answer the brute-force count on the grown+reopened tree");
                assertEquals(viaEquals, viaInMember,
                        "the 71 parity: IN([" + value + "]) == EQUALS(" + value + ") on the grown+reopened tree");
            }
            final int unionArms = findOfEnum(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, GrowthStatus.OPEN)).size()
                    + findOfEnum(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, GrowthStatus.WIP)).size()
                    + findOfEnum(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, GrowthStatus.DRAFT)).size();
            final int viaIn = findOfEnum(storage, new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList(GrowthStatus.OPEN, GrowthStatus.WIP,
                    GrowthStatus.DRAFT))).size();
            assertEquals(unionArms, viaIn, "the 71 parity: IN = the union of the per-value EQUALS");
        } finally {
            storage.shutdown();
        }
    }

    private static GrowthRow growthRow(final GrowthStatus status) {
        final GrowthRow row = new GrowthRow();
        row.setStatus(status);
        return row;
    }

    private java.util.List<GrowthRow> findOfEnum(final IXdFileStorage storage,
                                                 final XdStoragePrimaryCriterion c) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final java.util.List<GrowthRow> result = new java.util.ArrayList<>();
            result.addAll(storage.load(GrowthRow.class, "by_status", new XdStorageSearchQuery(c, null), tx));
            return result;
        } finally {
            tx.rollback();
        }
    }

    private int bruteForceEnum(final IXdFileStorage storage, final GrowthStatus value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            int n = 0;
            for (final GrowthRow r : storage.load(GrowthRow.class, tx)) {
                if (r.getStatus() == value) {
                    n++;
                }
            }
            return n;
        } finally {
            tx.rollback();
        }
    }
}
