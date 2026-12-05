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
import io.github.xdstorage.exceptions.XdStorageException;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SEARCHREBUILD (docs/tasks/2.2.0/62): THE TORN-SEARCH-INDEX REBUILD pins. The search
 * trees are STORED ENTITIES (the headers under {@code indexes/XdStorageBTree/}, the
 * nodes under {@code indexes/XdStorageBTreeNode/} — the shared global node-id
 * namespace); a torn header refused the first {@code find()} loudly while
 * {@code load()} served (the 55 asymmetry). <strong>THE CONTRACT FLIPPED
 * (2026-12-05, the maintainer's word — the (iii) both-sequenced decision): the
 * prepare detects the torn-IO family and REBUILDS the pair from the data fragments —
 * walk-first (the destroyed data side still refuses loudly, the trees untouched),
 * the pair rule (either tree torn = both reset), the rebuild durable across the
 * reopen.</strong> The old loud-refusal pins ran red-before on the unfixed tree and
 * were inverted by this round; the loud family survives ONLY for the destroyed-data
 * cell (pin 4) and the non-IO families (the five-typed upgrade state — the CCE
 * family, explicitly out).
 *
 * <p>THE REBUILT HEADER NOTE: the old node files of the torn tree become unreferenced
 * litter (the shared global node-id namespace cannot be walked backwards from a dead
 * header — the documented cost, the future sweep story).</p>
 */
@DisplayName("SEARCHREBUILD: рваный поисковый индекс = rebuild-from-data при первом find, долговечно, парно")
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
        Files.write(header, Arrays.copyOf(all, all.length / 3));
        assertTrue(!new String(Arrays.copyOf(all, all.length / 3), StandardCharsets.UTF_8).contains("planet-4"),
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
    @DisplayName("torn search-tree header: find() ОБСЛУЖИВАЕТ после rebuild; запись корректна; reopen долговечен")
    public void tornSearchTreeHeader_TheFindServesAfterRebuild_DurableAcrossReopen() throws Exception {
        final Path db = writePlanets("torn", 5);
        tearToThird(searchTreeFile(db));

        // the first open: the prepare detects the torn header, rebuilds the pair from
        // the data fragments, the find serves the rebuilt index
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(storage, "planet-1");
            assertEquals(1, found.size(), "the rebuilt index serves the find");
            assertEquals("planet-1", found.iterator().next().getName(), "the right record");

            // DIAGNOSTIC: the header files between the find and the loads
            try {
                System.out.println("[SR62-PIN] after find: search-header exists=" + Files.exists(searchTreeFile(db))
                        + " size=" + (Files.exists(searchTreeFile(db)) ? Files.size(searchTreeFile(db)) : -1)
                        + " key-exists=" + Files.exists(keyTreeFile(db)));
            } catch (final Exception probeFailure) {
                System.out.println("[SR62-PIN] probe failed: " + probeFailure);
            }

            // the whole set serves through the rebuilt trees
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                for (long id = 100; id < 105; id++) {
                    assertNotNull(storage.load(XdPlanet.class, id, tx), "the record " + id + " serves");
                }
                storage.commitTransaction(tx);
            } finally {
                storage.rollbackTransaction(tx);
            }
        } finally {
            storage.shutdown();
        }

        // THE DURABILITY: the second open serves WITHOUT rebuilding (the fresh headers
        // are the truth now) — the rebuild is not a per-open dance
        IXdFileStorage second = XdStorageProvider.newOrGetFileStorage("sr-r2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(second, "planet-2");
            assertEquals(1, found.size(), "the rebuilt index survives the reopen");
            assertEquals("planet-2", found.iterator().next().getName(), "the right record after the reopen");
        } finally {
            second.shutdown();
        }
    }

    @Test
    @DisplayName("torn key-tree (сиблинг пары): PAIR RULE — оба дерева reset, find обслуживает")
    public void tornKeyTree_ThePairRebuilds_TheFindServes() throws Exception {
        final Path db = writePlanets("pair", 5);
        tearToThird(keyTreeFile(db));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-p-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(storage, "planet-3");
            assertEquals(1, found.size(), "the pair rule: either torn = both reset, the find serves");
            assertEquals("planet-3", found.iterator().next().getName(), "the right record");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ОБА дерева порваны: pair rule покрывает и эту ячейку — find обслуживает")
    public void bothTreesTorn_ThePairRebuilds_TheFindServes() throws Exception {
        final Path db = writePlanets("both", 5);
        tearToThird(searchTreeFile(db));
        tearToThird(keyTreeFile(db));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-b-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Collection<XdPlanet> found = findPlanet(storage, "planet-4");
            assertEquals(1, found.size(), "both torn = the pair rule resets both, the find serves");
            assertEquals("planet-4", found.iterator().next().getName(), "the right record");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("семейная граница триггера: CCE-цепочка (five-typed) НЕ считается torn-IO — recovery не стреляет")
    public void nonIoFamily_TheTriggerStaysNarrow() {
        // the five-typed upgrade state = the CCE family — explicitly NOT the rebuild
        // trigger (the EMBEDDING upgrade row's manual recipe stands). The family walk
        // must reject it at ANY depth of the cause chain.
        final Throwable cceChain = new XdStorageException("wrapper",
                new RuntimeException("mid", new ClassCastException(
                        "io.github.xdstorage.entities.XdPlanet cannot be cast to java.lang.String")));
        assertTrue(!XdStorageSearchManager.isStorageIoTornFamily(cceChain),
                "the CCE family must NOT match the torn-IO trigger (the five-typed state keeps the manual recipe)");
        // the marker at ANY depth = matched
        final Throwable deepMarker = new RuntimeException("outer",
                new RuntimeException("io.github.xdstorage.exceptions.XdStorageIOException: TRUNCATED somewhere"));
        assertTrue(XdStorageSearchManager.isStorageIoTornFamily(deepMarker),
                "the marker at the cause-chain depth must match");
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

    @Test
    @DisplayName("уничтоженная data-сторона + рваный header: громкий отказ, деревья НЕ тронуты (walk-first)")
    public void destroyedDataSide_TheLoudRefusalStands_TheTreesUntouched() throws Exception {
        final Path db = writePlanets("dead-data", 5);
        final Path header = searchTreeFile(db);
        final byte[] tornBytes = Arrays.copyOf(Files.readAllBytes(header),
                Files.readAllBytes(header).length / 3);
        Files.write(header, tornBytes);
        // destroy a data fragment too — nothing recoverable
        final Path fragment = db.resolve("data").resolve("XdPlanet").resolve("XdPlanet-100.yaml");
        Files.write(fragment, Arrays.copyOf(Files.readAllBytes(fragment), 20));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sr-dd-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            String chain = null;
            try {
                findPlanet(storage, "planet-1");
                throw new AssertionError("the destroyed data side must refuse the rebuild loudly");
            } catch (final AssertionError rethrow) {
                throw rethrow;
            } catch (final Exception refusal) {
                chain = failureChain(refusal);
                assertTrue(chain.contains("cannot rebuild from the data fragments")
                                || chain.contains("does not serve"),
                        "the refusal names the data side's own failure (walk-first): " + chain);
            }
            // WALK-FIRST: the trees stay torn — no silent reset without the data
            final byte[] stillTorn = Files.readAllBytes(searchTreeFile(db));
            assertTrue(Arrays.equals(tornBytes, stillTorn),
                    "the torn header stays torn BYTE-FOR-BYTE (no reset without the data): "
                            + stillTorn.length + " bytes vs the torn " + tornBytes.length);
        } finally {
            storage.shutdown();
        }
    }
}
