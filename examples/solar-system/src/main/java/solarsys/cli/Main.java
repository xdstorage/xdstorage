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

package solarsys.cli;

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
import solarsys.model.Moon;
import solarsys.model.Planet;
import solarsys.model.PlanetType;
import solarsys.model.SolarStar;
import solarsys.model.StarSystem;
import solarsys.model.Universe;

import java.math.BigDecimal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The lean CLI: one command per process. */
public final class Main {

    private Main() {
    }

    public static void main(final String[] args) {
        final String data = System.getenv().getOrDefault("SOLAR_DATA", "solar-storage");
        final Path folder = Path.of(data);
        if (!Files.exists(folder)) {
            // the engine creates silently; the CLI must not (a wrong CWD once cost a
            // base-path scavenger hunt — MODEL-GUIDE § 14: decide before the first write)
            System.err.println("solar-system: no storage at " + folder.toAbsolutePath()
                    + " — creating a new one");
        }
        try (final SolarSystem system = SolarSystem.open(folder)) {
            dispatch(system, args);
        } catch (final Exception e) {
            e.printStackTrace();
            System.err.println("solar-system: " + e.getMessage());
            System.exit(2);
        }
    }

    private static void dispatch(final SolarSystem system, final String[] args) throws Exception {
        if (args.length == 0) {
            usage();
            return;
        }
        switch (args[0]) {
            case "add-star" -> {
                final SolarStar star = new SolarStar(arg(args, 1), opt(args, "--spec", "G2V"),
                        Double.parseDouble(opt(args, "--mass", "1.989e30")),
                        Double.parseDouble(opt(args, "--radius", "696000")),
                        Double.parseDouble(opt(args, "--temp", "5772")));
                if (opt(args, "--lum", null) != null) {
                    star.setLuminosityLsun(Double.parseDouble(opt(args, "--lum", null)));
                }
                if (opt(args, "--age", null) != null) {
                    star.setAgeBillionYears(Double.parseDouble(opt(args, "--age", null)));
                }
                system.addStar(star);
                System.out.println("Created star " + star.getName());
            }
            case "add-planet" -> {
                final Planet planet = new Planet(arg(args, 1),
                        PlanetType.valueOf(req(opt(args, "--type", null))),
                        Double.parseDouble(opt(args, "--au", "1.0")));
                if (opt(args, "--mass", null) != null) {
                    planet.setMassKg(Double.parseDouble(opt(args, "--mass", null)));
                }
                if (opt(args, "--radius", null) != null) {
                    planet.setRadiusKm(Double.parseDouble(opt(args, "--radius", null)));
                }
                if (opt(args, "--ecc", null) != null) {
                    planet.setEccentricity(Double.parseDouble(opt(args, "--ecc", null)));
                }
                if (opt(args, "--rings", null) != null) {
                    planet.setHasRings(Boolean.valueOf(opt(args, "--rings", null)));
                }
                if (opt(args, "--period", null) != null) {
                    planet.setOrbitalPeriodDays(Double.parseDouble(opt(args, "--period", null)));
                }
                if (opt(args, "--year", null) != null) {
                    planet.setDiscoveryYear(Integer.valueOf(opt(args, "--year", null)));
                }
                system.addPlanet(planet, opt(args, "--star", "Sol"));
                System.out.println("Created planet " + planet.getName());
            }
            case "add-moon" -> {
                final Moon moon = new Moon(arg(args, 1),
                        Double.parseDouble(opt(args, "--radius", "0")),
                        opt(args, "--year", null) == null ? null : Integer.valueOf(opt(args, "--year", null)));
                if (opt(args, "--orb", null) != null) {
                    moon.setOrbitalRadiusKm(Double.parseDouble(opt(args, "--orb", null)));
                }
                if (opt(args, "--period", null) != null) {
                    moon.setOrbitalPeriodDays(Double.parseDouble(opt(args, "--period", null)));
                }
                system.addMoon(moon, req(opt(args, "--planet", null)));
                System.out.println("Created moon " + moon.getName() + " → " + moon.getPlanet().getName());
            }
            case "planets" -> {
                List<Planet> planets = system.allPlanets();
                if (args.length > 2 && args[1].equals("--type")) {
                    final PlanetType wanted = PlanetType.valueOf(args[2]);
                    planets = planets.stream().filter(p -> p.getType() == wanted).toList();
                }
                System.out.println("Planets: " + planets.size());
                for (final Planet planet : planets) {
                    System.out.printf("%-12s %-11s %8.2f AU%n",
                            planet.getName(), planet.getType(), planet.getDistanceAu());
                }
            }
            case "moons-of" -> {
                final String planetName = arg(args, 1);
                final List<Moon> moons = system.moonsOf(planetName);
                System.out.println("Moons of " + planetName + ": " + moons.size());
                for (final Moon moon : moons) {
                    System.out.printf("  %-14s r=%6.0f km  discovered %s%n", moon.getName(),
                            moon.getRadiusKm(), moon.getDiscoveredYear() == null ? "—" : moon.getDiscoveredYear());
                }
            }
            case "planet" -> {
                final Planet planet = system.planetByName(arg(args, 1));
                if (planet == null) {
                    System.out.println("not found: " + arg(args, 1));
                    System.exit(1);
                    return;
                }
                System.out.printf("%s: type=%s, au=%.2f, mass=%.3e kg, radius=%.0f km%n",
                        planet.getName(), planet.getType(), planet.getDistanceAu(),
                        planet.getMassKg(), planet.getRadiusKm());
                for (final Moon moon : system.moonsOf(planet.getName())) {
                    System.out.println("  moon: " + moon.getName());
                }
            }
            case "range" -> {
                final double from = Double.parseDouble(arg(args, 1));
                final double to = Double.parseDouble(arg(args, 2));
                List<Planet> planets = system.allPlanets().stream()
                        .filter(p -> p.getDistanceAu() >= from && p.getDistanceAu() < to).toList();
                System.out.println("Planets in " + arg(args, 1) + "–" + arg(args, 2) + " AU: " + planets.size());
                for (final Planet planet : planets) {
                    System.out.printf("  %-12s %.2f AU  %s%n", planet.getName(),
                            planet.getDistanceAu(), planet.getType());
                }
            }
            case "lazy" -> {
                final String name = arg(args, 1);
                system.lazyPlanet(name, planet -> {
                    final List<Moon> moons = planet.getMoons(); // the lazy fires here
                    System.out.println("getMoons(): " + moons.size() + " moon(s)");
                    for (final Moon moon : moons) {
                        System.out.printf("  moon: id=%s name=%s r=%s%n",
                                moon.getId(), moon.getName(), moon.getRadiusKm());
                    }
                    final SolarStar star = planet.getStar(); // the back-ref lazy
                    System.out.println("getStar(): " + (star == null ? "null" : star.getName()));
                });
            }
            case "lazy-star" -> {
                system.lazyStar(arg(args, 1), star -> {
                    final List<Planet> planets = star.getPlanets(); // the lazy fires here
                    System.out.println("getPlanets(): " + planets.size() + " planet(s)");
                    for (final Planet planet : planets) {
                        System.out.printf("  planet: id=%s name=%s type=%s%n",
                                planet.getId(), planet.getName(), planet.getType());
                    }
                });
            }
            case "add-rogue" -> {
                final Planet rogue = new Planet(arg(args, 1),
                        PlanetType.valueOf(req(opt(args, "--type", null))),
                        Double.parseDouble(opt(args, "--au", "0")));
                if (opt(args, "--mass", null) != null) {
                    rogue.setMassKg(Double.parseDouble(opt(args, "--mass", null)));
                }
                if (opt(args, "--ecc", null) != null) {
                    rogue.setEccentricity(Double.parseDouble(opt(args, "--ecc", null)));
                }
                system.addRoguePlanet(rogue);
                System.out.println("Rogue planet " + rogue.getName() + " — no star, no master");
            }
            case "add-belt" -> {
                final AsteroidBelt belt = new AsteroidBelt(arg(args, 1),
                        Double.parseDouble(req(opt(args, "--inner", null))),
                        Double.parseDouble(req(opt(args, "--outer", null))),
                        opt(args, "--count", null) == null ? null : Long.valueOf(opt(args, "--count", null)));
                system.addBelt(belt, req(opt(args, "--star", null)));
                System.out.println("Created belt " + belt.getName() + " → " + opt(args, "--star", null));
            }
            case "add-asteroid" -> {
                final Asteroid asteroid = new Asteroid(arg(args, 1),
                        Double.parseDouble(opt(args, "--radius", "0")),
                        AsteroidSpectralType.valueOf(req(opt(args, "--spectral", null))));
                if (opt(args, "--year", null) != null) {
                    asteroid.setDiscoveredYear(Integer.valueOf(opt(args, "--year", null)));
                }
                if (opt(args, "--rotation", null) != null) {
                    asteroid.setRotationHours(Double.parseDouble(opt(args, "--rotation", null)));
                }
                system.addAsteroid(asteroid, req(opt(args, "--belt", null)));
                System.out.println("Created asteroid " + asteroid.getName() + " → " + asteroid.getBelt().getName());
            }
            case "add-comet" -> {
                final Comet comet = new Comet(arg(args, 1),
                        Double.parseDouble(opt(args, "--nucleus", "0")),
                        CometClass.valueOf(req(opt(args, "--class", null))));
                if (opt(args, "--peri", null) != null) {
                    comet.setPerihelionAu(Double.parseDouble(opt(args, "--peri", null)));
                }
                if (opt(args, "--aph", null) != null) {
                    comet.setAphelionAu(Double.parseDouble(opt(args, "--aph", null)));
                }
                if (opt(args, "--period", null) != null) {
                    comet.setOrbitalPeriodYears(Double.parseDouble(opt(args, "--period", null)));
                }
                if (opt(args, "--year", null) != null) {
                    comet.setDiscoveredYear(Integer.valueOf(opt(args, "--year", null)));
                }
                final String starName = opt(args, "--star", null);
                system.addComet(comet, starName);
                System.out.println("Created comet " + comet.getName()
                        + (starName == null ? " (interstellar)" : " → " + starName));
            }
            case "belts" -> {
                final List<AsteroidBelt> belts = system.allBelts();
                System.out.println("Belts: " + belts.size());
                for (final AsteroidBelt belt : belts) {
                    System.out.printf("  %-14s %.2f–%.2f AU  ~%s objects%n", belt.getName(),
                            belt.getInnerAu(), belt.getOuterAu(),
                            belt.getEstimatedObjectCount() == null ? "?" : belt.getEstimatedObjectCount());
                }
            }
            case "asteroids-of" -> {
                final List<Asteroid> asteroids = system.asteroidsOf(arg(args, 1));
                System.out.println("Asteroids of " + arg(args, 1) + ": " + asteroids.size());
                for (final Asteroid asteroid : asteroids) {
                    System.out.printf("  %-12s r=%5.0f km  %s  %s%n", asteroid.getName(),
                            asteroid.getRadiusKm(), asteroid.getSpectralType(),
                            asteroid.getDiscoveredYear() == null ? "—" : asteroid.getDiscoveredYear());
                }
            }
            case "comets" -> {
                final List<Comet> comets = system.allComets();
                System.out.println("Comets: " + comets.size());
                for (final Comet comet : comets) {
                    System.out.printf("  %-16s %-12s peri %.2f AU  %s%n", comet.getName(),
                            comet.getCometClass(), comet.getPerihelionAu(),
                            comet.getStar() == null ? "unbound" : "bound");
                }
            }
            case "rogues" -> {
                final List<Planet> rogues = system.roguePlanets();
                System.out.println("Rogue planets: " + rogues.size());
                for (final Planet rogue : rogues) {
                    System.out.printf("  %-12s %-11s %8.2f AU%n", rogue.getName(),
                            rogue.getType(), rogue.getDistanceAu());
                }
            }
            case "add-universe" -> {
                final Universe universe = new Universe();
                universe.setName(arg(args, 1));
                if (opt(args, "--age", null) != null) {
                    universe.setAgeBillionYears(Double.parseDouble(opt(args, "--age", null)));
                }
                system.addUniverse(universe);
                System.out.println("Created universe " + universe.getName());
            }
            case "add-cluster" -> {
                final Cluster cluster = new Cluster();
                cluster.setName(arg(args, 1));
                if (opt(args, "--dist", null) != null) {
                    cluster.setDistanceMly(Double.parseDouble(opt(args, "--dist", null)));
                }
                system.addCluster(cluster, req(opt(args, "--universe", null)));
                System.out.println("Created cluster " + cluster.getName());
            }
            case "add-galaxy" -> {
                final Galaxy galaxy = new Galaxy();
                galaxy.setName(arg(args, 1));
                if (opt(args, "--type", null) != null) {
                    galaxy.setType(GalaxyType.valueOf(opt(args, "--type", null)));
                }
                if (opt(args, "--stars", null) != null) {
                    galaxy.setStarCountEstimate(Long.valueOf(opt(args, "--stars", null)));
                }
                if (opt(args, "--diam", null) != null) {
                    galaxy.setDiameterKly(Double.parseDouble(opt(args, "--diam", null)));
                }
                system.addGalaxy(galaxy, req(opt(args, "--cluster", null)));
                System.out.println("Created galaxy " + galaxy.getName());
            }
            case "add-blackhole" -> {
                final BlackHole blackHole = new BlackHole();
                blackHole.setName(arg(args, 1));
                if (opt(args, "--id", null) != null) {
                    blackHole.setId(opt(args, "--id", null));
                }
                if (opt(args, "--mass", null) != null) {
                    blackHole.setMassSolarMasses(new BigDecimal(opt(args, "--mass", null)));
                }
                system.addBlackHole(blackHole, req(opt(args, "--galaxy", null)));
                System.out.println("Created black hole " + blackHole.getName());
            }
            case "add-system" -> {
                final StarSystem starSystem = new StarSystem();
                starSystem.setName(arg(args, 1));
                system.addStarSystem(starSystem, req(opt(args, "--galaxy", null)));
                System.out.println("Created star system " + starSystem.getName());
            }
            case "add-star-to-system" ->
                    System.out.println("Star " + arg(args, 1) + " → system "
                            + system.addStarToSystem(arg(args, 1), req(opt(args, "--system", null))).getName());
            case "universe" -> system.lazyUniverse(arg(args, 1), Main::printUniverseTree);
            case "largest-stars" -> {
                for (final SolarStar s : system.largestStars(Integer.parseInt(arg(args, 1)))) {
                    System.out.printf("  %-22s %-11s r=%11.0f km  %s L☉%n", s.getName(), s.getSpectralClass(),
                            s.getRadiusKm(), s.getLuminosityLsun() == null ? "?" : s.getLuminosityLsun());
                }
            }
            case "largest-planets" -> {
                for (final Planet p : system.largestPlanets(Integer.parseInt(arg(args, 1)))) {
                    System.out.printf("  %-20s %-11s r=%9.0f km  %.2f AU%n", p.getName(),
                            p.getType(), p.getRadiusKm(), p.getDistanceAu());
                }
            }
            case "largest-moons" -> {
                for (final Moon m : system.largestMoons(Integer.parseInt(arg(args, 1)))) {
                    System.out.printf("  %-12s r=%6.0f km  orbits at %s km%n", m.getName(),
                            m.getRadiusKm(), m.getOrbitalRadiusKm() == null ? "?" : m.getOrbitalRadiusKm());
                }
            }
            case "largest-asteroids" -> {
                for (final Asteroid a : system.largestAsteroids(Integer.parseInt(arg(args, 1)))) {
                    System.out.printf("  %-10s %-2s r=%5.0f km%n", a.getName(),
                            a.getSpectralType(), a.getRadiusKm());
                }
            }
            case "batch" -> {
                // the catalog mode: ONE process for the whole file — a |-delimited table,
                // one section letter per row (see milkyway-catalog.txt)
                final List<String> lines = java.nio.file.Files.readAllLines(Path.of(arg(args, 1)));
                int applied = 0;
                for (final String line : lines) {
                    if (line.isBlank() || line.startsWith("#")) {
                        continue;
                    }
                    applyCatalogLine(system, line);
                    applied++;
                }
                System.out.println("Applied " + applied + " catalog rows");
            }
            case "count" -> System.out.println("planets: " + system.allPlanets().size()
                    + ", moons: " + system.allMoons().size()
                    + ", asteroids: " + system.allAsteroids().size()
                    + ", comets: " + system.allComets().size());
            default -> usage();
        }
    }

