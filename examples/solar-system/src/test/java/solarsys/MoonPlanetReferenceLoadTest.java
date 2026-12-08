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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The reference-hydration contract: a loaded child carries the {@code @XdStorageParentObject}
 * back-reference, and the parent loads THROUGH that reference — {@code storage.load(ref, tx)}
 * hydrates the very same instance in place from the reference's id — instead of a class+id
 * load that would return a separate instance.
 */
class MoonPlanetReferenceLoadTest {

    @Test
    void planetHydratesThroughTheMoonsBackReference(@TempDir final Path dir) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "ref-load-test", dir.toString(), 200,
                FilesFormat.YAML,
                new XdStorageConfig.Builder().journalWrites(true).build());
        try {
            // tx W: the planet and the moon in the cascade flow (the back-ref set)
            final IXdStorageTransaction wx = storage.beginTransaction(60_000L);
            try {
                final Planet planet = new Planet("Neptune", PlanetType.ICE_GIANT, 30.07);
                planet.setRadiusKm(24_622);
                storage.save(planet, wx);
                final Moon moon = new Moon("Triton", 1353.0, 1846);
                moon.setPlanet(planet);              // the back-reference the test navigates
                planet.getMoons().add(moon);
                storage.update(planet, wx);          // the cascade upserts the moon
                storage.commitTransaction(wx);
            } catch (final Exception e) {
                wx.rollback();
                throw e;
            }

            // tx R: load the moon, take the back-reference, hydrate the planet through it
            final IXdStorageTransaction rx = storage.beginTransaction(60_000L);
            try {
                final Collection<Moon> found = storage.load(Moon.class, "by_moon_name",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.EQUALS, "Triton"), null), rx);
                final Moon moon = found.iterator().next();

                final Planet reference = moon.getPlanet();
                assertNotNull(reference, "the back-reference must survive the round-trip");
                System.out.println("[ref] before the hydration: name=" + reference.getName()
                        + " radius=" + reference.getRadiusKm());

                storage.load(reference, rx);         // THE reference load: in place, by the ref's id

                assertSame(reference, moon.getPlanet(),
                        "the hydration must fill the very same reference instance");
                assertEquals("Neptune", reference.getName(), "the fields arrive through the reference");
                assertEquals(PlanetType.ICE_GIANT, reference.getType());
                assertEquals(30.07, reference.getDistanceAu(), 1e-9);
                assertEquals(24_622, reference.getRadiusKm(), 1e-9);
                assertEquals(1, reference.getMoons().size(), "the hydrated planet carries its collection");
                assertTrue(moon.getPlanet().getMoons().stream()
                        .anyMatch(m -> m.getId() != null && moon.getId().equals(m.getId())),
                        "the hydrated planet's collection references the moon back");
                System.out.println("[ref] after the hydration: name=" + reference.getName()
                        + " radius=" + reference.getRadiusKm()
                        + " moons=" + reference.getMoons().size());
            } finally {
                rx.rollback();
            }
        } finally {
            storage.shutdown();
        }
    }
}
