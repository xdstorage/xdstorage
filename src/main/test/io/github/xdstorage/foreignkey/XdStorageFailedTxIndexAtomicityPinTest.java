package io.github.xdstorage.foreignkey;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.performance.entities.FkBenchChild;
import io.github.xdstorage.performance.entities.FkBenchParent;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE FAILED-TX INDEX-ATOMICITY PIN (the live incident 2026-12-31, the senior-java
 * base, KB task failed-tx-index-poison): a REFUSED delete (the FK commit veto) leaves
 * the index layers poisoned while the record data rolls back cleanly. The live
 * shapes: after the vetoed delete the by-id load answered «no TaskEntry with id 8»
 * for a record the by-slug tree still mapped; the save with the same explicit id was
 * vetoed «concurrent modification» (the id-cache) while the load said «no such id»
 * (the id-tree) — the two-layer desync; the poison SURVIVED the restart (the
 * checkpoint persisted the broken in-memory trees).
 *
 * THE CONTRACT PINNED: a transaction that REFUSES at the commit (any veto) must
 * leave ALL layers consistent — the record (the rollback's before-image), the id
 * index (the in-place BTree mutation), the id cache (the save-path veto source).
 * A refused write changes NOTHING observable: the next tx sees the pre-tx state
 * through every surface.
 *
 * RED-BEFORE (2027-01-01): all three probes red on the unfixed tree — the by-id
 * load null after the veto, the explicit-id save vetoed «concurrent modification»,
 * the reopen losing the child. The fix = the rollback path must compensate the
 * in-place index mutations it already compensates for the SUCCESS commits' failure
 * branch (the rollbackFailedCommit machinery), applied to the plain
 * rollback-after-refusal path as well.
 */
@DisplayName("the failed-tx index atomicity: a refused delete leaves every layer consistent")
public class XdStorageFailedTxIndexAtomicityPinTest {

    private static final String STORAGE_PATH = "./target/fk-poison-pin-" + System.nanoTime();
    private IXdFileStorage storage;

    @BeforeEach
    public void setUp() {
        deleteRecursively(new File(STORAGE_PATH));
        storage = XdStorageProvider.newOrGetFileStorage(
                "fk-poison-pin-" + System.nanoTime(), STORAGE_PATH, 128, FilesFormat.YAML);
    }

    @AfterEach
    public void tearDown() {
        if (storage != null) {
            try {
                storage.shutdown();
            } catch (final Exception ignored) {
            }
        }
        deleteRecursively(new File(STORAGE_PATH));
    }

    private static void deleteRecursively(final File file) {
        final File[] contents = file.listFiles();
        if (contents != null) {
            for (final File f : contents) {
                deleteRecursively(f);
            }
        }
        file.delete();
    }

    private void seed() throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction();
        final FkBenchParent parent = new FkBenchParent();
        parent.setId("p0");
        parent.setLabel("parent-0");
        final FkBenchChild child = new FkBenchChild();
        child.setId("p0-c0");
        child.setLabel("child-0");
        child.setParent(parent);
        storage.save(child, tx);
        parent.addChild(child);
        storage.save(parent, tx);
        storage.commitTransaction(tx);
    }

    /** The refused-delete shape: the child deleted while the parent's collection
     *  still references it — the commit vetoes, the tx rolls back. */
    private void refusedDelete() throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction();
        final FkBenchChild child = storage.load(FkBenchChild.class, "p0-c0", tx);
        assertNotNull(child, "the child exists before the refused delete");
        storage.delete(child, tx);
        assertThrows(io.github.xdstorage.exceptions.XdStorageRuntimeException.class,
                () -> storage.commitTransaction(tx),
                "the delete-child-alone with the parent still referencing = the designed veto");
        storage.rollbackTransaction(tx);
    }

    @Test
    @DisplayName("shape A: after the vetoed delete the child loads by id — every layer sees the pre-tx state")
    public void theByIdLoadSeesTheRecordAfterTheVeto() throws Exception {
        seed();
        refusedDelete();
        // THE PIN: the fresh tx reads through the id index — the poisoned engine
        // answers null here (the in-place id-tree mutation survived the rollback)
        final IXdStorageTransaction tx = storage.beginTransaction();
        final FkBenchChild child = storage.load(FkBenchChild.class, "p0-c0", tx);
        assertNotNull(child, "THE POISON: the by-id load missed the record the rollback restored — "
                + "the id-tree kept the deleted entry");
        assertEquals("child-0", child.getLabel(), "the record intact");
        storage.rollbackTransaction(tx);
    }

    @Test
    @DisplayName("shape B: after the vetoed delete the explicit-id save refuses honestly "
            + "and the update path works")
    public void theExplicitIdSaveIsHonestAfterTheVeto() throws Exception {
        seed();
        refusedDelete();
        // THE CONTRACT: the record EXISTS after the rollback — the save with the
        // same id = the insert attempt → the honest «is exists» refusal. The
        // poisoned engine refuses with the phantom «concurrent modification» (the
        // stale id-cache veto) instead.
        final IXdStorageTransaction tx = storage.beginTransaction();
        final FkBenchChild child = new FkBenchChild();
        child.setId("p0-c0");
        child.setLabel("child-0-mutated");
        child.setParent(storage.load(FkBenchParent.class, "p0", tx));
        final io.github.xdstorage.exceptions.XdStorageException honest = assertThrows(
                io.github.xdstorage.exceptions.XdStorageException.class,
                () -> storage.save(child, tx),
                "the insert with the existing id = the honest refusal");
        assertTrue(String.valueOf(honest.getMessage()).contains("is exists"),
                "THE PHANTOM VETO: the refusal says «" + honest.getMessage()
                        + "» — the stale id-cache veto, not the honest «is exists»");
        storage.rollbackTransaction(tx);
        // the honest mutation path: load + update
        final IXdStorageTransaction utx = storage.beginTransaction();
        final FkBenchChild loaded = storage.load(FkBenchChild.class, "p0-c0", utx);
        assertNotNull(loaded);
        loaded.setLabel("child-0-mutated");
        storage.update(loaded, utx);
        storage.commitTransaction(utx);
        final IXdStorageTransaction vtx = storage.beginTransaction();
        assertEquals("child-0-mutated", storage.load(FkBenchChild.class, "p0-c0", vtx).getLabel(),
                "the mutation landed");
        storage.rollbackTransaction(vtx);
    }

    @Test
    @DisplayName("shape C: the pre-tx state survives the reopen after the vetoed delete")
    public void theStateSurvivesTheReopenAfterTheVeto() throws Exception {
        seed();
        refusedDelete();
        storage.shutdown();
        storage = XdStorageProvider.newOrGetFileStorage(
                "fk-poison-pin-reopen-" + System.nanoTime(), STORAGE_PATH, 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction();
        final FkBenchChild child = storage.load(FkBenchChild.class, "p0-c0", tx);
        assertNotNull(child, "THE PERSISTED POISON: the reopen lost the child the veto "
                + "never legally deleted");
        assertEquals("child-0", child.getLabel());
        storage.rollbackTransaction(tx);
    }
}
