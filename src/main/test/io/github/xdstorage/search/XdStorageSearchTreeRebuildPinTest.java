package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.XdPlanet;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SEARCHREBUILD (docs/tasks/2.2.0/62): THE TORN-SEARCH-INDEX CONTRACT pins. The search
 * trees are STORED ENTITIES (the headers under {@code indexes/XdStorageBTree/}, the
 * nodes under {@code indexes/XdStorageBTreeNode/} — the shared global node-id
 * namespace); a torn header refused the first {@code find()} loudly while
 * {@code load()} served (the 55 asymmetry: the data side intact). THESE PINS PIN THE
 * CURRENT LOUD CONTRACT — the regression guard the future rebuild (the task's
 * implementation round) flips one by one: the torn-tree find serves, the pair rule,
 * the durability.
 *
 * <p>THE WALL LEDGER (2026-12-04, the implementation round reverted per the house
 * revert-rule — see the task file): the torn-tree RESET requires reaching through
 * FOUR layers of engine semantics, each with its own refusal shape — (1) the broken
 * resource instance's prepare-lock (the manager's map holds it for the session), (2)
 * the class-cache record states + the ownership veto («concurrent modification»), (3)
 * the staged-delete tombstone machine («trying to insert deleted object» — the
 * delete+insert pair in one transaction is the DESIGNED refusal), (4) the id-index
 * trees (the keys are the XdStorageBTreeId OBJECTS — the toString() spelling misses
 * silently). The furthest-reaching flow (the two internal transactions + the eviction
 * and the file-level reset) got the tombstone past and stopped at the class-cache
 * veto — the reset design = the design round's deliverable, not an RC-session patch.</p>
 */
@DisplayName("SEARCHREBUILD: контракт порванного поискового индекса — громко, данные целы")
public class XdStorageSearchTreeRebuildPinTest {

    @TempDir
    Path folder;

    private Path writePlanets(final String tag, final int count) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-w-" + tag + "-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < count; i++) {
                final XdPlanet p = new XdPlanet();
                p.setId((long) (100 + i));
                p.setName("planet-" + i);
                p.setWaterPercent(50 + i);
                storage.save(p, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    private Path searchTreeFile(final Path db) {
        return db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-XdPlanet-planet_idx.yaml");
    }

    private Path keyTreeFile(final Path db) {
        return db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-XdPlanet-key_planet_idx.yaml");
    }

    private Collection<XdPlanet> findPlanet(final IXdFileStorage storage, final String name) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(XdPlanet.class, "planet_idx",
                    new XdStorageSearchQuery(
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, name), null), tx);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    private void tearToThird(final Path header) throws Exception {
        final byte[] all = Files.readAllBytes(header);
        final byte[] torn = Arrays.copyOf(all, all.length / 3);
        Files.write(header, torn);
        assertTrue(!new String(torn, StandardCharsets.UTF_8).contains("planet-4"),
                "the cut drops the tail entries (the truncation proof)");
    }

    private static String failureChain(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(c.getMessage()).append(" | ");
        }
        return out.toString();
    }

    @Test
    @DisplayName("torn search-tree header: find() = громкий отказ (TRUNCATED), load() цел — асимметрия 55")
    public void tornSearchTreeHeader_TheFindRefusesLoudly_TheLoadServes() throws Exception {
        final Path db = writePlanets("torn", 5);
        tearToThird(searchTreeFile(db));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            try {
                findPlanet(storage, "planet-1");
                throw new AssertionError("the torn search tree must refuse the find loudly"
                        + " (the current contract — the rebuild round flips this pin)");
            } catch (final AssertionError rethrow) {
                throw rethrow;
            } catch (final Exception refusal) {
                final String chain = failureChain(refusal);
                assertTrue(chain.contains("TRUNCATED") || chain.contains("no EOF sentinel"),
                        "the refusal names the torn base: " + chain);
                assertTrue(chain.contains("XdStorageBTree-XdPlanet-planet_idx"),
                        "the refusal names the torn file: " + chain);
            }
            // THE 55 ASYMMETRY: the data side serves whole while the index refuses
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                for (long id = 100; id < 105; id++) {
                    final XdPlanet p = storage.load(XdPlanet.class, id, tx);
                    assertTrue(p != null, "the record " + id + " serves (the data side intact)");
                }
                storage.commitTransaction(tx);
            } finally {
                storage.rollbackTransaction(tx);
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("torn key-tree (сиблинг пары): find() ОБСЛУЖИВАЕТ — читатель ходит по search-дереву")
    public void tornKeyTree_TheFindServes_TheReadPathTolerates() throws Exception {
        // THE DISCOVERED SEMANTICS (the contract-pin round, 2026-12-04): the FIND path
        // walks the SEARCH tree only — the KEY tree serves the WRITE path (the
        // idempotence guard, the update/delete lookups). A torn key tree leaves the
        // finds serving; the write side meets the same loud torn refusal at its next
        // tree read. The pair is indivisible for WRITES, tolerated for READS — the
        // future rebuild round owns the write-side posture decision.
        final Path db = writePlanets("pair", 5);
        tearToThird(keyTreeFile(db));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-p-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(storage, "planet-1");
            assertEquals(1, found.size(), "the find tolerates the torn key tree (the read path)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("здоровая папка: find() обслуживает (контроль — гард против пере-отказа)")
    public void healthyFolder_TheFindServes_TheControl() throws Exception {
        final Path db = writePlanets("healthy", 5);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-h-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(storage, "planet-1");
            assertEquals(1, found.size(), "the healthy index serves the find");
            assertEquals("planet-1", found.iterator().next().getName(), "the right record");
        } finally {
            storage.shutdown();
        }
    }
}
