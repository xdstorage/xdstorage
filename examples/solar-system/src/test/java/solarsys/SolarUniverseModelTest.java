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

import solarsys.core.SolarSystem;
import solarsys.model.Asteroid;
import solarsys.model.AsteroidBelt;
import solarsys.model.AsteroidSpectralType;
import solarsys.model.BlackHole;
import solarsys.model.Cluster;
import solarsys.model.Comet;
import solarsys.model.CometClass;
import solarsys.model.Galaxy;
import solarsys.model.GalaxyType;
import solarsys.model.Planet;
import solarsys.model.PlanetType;
import solarsys.model.SolarStar;
import solarsys.model.StarSystem;
import solarsys.model.Universe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The universe-model round pin: the belt→asteroid cascade, the rogues and the
 * interstellar comets living outside every collection, and the Universe → Cluster →
 * Galaxy → StarSystem → star chain round-tripping with the embedded black hole.
 */
class SolarUniverseModelTest {

    @Test
    void beltCascadesAsteroidsThroughReopen(@TempDir final Path dir) throws Exception {
        try (final SolarSystem system = SolarSystem.open(dir)) {
            system.addStar(new SolarStar("Sol", "G2V", 1.989e30, 696000, 5772));
            final AsteroidBelt belt = new AsteroidBelt("Main Belt", 2.2, 3.2, 1_000_000L);
            system.addBelt(belt, "Sol");
            system.addAsteroid(new Asteroid("Ceres", 470.0, AsteroidSpectralType.C), "Main Belt");
            final Asteroid vesta = new Asteroid("Vesta", 262.0, AsteroidSpectralType.S);
            vesta.setDiscoveredYear(1807);
            system.addAsteroid(vesta, "Main Belt");
        }

        try (final SolarSystem system = SolarSystem.open(dir)) {
            system.lazyBelt("Main Belt", belt -> {
                final List<Asteroid> asteroids = belt.getAsteroids(); // the lazy fires in-tx
                assertEquals(2, asteroids.size(), "the belt's collection survives the reopen");
                assertTrue(asteroids.stream().anyMatch(a -> "Ceres".equals(a.getName())
                        && a.getSpectralType() == AsteroidSpectralType.C));
                assertTrue(asteroids.stream().anyMatch(a -> "Vesta".equals(a.getName())
                        && Integer.valueOf(1807).equals(a.getDiscoveredYear())));
                // the belt's star back-ref survives as a reference shell (the fields hydrate
                // through storage.load(ref, tx) — the MoonPlanetReferenceLoadTest contract);
                // the app set it on write, the engine preserved it
                assertNotNull(belt.getStar(), "the belt's star back-reference must survive the round-trip");
                System.out.println("[universe] belt asteroids: " + asteroids.size()
                        + ", belt star back-ref shell present = " + (belt.getStar() != null));
            });
        }
    }

    @Test
    void roguePlanetAndInterstellarCometLiveOutsideEveryCollection(@TempDir final Path dir) throws Exception {
        try (final SolarSystem system = SolarSystem.open(dir)) {
            system.addStar(new SolarStar("Sol", "G2V", 1.989e30, 696000, 5772));
            final Planet rogue = new Planet("Simpson", PlanetType.ICE_GIANT, 0);
            rogue.setEccentricity(0.0);
            system.addRoguePlanet(rogue);
            // a BOUND planet of Sol for contrast
            system.addPlanet(new Planet("Earth", PlanetType.TERRESTRIAL, 1.0), "Sol");
            final Comet oumuamua = new Comet("'Oumuamua", 0.1, CometClass.INTERSTELLAR);
            oumuamua.setPerihelionAu(0.25);
            system.addComet(oumuamua, null); // the interstellar: no star, no collection
            final Comet halley = new Comet("Halley", 5.5, CometClass.PERIODIC);
            halley.setOrbitalPeriodYears(75.3);
            system.addComet(halley, "Sol");
        }

        try (final SolarSystem system = SolarSystem.open(dir)) {
            final List<Planet> rogues = system.roguePlanets();
            assertEquals(1, rogues.size(), "only the star-less planet is the rogue");
            assertEquals("Simpson", rogues.get(0).getName());
            assertNull(rogues.get(0).getStar());

            final List<Comet> interstellar = system.interstellarComets();
            assertEquals(1, interstellar.size());
            assertEquals("'Oumuamua", interstellar.get(0).getName());
            assertNull(interstellar.get(0).getStar());

            final Comet halley = system.cometByName("Halley");
            assertNotNull(halley);
            // the back-ref shell: the parent object is filled by the app, loaded as the
            // reference — the class says PERIODIC/bound
            assertEquals(CometClass.PERIODIC, halley.getCometClass());
        }
    }

    @Test
    void universeChainRoundTripsWithEmbeddedBlackHole(@TempDir final Path dir) throws Exception {
        try (final SolarSystem system = SolarSystem.open(dir)) {
            system.addStar(new SolarStar("Sol", "G2V", 1.989e30, 696000, 5772));

            final Universe universe = new Universe();
            universe.setName("The Universe");
            universe.setAgeBillionYears(13.8);
            system.addUniverse(universe);

            final Cluster cluster = new Cluster();
            cluster.setName("Local Group");
            cluster.setDistanceMly(10.0);
            system.addCluster(cluster, "The Universe");

            final Galaxy galaxy = new Galaxy();
            galaxy.setName("Milky Way");
            galaxy.setType(GalaxyType.BARRED_SPIRAL);
            galaxy.setStarCountEstimate(200_000_000_000L);
            galaxy.setDiameterKly(100.0);
            final BlackHole sagittarius = new BlackHole();
            sagittarius.setId("BH-SgrA");
            sagittarius.setName("Sagittarius A*");
            sagittarius.setMassSolarMasses(new BigDecimal("4300000"));
            galaxy.getBlackHoles().add(sagittarius); // embedded: rides in the galaxy's file
            system.addGalaxy(galaxy, "Local Group");

            final StarSystem solarSystem = new StarSystem();
            solarSystem.setName("Solar System");
            system.addStarSystem(solarSystem, "Milky Way");
            system.addStarToSystem("Sol", "Solar System");
        }

        try (final SolarSystem system = SolarSystem.open(dir)) {
            system.lazyUniverse("The Universe", universe -> {
                assertEquals(13.8, universe.getAgeBillionYears(), 1e-9);
                final Cluster cluster = universe.getClusters().get(0); // the lazy fires
                assertEquals("Local Group", cluster.getName());
                final Galaxy galaxy = cluster.getGalaxies().get(0); // the lazy fires
                assertEquals(GalaxyType.BARRED_SPIRAL, galaxy.getType());
                assertEquals(200_000_000_000L, galaxy.getStarCountEstimate());
                // the embedded black hole rides the galaxy's own record — no lazy, plain field
                assertEquals(1, galaxy.getBlackHoles().size());
                final BlackHole bh = galaxy.getBlackHoles().get(0);
                assertEquals("Sagittarius A*", bh.getName());
                assertEquals(new BigDecimal("4300000"), bh.getMassSolarMasses());
                final StarSystem starSystem = galaxy.getStarSystems().get(0); // the lazy fires
                assertEquals("Solar System", starSystem.getName());
                final SolarStar sol = starSystem.getStars().get(0); // the lazy fires
                assertEquals("Sol", sol.getName());
                assertNotNull(sol.getId());
                System.out.println("[universe] chain: " + universe.getName() + " → " + cluster.getName()
                        + " → " + galaxy.getName() + " (" + bh.getName() + ") → " + starSystem.getName()
                        + " → " + sol.getName());
            });
        }
    }
}
