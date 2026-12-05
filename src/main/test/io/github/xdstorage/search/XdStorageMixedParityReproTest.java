package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SEARCHFIX 70, PHASE-0 repro: BUG-2 — the count/find parity on a MIXED-content tree
 * (the same index field receives values of DIFFERENT string kinds — the numeric-looking
 * keys and the word keys interleave in one tree; the claim: count(EQUALS) returns
 * everything instead of only the matches).
 *
 * <p>THE PROTOTYPE'S CLAIM IS SELF-CONTRADICTIONAL as written («Expected 3 TODO, got 5»
 * «when all 5 records had the same status» — if all 5 = TODO, then EQUALS TODO = 5 IS
 * the correct answer). This probe builds the honest mixed cell: the mixed-ALPHABET
 * content (the numeric-looking and the word keys interleaved — the seek-descent
 * ambiguity shape) and asserts the parity: count == find.size == the brute-force
 * filter for EVERY value.</p>
 */
@DisplayName("PHASE-0 repro BUG-2: count/find/brute-force parity на смешанном содержимом")
public class XdStorageMixedParityReproTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "mixed_idx", indexFieldNames = {"code"}, t = 16)
    public static class MixedEntity {
        @XdStorageObjectId
        private Long id;
        private String code;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @TempDir
    Path folder;

    private long countOf(final IXdFileStorage storage, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(MixedEntity.class, "mixed_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, value), null), tx);
        } finally {
            tx.rollback();
        }
    }

    private int findCountOf(final IXdFileStorage storage, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(MixedEntity.class, "mixed_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, value), null), tx).size();
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("mixed-алфавит: count(EQUALS) == find(EQUALS).size == brute-force на каждом значении")
    public void mixedParity_CountEqualsFindEqualsBruteForce() throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mixed-parity-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // the mixed-alphabet content: the numeric-looking strings and the words, interleaved
            final String[] codes = {"100", "alpha", "200", "beta", "300", "alpha", "400", "gamma", "alpha", "500"};
            int n = 0;
            for (final String code : codes) {
                final MixedEntity e = new MixedEntity();
                e.setId((long) (1 + n));
                e.setCode(code);
                storage.save(e, tx);
                n++;
            }
            storage.commitTransaction(tx);

            // the parity per EVERY distinct value
            final String[] values = {"alpha", "100", "200", "300", "400", "500", "beta", "gamma"};
            for (final String value : values) {
                final long count = countOf(storage, value);
                final int find = findCountOf(storage, value);
                final int brute = bruteCount(storage, value);
                System.out.println("[SR70-BUG2] " + value + ": count=" + count + " find=" + find
                        + " brute=" + brute);
                assertEquals(brute, count, value + ": the count vs the brute-force");
                assertEquals(brute, find, value + ": the find vs the brute-force");
            }
        } finally {
            storage.shutdown();
        }
    }

    /** The brute-force: the full unindexed load + the in-memory filter. */
    private int bruteCount(final IXdFileStorage storage, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            int n = 0;
            for (final MixedEntity e : storage.load(MixedEntity.class, tx)) {
                if (value.equals(e.getCode())) {
                    n++;
                }
            }
            return n;
        } finally {
            tx.rollback();
        }
    }
}