    /** One |-delimited catalog row: U/C/G/H = the hierarchy, S = the star (+ its system),
     * P/M/B/A/K = the planet/moon/belt/asteroid/comet. "-" = the unknown value. */
    private static void applyCatalogLine(final SolarSystem system, final String line) throws Exception {
        final String[] c = line.split("\\|", -1);
        switch (c[0]) {
            case "U" -> {
                final Universe u = new Universe();
                u.setName(c[1]);
                u.setAgeBillionYears(dbl(c[2]));
                system.addUniverse(u);
            }
            case "C" -> {
                final Cluster cl = new Cluster();
                cl.setName(c[1]);
                cl.setDistanceMly(dbl(c[2]));
                system.addCluster(cl, c[3]);
            }
            case "G" -> {
                final Galaxy g = new Galaxy();
                g.setName(c[1]);
                g.setType(c[3].isBlank() ? null : GalaxyType.valueOf(c[3]));
                g.setStarCountEstimate(c[4].isBlank() ? null : Long.valueOf(c[4]));
                g.setDiameterKly(dbl(c[5]));
                system.addGalaxy(g, c[2]);
            }
            case "H" -> {
                final BlackHole bh = new BlackHole();
                bh.setName(c[1]);
                bh.setId(c[3].isBlank() ? null : c[3]);
                bh.setMassSolarMasses(c[4].isBlank() ? null : new BigDecimal(c[4]));
                system.addBlackHole(bh, c[2]);
            }
            case "S" -> {
                final SolarStar s = new SolarStar(c[1], c[2], Double.parseDouble(c[3]),
                        Double.parseDouble(c[4]), Double.parseDouble(c[5]));
                s.setLuminosityLsun(dbl(c[6]));
                s.setAgeBillionYears(dbl(c[7]));
                s.setGalacticXKly(col(c, 9));
                s.setGalacticYKly(col(c, 10));
                s.setGalacticZKly(col(c, 11));
                system.addStar(s);
                system.addStarToSystem(c[1], ensureSystem(system, c[8]));
            }
            case "P" -> {
                final Planet p = new Planet(c[1], PlanetType.valueOf(c[3]), dbl(c[4]) == null ? 0 : dbl(c[4]));
                p.setMassKg(dbl(c[5]) == null ? 0 : dbl(c[5]));
                p.setRadiusKm(dbl(c[6]) == null ? 0 : dbl(c[6]));
                p.setEccentricity(dbl(c[7]));
                p.setHasRings(c[8].isBlank() ? null : Boolean.valueOf(c[8]));
                p.setOrbitalPeriodDays(dbl(c[9]));
                p.setDiscoveryYear(intVal(c[10]));
                p.setMeanLongitudeDeg(col(c, 11));
                p.setInclinationDeg(col(c, 12));
                system.addPlanet(p, c[2]);
            }
            case "M" -> {
                final Moon m = new Moon(c[1], dbl(c[2]) == null ? 0 : dbl(c[2]), intVal(c[5]));
                m.setOrbitalRadiusKm(dbl(c[3]));
                m.setOrbitalPeriodDays(dbl(c[4]));
                m.setMeanLongitudeDeg(col(c, 7));
                m.setInclinationDeg(col(c, 8));
                system.addMoon(m, c[6]);
            }
            case "B" -> {
                final AsteroidBelt b = new AsteroidBelt(c[1], dbl(c[3]), dbl(c[4]),
                        c[5].isBlank() ? null : Long.valueOf(c[5]));
                b.setInclinationDeg(col(c, 6));
                system.addBelt(b, c[2]);
            }
            case "A" -> {
                final Asteroid a = new Asteroid(c[1], dbl(c[4]) == null ? 0 : dbl(c[4]),
                        AsteroidSpectralType.valueOf(c[3]));
                a.setDiscoveredYear(intVal(c[5]));
                a.setRotationHours(dbl(c[6]));
                a.setOrbitRadiusAu(col(c, 7));
                a.setMeanLongitudeDeg(col(c, 8));
                a.setInclinationDeg(col(c, 9));
                system.addAsteroid(a, c[2]);
            }
            case "K" -> {
                final Comet k = new Comet(c[1], dbl(c[4]) == null ? 0 : dbl(c[4]),
                        CometClass.valueOf(c[2]));
                k.setPerihelionAu(dbl(c[5]));
                k.setAphelionAu(dbl(c[6]));
                k.setOrbitalPeriodYears(dbl(c[7]));
                k.setDiscoveredYear(intVal(c[8]));
                k.setMeanLongitudeDeg(col(c, 9));
                k.setInclinationDeg(col(c, 10));
                system.addComet(k, name(c[3]));
            }
            default -> throw new IllegalArgumentException("unknown catalog section: " + c[0]);
        }
    }

