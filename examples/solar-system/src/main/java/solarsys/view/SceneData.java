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

package solarsys.view;

import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import solarsys.core.SolarSystem;
import solarsys.model.Asteroid;
import solarsys.model.AsteroidBelt;
import solarsys.model.Comet;
import solarsys.model.Planet;
import solarsys.model.SolarStar;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The immutable snapshot of what the renderer draws, loaded from the base in ONE
 * transaction walk per system — the {@code @XdStorageLoadByGetMethod} lazy getters fire
 * on the loader thread's bound transaction, and the FX thread receives only plain data
 * (the transaction's objects never cross the thread boundary).
 */
public final class SceneData {

    public record StarSnap(String name, String spec, double massKg, double radiusKm,
                           double[] galactic) {}

    public record PlanetSnap(String name, String type, double au, double periodDays,
                             double phaseDeg, double incDeg, double radiusKm) {}

    public record MoonSnap(String name, double radiusKm, double orbKm, double periodDays,
                           String planetName) {}

    public record BeltSnap(String name, double innerAu, double outerAu, double incDeg,
                           List<AsteroidSnap> asteroids) {}

    public record AsteroidSnap(String name, double orbitAu, double incDeg) {}

    public record CometSnap(String name, double periAu, double aphAu, double periodYears,
                            double incDeg, boolean bound) {}

    public record SystemSnap(String name, StarSnap star, List<PlanetSnap> planets,
                             List<MoonSnap> moons, List<BeltSnap> belts, List<CometSnap> comets) {}

    private final List<SystemSnap> systems;
    private final List<StarSnap> galaxyStars;

    private SceneData(final List<SystemSnap> systems, final List<StarSnap> galaxyStars) {
        this.systems = systems;
        this.galaxyStars = galaxyStars;
    }

    public List<SystemSnap> systems() {
        return systems;
    }

    public List<StarSnap> galaxyStars() {
        return galaxyStars;
    }

    /** Loads every system of the galaxy plus the star positions for the galaxy view. */
    public static SceneData load(final Path folder) throws Exception {
        try (final SolarSystem system = SolarSystem.open(folder)) {
            final List<SystemSnap> systems = new ArrayList<>();
            final List<StarSnap> galaxy = new ArrayList<>();
            final IXdStorageTransaction tx = system.tx();
            try {
                final Collection<SolarStar> stars = system.allStarsTx(tx);
                for (final SolarStar star : stars) {
                    galaxy.add(snap(star));
                    systems.add(loadSystem(system, star.getName()));
                }
            } finally {
                tx.rollback();
            }
            return new SceneData(systems, galaxy);
        }
    }

    private static StarSnap snap(final SolarStar star) {
        final double[] xyz = star.getGalacticXKly() == null ? null : new double[]{
                star.getGalacticXKly(), star.getGalacticYKly(), star.getGalacticZKly()};
        return new StarSnap(star.getName(), star.getSpectralClass(), star.getMassKg(),
                star.getRadiusKm(), xyz);
    }

    /** One transaction: the star's lazy planets, the planets' lazy moons, belts, comets. */
    private static SystemSnap loadSystem(final SolarSystem system, final String starName)
            throws Exception {
        final SystemSnap[] out = new SystemSnap[1];
        system.lazyStar(starName, star -> {
            final List<PlanetSnap> planets = new ArrayList<>();
            final List<MoonSnap> moons = new ArrayList<>();
            for (final Planet p : star.getPlanets()) { // the lazy fires here
                planets.add(new PlanetSnap(p.getName(), String.valueOf(p.getType()),
                        p.getDistanceAu(), p.getOrbitalPeriodDays(),
                        orSeed(p.getMeanLongitudeDeg()), orZero(p.getInclinationDeg()),
                        p.getRadiusKm()));
                for (final solarsys.model.Moon m : p.getMoons()) { // the lazy fires here
                    moons.add(new MoonSnap(m.getName(), m.getRadiusKm(),
                            m.getOrbitalRadiusKm() == null ? 0 : m.getOrbitalRadiusKm(),
                            m.getOrbitalPeriodDays() == null ? 27 : m.getOrbitalPeriodDays(),
                            p.getName()));
                }
            }
            final List<BeltSnap> belts = new ArrayList<>();
            for (final AsteroidBelt b : star.getBelts()) { // the lazy fires here
                final List<AsteroidSnap> asteroids = new ArrayList<>();
                for (final Asteroid a : b.getAsteroids()) { // the lazy fires here
                    asteroids.add(new AsteroidSnap(a.getName(),
                            a.getOrbitRadiusAu() == null ? 0 : a.getOrbitRadiusAu(),
                            a.getInclinationDeg() == null ? 0 : a.getInclinationDeg()));
                }
                belts.add(new BeltSnap(b.getName(), b.getInnerAu(), b.getOuterAu(),
                        b.getInclinationDeg() == null ? 0 : b.getInclinationDeg(), asteroids));
            }
            final List<CometSnap> comets = new ArrayList<>();
            for (final Comet k : star.getComets()) { // the lazy fires here
                comets.add(new CometSnap(k.getName(), k.getPerihelionAu() == null ? 1 : k.getPerihelionAu(),
                        k.getAphelionAu() == null ? 2 : k.getAphelionAu(),
                        k.getOrbitalPeriodYears() == null ? -1 : k.getOrbitalPeriodYears(),
                        k.getInclinationDeg() == null ? 0 : k.getInclinationDeg(),
                        k.getStar() != null));
            }
            out[0] = new SystemSnap(starName, snap(star), planets, moons, belts, comets);
        });
        return out[0];
    }

    /** null = unknown (the exoplanets) — the renderer seeds deterministically from the name. */
    static double orSeed(final Double v) {
        return v == null ? -1 : v;
    }

    static double orZero(final Double v) {
        return v == null ? 0 : v;
    }
}
