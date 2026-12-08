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

package solarsys;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solarsys.model.Moon;
import solarsys.model.Planet;
import solarsys.model.PlanetType;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The cross-transaction link contract: the child saved alone in tx A, the parent saved
 * alone in tx B, the pair linked in tx C (both loaded fresh, the child joins the parent's
 * collection, the parent updated — one atomic commit), and tx D reads the parent and
 * receives the child through the {@code @XdStorageLoadByGetMethod} lazy getter.
 * The back-refs are deliberately unset in A/B: the link must come from the collection
 * side only.
 */
class SolarCrossTxLinkTest {

    @Test
    void childTxAParentTxBLinkTxCLazyGetterInTxD(@TempDir final Path dir) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "xtx-link-test", dir.toString(), 200,
                FilesFormat.YAML,
                new XdStorageConfig.Builder().journalWrites(true).build());
        try {
            // ── tx A: the moon saved STANDALONE (no parent back-ref, no collection) ──
            final Moon moon = new Moon("Naiad", 33.0, 1989);
            inTx(storage, tx -> storage.save(moon, tx));
            assertNotNull(moon.getId(), "save must assign the id");

            // ── tx B: the planet saved STANDALONE (empty moons collection, no star) ──
            final Planet planet = new Planet("Neptune", PlanetType.ICE_GIANT, 30.07);
            inTx(storage, tx -> storage.save(planet, tx));
            assertNotNull(planet.getId(), "save must assign the id");

            // ── tx C: BOTH loaded fresh in ONE tx, the child joins the collection,
            //    the parent is updated — the link commits atomically ──
            inTx(storage, tx -> {
                final Planet freshPlanet = loadPlanetByName(storage, tx, "Neptune");
                final Moon freshMoon = storage.load(Moon.class, moon.getId(), tx);
                assertNotNull(freshPlanet, "the parent from tx B must be visible in tx C");
                assertNotNull(freshMoon, "the child from tx A must be visible in tx C");
                freshPlanet.getMoons().add(freshMoon);
                storage.update(freshPlanet, tx);
            });

            // ── tx D: the parent read + the child through the lazy getter, in-tx ──
            inTx(storage, tx -> {
                final Planet reloaded = loadPlanetByName(storage, tx, "Neptune");
                assertNotNull(reloaded, "the parent must be readable in tx D");
                final List<Moon> moons = reloaded.getMoons(); // the lazy fires here
                assertEquals(1, moons.size(), "the lazy getter must serve the child linked in tx C");
                final Moon served = moons.get(0);
                assertEquals("Naiad", served.getName(), "the child's fields must survive the link");
                assertEquals(33.0, served.getRadiusKm(), 1e-9);
                assertEquals(1989, served.getDiscoveredYear());
                System.out.println("[xtx] lazy served the child: " + served.getName()
                        + " id=" + served.getId()
                        + " back-ref planet=" + (served.getPlanet() == null ? "null" : served.getPlanet().getName()));
            });
        } finally {
            storage.shutdown();
        }
    }

    /** One transaction per body: begin → run → commit; any failure rolls back loudly. */
    private interface TxBody {
        void run(IXdStorageTransaction tx) throws XdStorageException;
    }

    private static void inTx(final IXdFileStorage storage, final TxBody body) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            body.run(tx);
            storage.commitTransaction(tx);
        } catch (final Exception e) {
            tx.rollback();
            throw e;
        }
    }

    private static Planet loadPlanetByName(final IXdFileStorage storage, final IXdStorageTransaction tx,
                                           final String name) throws XdStorageException {
        final Collection<Planet> found = storage.load(Planet.class, "by_planet_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx);
        return found.isEmpty() ? null : found.iterator().next();
    }
}
