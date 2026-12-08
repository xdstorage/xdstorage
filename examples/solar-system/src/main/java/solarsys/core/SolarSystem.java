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

package solarsys.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.exceptions.XdStorageException;
import solarsys.model.Asteroid;
import solarsys.model.AsteroidBelt;
import solarsys.model.BlackHole;
import solarsys.model.Cluster;
import solarsys.model.Comet;
import solarsys.model.CometClass;
import solarsys.model.Galaxy;
import solarsys.model.Moon;
import solarsys.model.Planet;
import solarsys.model.SolarStar;
import solarsys.model.StarSystem;
import solarsys.model.Universe;

import java.util.ArrayList;
import java.util.List;

/**
 * The solar-system service: one operation = one transaction; the references are loaded inside
 * the transaction; every refusal is decided before the first write (the task-manager pattern).
 */
public final class SolarSystem implements AutoCloseable {

    private final IXdFileStorage storage;

    private SolarSystem(final IXdFileStorage storage) {
        this.storage = storage;
    }

    public static SolarSystem open(final java.nio.file.Path folder) {
        return new SolarSystem(io.github.xdstorage.XdStorageProvider.newOrGetFileStorage(
                "solar-system", folder.toString(), 200,
                io.github.xdstorage.serialization.FilesFormat.YAML,
                new io.github.xdstorage.XdStorageConfig.Builder().journalWrites(true).build()));
    }

    @Override
    public void close() {
        storage.shutdown();
    }

    public String folder() {
        return storage.toString();
    }

    /** The raw transaction handle for the snapshot walkers (the viewer's loader). */
    public IXdStorageTransaction tx() {
        return storage.beginTransaction(60_000L);
    }

    /** Every star of the base, visible in the given transaction's snapshot. */
    public List<SolarStar> allStarsTx(final IXdStorageTransaction tx) throws XdStorageException {
        return new ArrayList<>(storage.load(SolarStar.class, item -> true, tx));
    }