    /** The systems are created on the first mention and reused after — one run, one map. */
    private static String ensureSystem(final SolarSystem system, final String name) throws Exception {
        if (BATCH_SYSTEMS.add(name)) {
            final StarSystem s = new StarSystem();
            s.setName(name);
            system.addStarSystem(s, "Milky Way");
        }
        return name;
    }

    private static final java.util.Set<String> BATCH_SYSTEMS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static String name(final String v) {
        return v == null || v.isBlank() || v.equals("-") ? null : v;
    }

    /** the optional trailing column: null when the row is shorter than the index (the old-format rows stay readable) */
    private static Double col(final String[] c, final int i) {
        return c.length > i ? dbl(c[i]) : null;
    }

    private static Double dbl(final String v) {
        return v == null || v.isBlank() || v.equals("-") ? null : Double.parseDouble(v);
    }

    private static Integer intVal(final String v) {
        return v == null || v.isBlank() || v.equals("-") ? null : Integer.valueOf(v);
    }

    /** The hierarchy walk: the lazy getters fire one level at a time inside the caller's transaction. */
    private static void printUniverseTree(final Universe universe) {
        System.out.println(universe.getName() + " (age "
                + (universe.getAgeBillionYears() == null ? "?" : universe.getAgeBillionYears()) + " byr)");
        for (final Cluster cluster : universe.getClusters()) {
            System.out.println("  └─ " + cluster.getName()
                    + (cluster.getDistanceMly() == null ? "" : " (" + cluster.getDistanceMly() + " Mly)"));
            for (final Galaxy galaxy : cluster.getGalaxies()) {
                System.out.println("      └─ " + galaxy.getName()
                        + (galaxy.getType() == null ? "" : " [" + galaxy.getType() + "]")
                        + (galaxy.getStarCountEstimate() == null ? "" : " ~" + galaxy.getStarCountEstimate() + " stars"));
                for (final BlackHole blackHole : galaxy.getBlackHoles()) {
                    System.out.println("          ├─ ⬤ " + blackHole.getName()
                            + (blackHole.getMassSolarMasses() == null ? "" : " (" + blackHole.getMassSolarMasses() + " M☉)"));
                }
                for (final StarSystem starSystem : galaxy.getStarSystems()) {
                    System.out.println("          └─ " + starSystem.getName());
                    for (final SolarStar star : starSystem.getStars()) {
                        System.out.println("              ├─ ✦ " + star.getName()
                                + (star.getSpectralClass() == null ? "" : " [" + star.getSpectralClass() + "]"));
                        for (final Planet planet : star.getPlanets()) {
                            System.out.println("              │    └─ " + planet.getName()
                                    + (planet.getRadiusKm() <= 0 ? "" : " r=" + (long) planet.getRadiusKm() + " km"));
                        }
                    }
                }
            }
        }
    }

