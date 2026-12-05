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
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.lifecycle.AfterProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SEARCHCOV 71: THE PROPERTY BLOCK (the PROPTEST seed-model pattern). The random
 * entity sets × the random criteria → the search answers = the brute-force filter,
 * for EVERY value. The seed-model: the deterministic pseudo-random generation from
 * the jqwik-provided seeds, the engine re-opened per property (the storage lifecycle
 * discipline, the task 30 pattern) — the temp root per property, the storage closed
 * in AfterProperty.
 */
public class XdStorageSearchPropertyTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "prop_idx", indexFieldNames = {"code"}, t = 8)
    public static class PropRow {
        @XdStorageObjectId
        private Long id;
        private String code;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    private Path folder;
    private IXdFileStorage storage;
    private final List<PropRow> seeded = new ArrayList<>();
    private final List<Path> folders = new ArrayList<>();

    private void openStorage() throws java.io.IOException {
        // jqwik properties are NOT Jupiter tests: @TempDir does not inject — the
        // self-managed temp root, tracked and wiped per property (the task-30
        // lifecycle discipline)
        final Path root = Files.createTempDirectory("sr71-prop");
        folders.add(root);
        folder = root;
        storage = XdStorageProvider.newOrGetFileStorage("prop-" + System.nanoTime(),
                folder.toString(), 16, FilesFormat.YAML);
    }

    @AfterProperty
    void closeStorage() {
        if (storage != null) {
            storage.shutdown();
            storage = null;
        }
        seeded.clear();
        for (final Path root : folders) {
            try {
                io.github.xdstorage.utils.FilesCopy.deleteRecursively(root);
            } catch (final Exception ignored) {
                // the best-effort cleanup
            }
        }
        folders.clear();
    }

    /** The seed-model content: the deterministic values from the seed, the duplicates included. */
    private void seedModel(final long seed, final int count, final String[] alphabet)
            throws Exception {
        long state = seed;
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        seeded.clear();
        for (int i = 0; i < count; i++) {
            state = state * 6364136223846793005L + 1442695040888963407L;
            final String code = alphabet[(int) ((state >>> 33) % alphabet.length)];
            final PropRow row = new PropRow();
            row.setId((long) (1000 + i));
            row.setCode(code);
            storage.save(row, tx);
            seeded.add(row);
        }
        storage.commitTransaction(tx);
    }

    @Property(tries = 10)
    public void countEqualsFindEqualsBrute_ForEveryValue(
            @ForAll final long seed) throws Exception {
        openStorage();
        final String[] alphabet = {"red", "green", "blue", "7", "12"};
        seedModel(seed, 40, alphabet);

        // the brute-force map: the value → the occurrences
        final java.util.Map<String, Integer> brute = new java.util.HashMap<>();
        for (final PropRow row : seeded) {
            brute.merge(row.getCode(), 1, Integer::sum);
        }
        // the deduplicated values for the per-value parity
        final Set<String> values = new HashSet<>(java.util.Arrays.asList(alphabet));

        for (final String value : values) {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final int found = storage.load(PropRow.class, "prop_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, value), null), tx).size();
            tx.rollback();
            final int expected = brute.getOrDefault(value, 0);
            assertEquals(expected, found, "value=" + value + ": the search vs the brute-force");
        }
    }

    @Property(tries = 10)
    public void totalOverValues_EqualsTheSetSize(
            @ForAll final long seed) throws Exception {
        openStorage();
        final String[] alphabet = {"a", "b", "c"};
        seedModel(seed, 30, alphabet);

        long total = 0;
        for (final String value : alphabet) {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            total += storage.load(PropRow.class, "prop_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, value), null), tx).size();
            tx.rollback();
        }
        assertEquals(seeded.size(), total, "the per-value counts sum to the set size");
        assertTrue(total > 0, "the seed produced records");
    }
}
