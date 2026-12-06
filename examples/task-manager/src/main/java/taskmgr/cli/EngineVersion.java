package taskmgr.cli;

import io.github.xdstorage.utils.XdStorageVersion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * The engine the application runs on: what its classes say, and where they were loaded from. The
 * application jar is self-contained — the engine is shaded into it — so {@code version} is where
 * a stale shade shows: an engine jar rebuilt under the same version number, and an application
 * jar that still carries the previous build. Both say {@code 2.2.0}; only the class files tell.
 * <p>
 * When the engine classes come from a jar of the application's own, they are compared with the
 * engine artifact of that version in the local Maven repository — by the engine's class entries
 * alone (name, size, CRC), read from the jars' directories without unpacking them. The wrappers
 * the application's build generates into the engine's package are not the engine's classes.
 * Nothing to compare against is said too.
 */
final class EngineVersion {

    private EngineVersion() {
    }

    /**
     * The engine as it runs.
     *
     * @param version      what the engine's classes say
     * @param from         where the classes were loaded from
     * @param comparedWith the engine artifact of that version in the local repository, or
     *                     {@code null} when none is there
     * @param sameAsBuild  whether {@code from} holds the same engine classes; {@code null} when
     *                     not compared
     */
    record Engine(String version, String from, String comparedWith, Boolean sameAsBuild) {

        /** The engine's own artifact — the name it has wherever a build of it is installed. */
        private String ownArtifact() {
            return "xdstorage-" + version + ".jar";
        }

        /**
         * The classes are in a jar of the application's, not the engine's own artifact: the shade.
         * Told by the name of the file alone, so it holds before anything was compared.
         */
        boolean shaded() {
            if (!from.endsWith(".jar")) {
                return false;
            }
            // the file's name, whichever way the folders before it are spelled
            final int cut = Math.max(from.lastIndexOf('/'), from.lastIndexOf('\\'));
            return !from.substring(cut + 1).equals(ownArtifact());
        }

        Map<String, Object> json() {
            final Map<String, Object> json = new LinkedHashMap<>();
            json.put("version", version);
            json.put("from", from);
            json.put("shaded", shaded());
            json.put("comparedWith", comparedWith);
            json.put("sameAsBuild", sameAsBuild);
            return json;
        }
    }

    /** The engine as it runs in this process. */
    static Engine current() {
        final String version = XdStorageVersion.getVersion();
        final Path from = location();
        if (from == null) {
            return new Engine(version, "unknown", null, null);
        }
        final String local = System.getProperty("maven.repo.local");
        final Path repository = local == null || local.isBlank()
                ? Path.of(System.getProperty("user.home"), ".m2", "repository")
                : Path.of(local);
        final Path built = repository.resolve("io/github/xdstorage/xdstorage/" + version + "/xdstorage-" + version
                + ".jar");
        if (!Files.isRegularFile(built)) {
            return new Engine(version, from.toString(), null, null);
        }
        if (from.normalize().equals(built.normalize())) {
            return new Engine(version, from.toString(), built.toString(), Boolean.TRUE);
        }
        return new Engine(version, from.toString(), built.toString(),
                from.toString().endsWith(".jar") ? sameEngine(from, built) : null);
    }

    /** Where the engine's classes were loaded from; {@code null} when it cannot be told. */
    private static Path location() {
        final CodeSource source = XdStorageVersion.class.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return null;
        }
        try {
            return Path.of(source.getLocation().toURI());
        } catch (final RuntimeException | java.net.URISyntaxException e) {
            return null;
        }
    }

    /**
     * Whether a jar holds an engine the way a build of it holds it: every class of the build is
     * there, with the same bytes. What else the jar carries does not count — the application's
     * own classes, and the wrappers its build generates into the engine's package too. Read from
     * the jars' directories (name, size, CRC), without unpacking them.
     *
     * @param shaded the jar the engine's classes were loaded from
     * @param build  the engine's own artifact
     * @return whether the engine in them is the same build; {@code false} when one cannot be read
     */
    static boolean sameEngine(final Path shaded, final Path build) {
        try (JarFile one = new JarFile(shaded.toFile()); JarFile other = new JarFile(build.toFile())) {
            final Map<String, String> held = engineClasses(one);
            for (final Map.Entry<String, String> entry : engineClasses(other).entrySet()) {
                if (!entry.getValue().equals(held.get(entry.getKey()))) {
                    return false;
                }
            }
            return true;
        } catch (final java.io.IOException e) {
            return false;
        }
    }

    private static Map<String, String> engineClasses(final JarFile jar) {
        final Map<String, String> classes = new HashMap<>();
        final Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            final JarEntry entry = entries.nextElement();
            final String name = entry.getName();
            if (!entry.isDirectory() && name.startsWith("io/github/xdstorage/") && name.endsWith(".class")) {
                classes.put(name, entry.getCrc() + "/" + entry.getSize());
            }
        }
        return classes;
    }

    /** The lines {@code version} prints under its own: the engine, and what became of the shade. */
    static List<String> lines(final Engine engine) {
        final List<String> lines = new ArrayList<>();
        if (!engine.shaded()) {
            lines.add("engine:      xdstorage " + engine.version() + " from the class path (" + engine.from() + ")");
            return lines;
        }
        lines.add("engine:      xdstorage " + engine.version() + ", shaded into " + engine.from());
        if (engine.sameAsBuild() == null) {
            lines.add("             not compared with a build of the engine" + (engine.comparedWith() == null ? ""
                    : " (" + engine.comparedWith() + ")"));
        } else if (engine.sameAsBuild()) {
            lines.add("             the same build as " + engine.comparedWith());
        } else {
            lines.add("             STALE SHADE: not the build in " + engine.comparedWith() + " — an engine of the"
                    + " same version, built at another time. Rebuild: mvn -f examples/task-manager/pom.xml"
                    + " clean package");
        }
        return lines;
    }
}