    private static String arg(final String[] args, final int index) {
        if (index >= args.length) {
            throw new IllegalArgumentException("missing required argument #" + index);
        }
        return args[index];
    }

    private static String req(final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("a required value is missing");
        }
        return value;
    }

    private static String opt(final String[] args, final String name, final String def) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(name)) {
                return args[i + 1];
            }
        }
        return def;
    }

    private static void usage() {
        System.out.println("""
                solar-system — the universe, one record at a time

                add-star NAME [--spec G2V] [--mass KG] [--radius KM] [--temp K] [--lum LSUN] [--age BYR]
                add-planet NAME --type TERRESTRIAL|GAS_GIANT|ICE_GIANT|DWARF [--star Sol] [--au AU] [--mass KG]
                            [--radius KM] [--ecc X] [--rings true|false] [--period DAYS] [--year YYYY]
                add-moon NAME --planet PLANET [--radius KM] [--orb KM] [--period DAYS] [--year YYYY]
                add-rogue NAME --type TYPE [--au AU] [--mass KG] [--ecc X]     — the planet with no star
                add-belt NAME --star STAR --inner AU --outer AU [--count N]
                add-asteroid NAME --belt BELT --spectral C|S|M|X|E|B|D|P|K|T|Q|G [--radius KM] [--year YYYY] [--rotation H]
                add-comet NAME --nucleus KM --class PERIODIC|LONG_PERIOD|INTERSTELLAR [--star STAR]
                             [--peri AU] [--aph AU] [--period Y] [--year YYYY]
                add-universe NAME [--age BYR]
                add-cluster NAME --universe UNIVERSE [--dist MLY]
                add-galaxy NAME --cluster CLUSTER [--type SPIRAL|BARRED_SPIRAL|ELLIPTICAL|LENTICULAR|IRREGULAR]
                                [--stars N] [--diam KLY]
                add-blackhole NAME --galaxy GALAXY [--id ID] [--mass MSUN]
                add-system NAME --galaxy GALAXY
                add-star-to-system STAR --system NAME
                universe NAME            — the hierarchy tree
                planets [--type TYPE]
                planet NAME
                moons-of PLANET
                belts
                asteroids-of BELT
                comets
                rogues
                largest-stars N | largest-planets N | largest-moons N | largest-asteroids N
                range FROM TO
                count""");
    }
}
