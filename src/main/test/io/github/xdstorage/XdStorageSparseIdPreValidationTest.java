package io.github.xdstorage;

import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * THE SPARSE-ID PRE-VALIDATION (2026-12-19, the live KB base): the bases
 * restored with the app-set ids carry the ids WITHOUT the Hi-Lo bookkeeping;
 * once the counter record exists, the allocator's block lands INSIDE the
 * occupied legacy range and the branches stage their entries before the insert
 * refuses (the SingleObject's references entry = the staging ghost). The
 * pre-validation validates the generated id against the policy's own resource
 * BEFORE any staging: occupied → regenerate. The pin replays the exact live
 * shape: the explicit ids first, the auto save once (the counter lands), the
 * explicit ids BEYOND the counter (the stale bookkeeping), then the auto save
 * must land on a FREE id — never inside the occupied range.
 */
@DisplayName("Save: the auto-id pre-validates against the occupied legacy range")
public class XdStorageSparseIdPreValidationTest {

    @TempDir
    Path temp;

    /** THE SingleObject fixture — the DocumentEntry shape (the branch without
     *  the internal retry loop: the references entry stages first). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class SparseDoc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String text;
        public Long getId() { return id; }
        public void setId(final Long v) { id = v; }
        public String getText() { return text; }
        public void setText(final String t) { text = t; }
    }

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("sparse-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    @Test
    @DisplayName("the auto save lands on a free id even with the stale counter inside the occupied range")
    public void autoIdLandsOutsideOccupiedRange() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            // (a) the explicit legacy ids 1..10 restored (no bookkeeping)
            final IXdStorageTransaction seedTx = storage.beginTransaction(60_000L);
            for (long i = 1; i <= 10; i++) {
                final SparseDoc doc = new SparseDoc();
                doc.setId(i);
                doc.setText("the legacy " + i);
                storage.save(doc, seedTx);
            }
            storage.commitTransaction(seedTx);

            // (b) the FIRST auto save = the head-scan (the counter-less class) → 11,
            //     the counter record lands with the stale bookkeeping
            final IXdStorageTransaction firstAuto = storage.beginTransaction(60_000L);
            final SparseDoc first = new SparseDoc();
            first.setText("the first auto");
            storage.save(first, firstAuto);
            storage.commitTransaction(firstAuto);
            assertNotNull(first.getId());

            // (c) the explicit ids BEYOND the counter — the bookkeeping goes stale
            final IXdStorageTransaction beyondTx = storage.beginTransaction(60_000L);
            for (long i = 12; i <= 20; i++) {
                final SparseDoc doc = new SparseDoc();
                doc.setId(i);
                doc.setText("beyond " + i);
                storage.save(doc, beyondTx);
            }
            storage.commitTransaction(beyondTx);

            // (d) THE PIN: the auto save must NOT propose 11 (the stale counter) —
            //     the pre-validation regenerates; the landed id = free
            final IXdStorageTransaction finalTx = storage.beginTransaction(60_000L);
            final SparseDoc auto = new SparseDoc();
            auto.setText("the pre-validated auto");
            storage.save(auto, finalTx);
            storage.commitTransaction(finalTx);
            assertNotNull(auto.getId(), "the auto id backfilled");
            final long landed = auto.getId();
            assertNotEquals(11L, landed, "the stale counter's id refused: " + landed);
            // the landed id must be genuinely loadable (the insert accepted)
            final IXdStorageTransaction checkTx = storage.beginTransaction(60_000L);
            final Object reloaded = storage.load(SparseDoc.class, landed, checkTx);
            assertNotNull(reloaded, "the landed record loads by id: " + landed);
            storage.rollbackTransaction(checkTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the ClassObjects auto save survives the cache-side collision too (the retry family widened)")
    public void classObjectsRetryCoversCacheRefusal() throws Exception {
        // the same replay over a StoreAsClassObjects fixture: the seed, the stale
        // counter, the beyond-range explicit ids, the auto save lands free
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction seedTx = storage.beginTransaction(60_000L);
            for (long i = 1; i <= 10; i++) {
                final SparseRow row = new SparseRow();
                row.setId(i);
                row.setText("the legacy " + i);
                storage.save(row, seedTx);
            }
            storage.commitTransaction(seedTx);
            final IXdStorageTransaction beyondTx = storage.beginTransaction(60_000L);
            // the counter for the class lands on the FIRST auto save — ride it:
            // save one auto (11), then the beyond-range
            final SparseRow auto11 = new SparseRow();
            auto11.setText("the counter landing");
            storage.save(auto11, beyondTx);
            storage.commitTransaction(beyondTx);
            final IXdStorageTransaction beyond2 = storage.beginTransaction(60_000L);
            for (long i = 12; i <= 25; i++) {
                final SparseRow row = new SparseRow();
                row.setId(i);
                row.setText("beyond " + i);
                storage.save(row, beyond2);
            }
            storage.commitTransaction(beyond2);

            final IXdStorageTransaction finalTx = storage.beginTransaction(60_000L);
            final SparseRow auto = new SparseRow();
            auto.setText("the widened-retry auto");
            storage.save(auto, finalTx);
            storage.commitTransaction(finalTx);
            assertNotNull(auto.getId());
            final IXdStorageTransaction checkTx = storage.beginTransaction(60_000L);
            assertNotNull(storage.load(SparseRow.class, auto.getId(), checkTx),
                    "the landed record loads by id");
            storage.rollbackTransaction(checkTx);
        } finally {
            storage.shutdown();
        }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class SparseRow {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String text;
        public Long getId() { return id; }
        public void setId(final Long v) { id = v; }
        public String getText() { return text; }
        public void setText(final String t) { text = t; }
    }
}