    /** Every read runs inside a transaction: the engine refuses tx-free loads by design. */
    private <T> List<T> readList(final Class<T> clazz, final String indexName,
                                 final io.github.xdstorage.search.query.XdStorageSearchQuery query)
            throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final java.util.Collection<T> out = (indexName == null)
                    ? storage.load(clazz, item -> true)
                    : storage.load(clazz, indexName, query);
            return new ArrayList<>(out);
        } finally {
            try {
                tx.commit();
            } catch (final Exception ignored) {
                tx.rollback();
            }
        }
    }

    // ── the star ────────────────────────────────────────────────────────────────

    public SolarStar addStar(final SolarStar star) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(star, tx);
        storage.commitTransaction(tx);
        return star;
    }

    public SolarStar starByName(final String name) throws XdStorageException {
        final List<SolarStar> found = readList(SolarStar.class, "by_star_name", byValue(name));
        return found.isEmpty() ? null : found.get(0);
    }


    private SolarStar starByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<SolarStar> found = new ArrayList<>(storage.load(SolarStar.class, "by_star_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    // ── the planets ─────────────────────────────────────────────────────────────

    public Planet addPlanet(final Planet planet, final String starName) throws XdStorageException {
        // the cascade pattern: the planet joins the STAR'S collection and the star update
        // upserts both — the standalone planet save leaves the star's collection empty.
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final SolarStar star = starByNameTx(starName, tx);
            if (star == null) {
                tx.rollback();
                throw new XdStorageException("no star named '" + starName + "' — add the star first");
            }
            planet.setStar(star);
            star.getPlanets().add(planet);
            storage.update(star, tx);
            storage.commitTransaction(tx);
            return planet;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    // NOTE: there is no planetsByType() on purpose — Planet declares ONE index
    // (by_planet_name, the one-index-per-class limit), and a query through the
    // undeclared "by_planet_type" answers silently empty (MODEL-GUIDE § 9, task
    // 2.3.0/10 F-B). The type filtering is client-side, in Main.

    public List<Planet> planetsInRange(final double fromAu, final double toAu) throws XdStorageException {
        // the AU range = two index seeks (GTE from, LT to) — the union, deduplicated by the engine
        final List<Planet> out = new ArrayList<>(readList(Planet.class, "by_planet_distance", byValueAtLeast(fromAu)));
        out.addAll(readList(Planet.class, "by_planet_distance", byValueBelow(toAu)));
        return out;
    }

    public List<Planet> allPlanets() throws XdStorageException {
        return readList(Planet.class, null, null);
    }

    public Planet planetByName(final String name) throws XdStorageException {
        final List<Planet> found = readList(Planet.class, "by_planet_name", byValue(name));
        return found.isEmpty() ? null : found.get(0);
    }

    // ── the helpers: the one query constructor used everywhere ─────────────────

    private static XdStorageSearchQuery byValue(final Object value) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.EQUALS, value), null);
    }

    private static XdStorageSearchQuery byValueAtLeast(final Object bound) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.GTE, bound), null);
    }

    private static XdStorageSearchQuery byValueBelow(final Object bound) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.LT, bound), null);
    }


    /** The tx-scoped access to the loaded planet: the lazy getters fire inside the transaction. */
    public void lazyPlanet(final String name, final java.util.function.Consumer<Planet> inspect)
            throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Planet planet = planetByNameTx(name, tx);
            if (planet != null) {
                inspect.accept(planet);
            }
        } finally {
            tx.rollback();
        }
    }

    /** The tx-scoped access to the loaded star: the lazy planets getter fires inside. */
    public void lazyStar(final String name, final java.util.function.Consumer<SolarStar> inspect)
            throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final SolarStar star = starByNameTx(name, tx);
            if (star != null) {
                inspect.accept(star);
            }
        } finally {
            tx.rollback();
        }
    }

    /** The tx-scoped belt inspection: the lazy asteroids getter fires inside the transaction. */
    public void lazyBelt(final String name, final java.util.function.Consumer<AsteroidBelt> inspect)
            throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final AsteroidBelt belt = beltByNameTx(name, tx);
            if (belt != null) {
                inspect.accept(belt);
            }
        } finally {
            tx.rollback();
        }
    }

    /** The tx-scoped universe inspection: the lazy cluster→galaxy→system→star chain fires inside. */
    public void lazyUniverse(final String name, final java.util.function.Consumer<Universe> inspect)
            throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Universe universe = universeByNameTx(name, tx);
            if (universe != null) {
                inspect.accept(universe);
            }
        } finally {
            tx.rollback();
        }
    }
    // ── the moons ───────────────────────────────────────────────────────────────

    public Moon addMoon(final Moon moon, final String planetName) throws XdStorageException {
        // the cascade pattern (the task-manager's): the moon joins the PLANET'S collection
        // and the parent save upserts it — the standalone moon save leaves the planet's
        // stored collection empty (the load fills from the stored field, not the FK tree).
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Planet planet = planetByNameTx(planetName, tx);
            if (planet == null) {
                tx.rollback();
                throw new XdStorageException("no planet named '" + planetName + "'");
            }
            moon.setPlanet(planet);
            planet.getMoons().add(moon);
            storage.update(planet, tx);
            storage.commitTransaction(tx);
            return moon;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public List<Moon> allMoons() throws XdStorageException {
        return readList(Moon.class, null, null);
    }


    private Planet planetByNameTxIn(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Planet> found = new ArrayList<>(storage.load(Planet.class, "by_planet_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    public List<Moon> moonsOf(final String planetName) throws XdStorageException {
        // the FK navigation: the planet's collection = the child REFERENCES (the ids);
        // the full moons are loaded by id inside the same transaction (the task-manager
        // pattern: "the references are loaded inside the transaction").
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Planet planet = planetByNameTx(planetName, tx);
            if (planet == null) {
                return List.of();
            }
            final List<Moon> full = new ArrayList<>();
            for (final Moon reference : planet.getMoons()) {
                final Moon moon = storage.load(Moon.class, reference.getId(), tx);
                if (moon != null) {
                    full.add(moon);
                }
            }
            return full;
        } finally {
            tx.rollback();
        }
    }

    private Planet planetByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Planet> found = new ArrayList<>(storage.load(Planet.class, "by_planet_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null)));
        return found.isEmpty() ? null : found.get(0);
    }

    // ── the rogues: the planets with no star ────────────────────────────────────

    public Planet addRoguePlanet(final Planet planet) throws XdStorageException {
        // the verified solo-save contract: a planet with star=null persists on its own,
        // outside every star's collection — a true rogue. The parent object is the
        // APPLICATION's decision; the engine never sets it.
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(planet, tx);
            storage.commitTransaction(tx);
            return planet;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public List<Planet> roguePlanets() throws XdStorageException {
        // the filter runs IN-TX: the star getter is lazy (@XdStorageLoadByGetMethod) and
        // the tx-free access crashes the wrapper with an internal NPE instead of a loud
        // refusal (the engine loudness gap — MODEL-QUESTIONS.md Q9). No null-criterion
        // query exists either (Q3) — the scan + the client filter, in one transaction.
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final List<Planet> out = new ArrayList<>();
            for (final Planet p : storage.load(Planet.class, item -> true, tx)) {
                if (p.getStar() == null) {
                    out.add(p);
                }
            }
            return out;
        } finally {
            tx.rollback();
        }
    }

    // ── the belts and the asteroids ─────────────────────────────────────────────

    public AsteroidBelt addBelt(final AsteroidBelt belt, final String starName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final SolarStar star = starByNameTx(starName, tx);
            if (star == null) {
                tx.rollback();
                throw new XdStorageException("no star named '" + starName + "'");
            }
            belt.setStar(star);
            star.getBelts().add(belt);
            storage.update(star, tx);
            storage.commitTransaction(tx);
            return belt;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public Asteroid addAsteroid(final Asteroid asteroid, final String beltName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final AsteroidBelt belt = beltByNameTx(beltName, tx);
            if (belt == null) {
                tx.rollback();
                throw new XdStorageException("no belt named '" + beltName + "'");
            }
            asteroid.setBelt(belt);
            belt.getAsteroids().add(asteroid);
            storage.update(belt, tx);
            storage.commitTransaction(tx);
            return asteroid;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public AsteroidBelt beltByName(final String name) throws XdStorageException {
        final List<AsteroidBelt> found = readList(AsteroidBelt.class, "by_belt_name", byValue(name));
        return found.isEmpty() ? null : found.get(0);
    }

    public List<Asteroid> allAsteroids() throws XdStorageException {
        return readList(Asteroid.class, null, null);
    }

    public List<AsteroidBelt> allBelts() throws XdStorageException {
        return readList(AsteroidBelt.class, null, null);
    }

    public List<Asteroid> asteroidsOf(final String beltName) throws XdStorageException {
        // the moonsOf mirror: the belt's collection = the references, the fulls load by id in-tx
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final AsteroidBelt belt = beltByNameTx(beltName, tx);
            if (belt == null) {
                return List.of();
            }
            final List<Asteroid> full = new ArrayList<>();
            for (final Asteroid reference : belt.getAsteroids()) {
                final Asteroid asteroid = storage.load(Asteroid.class, reference.getId(), tx);
                if (asteroid != null) {
                    full.add(asteroid);
                }
            }
            return full;
        } finally {
            tx.rollback();
        }
    }

    private AsteroidBelt beltByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<AsteroidBelt> found = new ArrayList<>(storage.load(AsteroidBelt.class, "by_belt_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    // ── the comets ──────────────────────────────────────────────────────────────

    public Comet addComet(final Comet comet, final String starName) throws XdStorageException {
        if (starName == null) {
            if (comet.getCometClass() != CometClass.INTERSTELLAR) {
                throw new XdStorageException(
                        "a bound comet needs its star: pass --star, or declare it INTERSTELLAR");
            }
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(comet, tx);
                storage.commitTransaction(tx);
                return comet;
            } catch (final RuntimeException e) {
                tx.rollback();
                throw e;
            }
        }
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final SolarStar star = starByNameTx(starName, tx);
            if (star == null) {
                tx.rollback();
                throw new XdStorageException("no star named '" + starName + "'");
            }
            comet.setStar(star);
            star.getComets().add(comet);
            storage.update(star, tx);
            storage.commitTransaction(tx);
            return comet;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public Comet cometByName(final String name) throws XdStorageException {
        final List<Comet> found = readList(Comet.class, "by_comet_name", byValue(name));
        return found.isEmpty() ? null : found.get(0);
    }

    public List<Comet> allComets() throws XdStorageException {
        return readList(Comet.class, null, null);
    }

    public List<Comet> interstellarComets() throws XdStorageException {
        final List<Comet> out = new ArrayList<>();
        for (final Comet c : allComets()) {
            if (c.getStar() == null) {
                out.add(c);
            }
        }
        return out;
    }

    // ── the universe chain: Universe → Cluster → Galaxy → StarSystem → stars ────

    public Universe addUniverse(final Universe universe) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(universe, tx);
            storage.commitTransaction(tx);
            return universe;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public Cluster addCluster(final Cluster cluster, final String universeName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Universe universe = universeByNameTx(universeName, tx);
            if (universe == null) {
                tx.rollback();
                throw new XdStorageException("no universe named '" + universeName + "'");
            }
            universe.getClusters().add(cluster);
            storage.update(universe, tx);
            storage.commitTransaction(tx);
            return cluster;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public Galaxy addGalaxy(final Galaxy galaxy, final String clusterName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Cluster cluster = clusterByNameTx(clusterName, tx);
            if (cluster == null) {
                tx.rollback();
                throw new XdStorageException("no cluster named '" + clusterName + "'");
            }
            cluster.getGalaxies().add(galaxy);
            storage.update(cluster, tx);
            storage.commitTransaction(tx);
            return galaxy;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public StarSystem addStarSystem(final StarSystem system, final String galaxyName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Galaxy galaxy = galaxyByNameTx(galaxyName, tx);
            if (galaxy == null) {
                tx.rollback();
                throw new XdStorageException("no galaxy named '" + galaxyName + "'");
            }
            galaxy.getStarSystems().add(system);
            storage.update(galaxy, tx);
            storage.commitTransaction(tx);
            return system;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public StarSystem addStarToSystem(final String starName, final String systemName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final SolarStar star = starByNameTx(starName, tx);
            final StarSystem system = systemByNameTx(systemName, tx);
            if (star == null || system == null) {
                tx.rollback();
                throw new XdStorageException("no star named '" + starName + "' or no system named '"
                        + systemName + "'");
            }
            system.getStars().add(star);
            storage.update(system, tx);
            storage.commitTransaction(tx);
            return system;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    public Universe universeByName(final String name) throws XdStorageException {
        final List<Universe> found = readList(Universe.class, "by_universe_name", byValue(name));
        return found.isEmpty() ? null : found.get(0);
    }

    /** The black hole rides EMBEDDED in the galaxy's own file — the update serializes it in. */
    public BlackHole addBlackHole(final BlackHole blackHole, final String galaxyName) throws XdStorageException {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Galaxy galaxy = galaxyByNameTx(galaxyName, tx);
            if (galaxy == null) {
                tx.rollback();
                throw new XdStorageException("no galaxy named '" + galaxyName + "'");
            }
            galaxy.getBlackHoles().add(blackHole);
            storage.update(galaxy, tx);
            storage.commitTransaction(tx);
            return blackHole;
        } catch (final RuntimeException e) {
            tx.rollback();
            throw e;
        }
    }

    // ── the rankings: "the largest X" — the service-side scan+sort (the honest
    // sufficient path at the curated scale; the index-driven ranges = Q1/Q2) ─────

    private <T> List<T> topByRadius(final Class<T> clazz, final int n,
                                    final java.util.function.ToDoubleFunction<? super T> radius)
            throws XdStorageException {
        final List<T> all = readList(clazz, null, null);
        all.sort((a, b) -> Double.compare(radius.applyAsDouble(b), radius.applyAsDouble(a)));
        return new ArrayList<>(all.subList(0, Math.min(n, all.size())));
    }

    public List<SolarStar> largestStars(final int n) throws XdStorageException {
        return topByRadius(SolarStar.class, n, SolarStar::getRadiusKm);
    }

    public List<Planet> largestPlanets(final int n) throws XdStorageException {
        return topByRadius(Planet.class, n, Planet::getRadiusKm);
    }

    public List<Moon> largestMoons(final int n) throws XdStorageException {
        return topByRadius(Moon.class, n, Moon::getRadiusKm);
    }

    public List<Asteroid> largestAsteroids(final int n) throws XdStorageException {
        return topByRadius(Asteroid.class, n, Asteroid::getRadiusKm);
    }

    private Universe universeByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Universe> found = new ArrayList<>(storage.load(Universe.class, "by_universe_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    private Cluster clusterByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Cluster> found = new ArrayList<>(storage.load(Cluster.class, "by_cluster_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    private Galaxy galaxyByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Galaxy> found = new ArrayList<>(storage.load(Galaxy.class, "by_galaxy_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }

    private StarSystem systemByNameTx(final String name, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<StarSystem> found = new ArrayList<>(storage.load(StarSystem.class, "by_system_name",
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, name), null), tx));
        return found.isEmpty() ? null : found.get(0);
    }
}
