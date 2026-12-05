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
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.entities.XdPlanet;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SEARCHREBUILD 62, PHASE-1 PROBE (the (a)-internal-tx experiment — the decisive
 * question the wall ledger's round 6 stopped at): after a COMMITTED delete of a
 * tree-header entity, does a FRESH-transaction save of the SAME id still hit the
 * class-cache mutator's veto («concurrent modification»)? THE TREES ARE STORED
 * ENTITIES WHOSE ID IS THE {@link XdStorageBTreeId} ITSELF (StoreAsSingleObject — the
 * header file = the id's spelling), so the re-creation MUST reuse the id — the veto's
 * exact territory.
 *
 * <p>THE STATIC MAP this probe arbitrates: the committed delete sets
 * {@code change = undefined} with the comment «транзакции из будущего могут повторно
 * использовать этот ID для вставок» (XdStorageCacheRecord:955–962) — the designed
 * re-use — BUT the insert path's existing-record branch answers «concurrent
 * modification» whenever {@code isChangedByTransaction(freshTx)} is false
 * (XdStorageCacheMutator:160–165) and nothing visible removes the record from
 * {@code cache.records()} on a committed delete. Three arms decide: (1) the
 * plain-data micro-probe — delete→re-insert the same id, no trees (the baseline
 * semantics); (2) the tree-header micro-probe — the same shape on the XdStorageBTree
 * class (the infra cache, the files intact); (3) the FULL torn arc — the real torn
 * header, both tree entities deleted in one tx, then the fresh-tx same-id saves, then
 * the next find. The evidence = this test's [PROBE-*] stdout lines PLUS the mutator's
 * own ERROR lines in the maven log (the record states are printed there: state=,
 * ownerTx=). THIS IS A PROBE: its assertions pin the OBSERVED behavior — the probe
 * passes by documenting reality, whichever way it falls; the verdict feeds the wall
 * ledger (docs/tasks/2.2.0/62).
 */
@DisplayName("PHASE-1 PROBE (a)-internal-tx: переживает ли вето class-cache committed delete")
public class XdStorageSearchTreeInternalTxProbeTest {

    @TempDir
    Path folder;

    private Path writePlanets(final String tag, final int count) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("probe-w-" + tag + "-" + System.nanoTime(),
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

    private void tearToThird(final Path header) throws Exception {
        final byte[] all = Files.readAllBytes(header);
        Files.write(header, Arrays.copyOf(all, all.length / 3));
    }

    private static String failureChain(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(c.getMessage()).append(" | ");
        }
        return out.toString();
    }

    @Test
    @DisplayName("ARM 1 — plain-data: delete→commit→re-insert ТОТ ЖЕ id свежей tx: вето или designed re-use?")
    public void arm1_PlainData_DeleteCommitReinsertSameId() throws Exception {
        final Path db = writePlanets("arm1", 5);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("probe-a1-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdPlanet victim = new XdPlanet();
            victim.setId(100L);
            victim.setName("planet-0");
            storage.delete(victim, tx);
            storage.commitTransaction(tx);

            tx = storage.beginTransaction(60_000L);
            final XdPlanet reBorn = new XdPlanet();
            reBorn.setId(100L);
            reBorn.setName("planet-0-reborn");
            reBorn.setWaterPercent(77);
            String reinsertOutcome;
            try {
                storage.save(reBorn, tx);
                storage.commitTransaction(tx);
                reinsertOutcome = "GREEN: the re-insert committed (no veto)";
            } catch (final Exception veto) {
                tx.rollback();
                reinsertOutcome = "RED: " + failureChain(veto);
            }
            System.out.println("[PROBE-ARM1] VERDICT: " + reinsertOutcome);
            assertTrue(reinsertOutcome.startsWith("GREEN") || reinsertOutcome.startsWith("RED"),
                    "the probe documents the outcome: " + reinsertOutcome);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ARM 2 — tree-header: delete→commit→re-insert ТОТ ЖЕ XdStorageBTreeId свежей tx (infra cache)")
    public void arm2_TreeHeader_DeleteCommitReinsertSameId() throws Exception {
        final Path db = writePlanets("arm2", 5);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("probe-a2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final XdStorageBTreeId treeId = new XdStorageBTreeId(XdPlanet.class, "planet_idx");
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageBTree victim = new XdStorageBTree(treeId, false, 16);
            String deleteOutcome;
            try {
                storage.delete(victim, tx);
                storage.commitTransaction(tx);
                deleteOutcome = "the delete committed";
            } catch (final Exception e) {
                tx.rollback();
                deleteOutcome = "the delete REFUSED: " + failureChain(e);
            }
            System.out.println("[PROBE-ARM2] " + deleteOutcome);

            tx = storage.beginTransaction(60_000L);
            final XdStorageBTree fresh = new XdStorageBTree(treeId, false, 16);
            String reinsertOutcome;
            try {
                storage.save(fresh, tx);
                storage.commitTransaction(tx);
                reinsertOutcome = "GREEN: the fresh tree committed (no veto)";
            } catch (final Exception veto) {
                tx.rollback();
                reinsertOutcome = "RED: " + failureChain(veto);
            }
            System.out.println("[PROBE-ARM2] VERDICT: " + reinsertOutcome);
            assertTrue(reinsertOutcome.startsWith("GREEN") || reinsertOutcome.startsWith("RED"),
                    "the probe documents the outcome: " + reinsertOutcome + " (delete: " + deleteOutcome + ")");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ARM 3 — ПОЛНЫЙ torn-арк: порванный header → deletes обеих деревьев → fresh-tx same-id saves")
    public void arm3_FullTornArc_DeletesThenFreshSameIdSaves() throws Exception {
        final Path db = writePlanets("arm3", 5);
        tearToThird(searchTreeFile(db));
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("probe-a3-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final XdStorageBTreeId searchId = new XdStorageBTreeId(XdPlanet.class, "planet_idx");
            final XdStorageBTreeId keyId = new XdStorageBTreeId(XdPlanet.class, "key_planet_idx");

            // STEP A: the find refuses loudly (the known contract — the broken
            // resource instance is now in the manager's map)
            String findOutcome;
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                storage.load(XdPlanet.class, "planet_idx",
                        new io.github.xdstorage.search.query.XdStorageSearchQuery(
                                new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                        io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                        "planet-1"), null), tx);
                tx.rollback();
                findOutcome = "A: the find SERVED (unexpected — the pin 1 contract broke)";
            } catch (final Exception refusal) {
                findOutcome = "A: the find refused: " + failureChain(refusal).substring(0,
                        Math.min(160, failureChain(refusal).length()));
            }
            System.out.println("[PROBE-ARM3] " + findOutcome);

            // STEP B: the internal delete-tx — BOTH tree entities by their ids
            String deleteOutcome;
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.delete(new XdStorageBTree(searchId, false, 16), tx);
                storage.delete(new XdStorageBTree(keyId, false, 16), tx);
                storage.commitTransaction(tx);
                deleteOutcome = "B: BOTH deletes committed";
            } catch (final Exception e) {
                tx.rollback();
                deleteOutcome = "B: the deletes REFUSED: " + failureChain(e);
            }
            System.out.println("[PROBE-ARM3] " + deleteOutcome);

            // STEP C: the FRESH-tx same-id saves — THE DECISIVE QUESTION
            tx = storage.beginTransaction(60_000L);
            final XdStorageBTree freshSearch = new XdStorageBTree(searchId, false, 16);
            final XdStorageBTree freshKey = new XdStorageBTree(keyId, false, 16);
            String saveOutcome;
            try {
                storage.save(freshSearch, tx);
                storage.save(freshKey, tx);
                storage.commitTransaction(tx);
                saveOutcome = "C: GREEN — both fresh trees committed (NO veto)";
            } catch (final Exception veto) {
                tx.rollback();
                saveOutcome = "C: RED — " + failureChain(veto);
            }
            System.out.println("[PROBE-ARM3] " + saveOutcome);

            // STEP D: does the NEXT find serve (the resource-instance layer)?
            String postFindOutcome;
            try {
                final IXdStorageTransaction ftx = storage.beginTransaction(60_000L);
                final java.util.Collection<XdPlanet> found = storage.load(XdPlanet.class, "planet_idx",
                        new io.github.xdstorage.search.query.XdStorageSearchQuery(
                                new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                        io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                        "planet-1"), null), ftx);
                ftx.rollback();
                postFindOutcome = "D: the find SERVED, records=" + found.size();
            } catch (final Exception e) {
                postFindOutcome = "D: the find still refused: " + failureChain(e).substring(0,
                        Math.min(160, failureChain(e).length()));
            }
            System.out.println("[PROBE-ARM3] " + postFindOutcome);

            assertTrue(findOutcome.startsWith("A: the find refused")
                            || findOutcome.startsWith("A: the find SERVED"),
                    findOutcome);
            assertNotNull(saveOutcome);
            System.out.println("[PROBE-ARM3] VERDICT LINE: " + saveOutcome + " / " + postFindOutcome);
        } finally {
            storage.shutdown();
        }
    }
}
