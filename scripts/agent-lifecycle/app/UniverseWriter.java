import entities.XdGalaxy;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** AGELIFE (docs/tasks/2.2.0/57) — the agent's tiny universe app.
 *
 * Modes:
 *   write                <folder> <g> <p> <m> — fill and close
 *   read                 <folder> [g] [p] [m] — load-all-compare (the agent-owned folder: foreign allowed)
 *   read-strict          <folder> [g] [p] [m] — the DEFAULT posture, no declaration: shows the
 *                                              nested-entity over-refusal (the current contract)
 *   read-strict-declared <folder> [g] [p] [m] — the strict posture + the app DECLARES its own
 *                                              classes first (the designed strict flow)
 */
public final class UniverseWriter {

    public static void main(final String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: UniverseWriter write|read|read-strict|read-strict-declared"
                    + " <folder> [N_g] [N_p] [N_m]");
            System.exit(2);
        }
        final String mode = args[0];
        final String folder = args[1];
        final int nG = args.length > 2 ? Integer.parseInt(args[2]) : 3;
        final int nP = args.length > 3 ? Integer.parseInt(args[3]) : 40;
        final int nM = args.length > 4 ? Integer.parseInt(args[4]) : 12;

        if ("write".equals(mode)) {
            write(folder, nG, nP, nM);
        } else if ("read".equals(mode)) {
            read(folder, nG, nP, nM, true, false);
        } else if ("read-strict".equals(mode)) {
            read(folder, nG, nP, nM, false, false);
        } else if ("read-strict-declared".equals(mode)) {
            read(folder, nG, nP, nM, false, true);
        } else {
            System.err.println("unknown mode " + mode);
            System.exit(2);
        }
    }

    private static void write(final String folder, final int nG, final int nP, final int nM)
            throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "agent-universe", Paths.get(folder).toAbsolutePath().toString(), 128,
                FilesFormat.YAML, XdStorageConfig.builder().allowForeignClasses(true).build());
        IXdStorageTransaction tx = s.beginTransaction(120_000L);
        try {
            for (int g = 0; g < nG; g++) {
                final XdGalaxy galaxy = new entities.XdGalaxy();
                galaxy.setId("g-" + g);
                galaxy.setName("galaxy-" + g);
                galaxy.setAgeMillis(1_000_000L * g);
                for (int p = 0; p < nP; p++) {
                    final entities.XdPlanet planet = new entities.XdPlanet();
                    planet.setId("g" + g + "-p-" + p);
                    planet.setName("planet-" + g + "-" + p);
                    planet.setMass(1.0 + p * 0.1);
                    planet.setRadiusKm(6000 + p);
                    planet.setDiscoveryDate("2100-01-" + String.format("%02d", 1 + p % 28));
                    for (int m = 0; m < nM; m++) {
                        final entities.XdMoon moon = new entities.XdMoon();
                        moon.setId("g" + g + "-p" + p + "-m-" + m);
                        moon.setName("moon-" + g + "-" + p + "-" + m);
                        moon.setRadiusKm(1000 + m);
                        moon.setComposition("silicate " + m + " / the long composition string that"
                                + " exercises the line-safe scalar form — the value wraps to the"
                                + " double-quoted form when it carries a \\n or is long enough to"
                                + " test the task-40 line-safe encoding thoroughly");
                        planet.addMoon(moon);
                    }
                    galaxy.addPlanet(planet);
                }
                s.save(galaxy, tx);
                if ((g + 1) % 10 == 0) {
                    s.commitTransaction(tx);
                    tx = s.beginTransaction(120_000L);
                }
            }
            s.commitTransaction(tx);
            System.out.println("[UW] wrote " + nG + " galaxies (" + nG * nP * nM + " moons, "
                    + nG * nP + " planets)");
        } catch (final Exception failure) {
            try { s.rollbackTransaction(tx); } catch (final Exception ignored) { }
            throw failure;
        } finally {
            s.shutdown();
        }
    }

    private static void read(final String folder, final int nG, final int nP, final int nM,
            final boolean foreignAllowed, final boolean declareOwnClasses) throws Exception {
        final XdStorageConfig config = foreignAllowed
                ? XdStorageConfig.builder().allowForeignClasses(true).build()
                : XdStorageConfig.builder().build();
        if (declareOwnClasses) {
            // the designed strict flow: the app DECLARES the classes it owns (the exact
            // spellings its records carry) — the folder's own nested entities then serve
            io.github.xdstorage.utils.XdStorageClassMetadataRegistry.addTrustedClasses(
                    new java.util.HashSet<>(java.util.Arrays.asList(
                            "entities.XdGalaxy", "entities.XdPlanet", "entities.XdMoon")));
        }
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "agent-read-" + System.nanoTime(), Paths.get(folder).toAbsolutePath().toString(), 128,
                FilesFormat.YAML, config);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(120_000L);
            int galaxies = 0;
            int planets = 0;
            int moons = 0;
            for (int g = 0; g < nG; g++) {
                final XdGalaxy galaxy;
                try {
                    galaxy = (XdGalaxy) s.load(XdGalaxy.class, "g-" + g, tx);
                } catch (final Exception refusal) {
                    // the base-unreadable wrapper buries the real reason as its CAUSE —
                    // walk the chain so the refusal names what actually fired
                    final StringBuilder chain = new StringBuilder();
                    for (Throwable c = refusal; c != null; c = c.getCause()) {
                        if (chain.length() > 0) {
                            chain.append(" <- ");
                        }
                        chain.append(c.getMessage());
                    }
                    System.out.println("[UW] REFUSED: " + chain);
                    System.exit(3);
                    return;
                }
                if (galaxy == null) {
                    System.out.println("[UW] MISSING galaxy g-" + g);
                    System.exit(1);
                }
                galaxies++;
                for (final entities.XdPlanet planet : galaxy.getPlanets()) {
                    planets++;
                    moons += planet.getMoons().size();
                }
            }
            s.commitTransaction(tx);
            System.out.println("[UW] read-back: galaxies=" + galaxies + " planets=" + planets
                    + " moons=" + moons);
            final int expectedP = nG * nP;
            final int expectedM = nG * nP * nM;
            if (planets != expectedP || moons != expectedM) {
                System.out.println("[UW] COUNT MISMATCH: expected " + expectedP + "P/" + expectedM
                        + "M, got " + planets + "P/" + moons + "M");
                System.exit(1);
            }
            System.out.println("[UW] all counts match");
        } finally {
            s.shutdown();
        }
    }
}
