package taskmgr.gui;

import taskmgr.core.TaskManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The databases the application has opened, remembered in the application's home
 * ({@code databases.list}: one path per line, the most recent first). The GUI picker reads the
 * list to offer the known folders; every successful open moves its folder to the top.
 */
public final class Databases {

    /** The recents file, under the application's home. */
    private static final String FILE = "databases.list";
    /** The list never grows past this — the old entries fall off the bottom. */
    private static final int CAP = 12;

    private Databases() {
    }

    /** The application's home: {@code TASK_MANAGER_HOME}, else {@code ~/.task-manager}. */
    public static Path home() {
        final String home = System.getenv(TaskManager.HOME_ENV);
        return (home == null || home.isBlank())
                ? Path.of(System.getProperty("user.home"), ".task-manager")
                : Path.of(home.trim());
    }

    /** The known folders, the most recent first; an empty list when nothing is remembered yet. */
    public static List<Path> load(final Path home) {
        final Path file = home.resolve(FILE);
        if (!Files.exists(file)) {
            return List.of();
        }
        final List<Path> out = new ArrayList<>();
        try {
            for (final String line : Files.readAllLines(file)) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    out.add(Path.of(line.trim()));
                } catch (final java.nio.file.InvalidPathException e) {
                    // a line that is not a path on this machine — skipped, the rest still serve
                }
            }
        } catch (final IOException e) {
            // unreadable recents = no recents; the picker still offers the default
        }
        return out;
    }

    /** Remembers the folder: to the top of the list, deduplicated, capped. */
    public static void remember(final Path home, final Path folder) {
        final List<Path> known = new ArrayList<>(load(home));
        known.removeIf(known_ -> known_.equals(folder));
        known.add(0, folder.toAbsolutePath().normalize());
        while (known.size() > CAP) {
            known.remove(known.size() - 1);
        }
        try {
            Files.createDirectories(home);
            final List<String> lines = known.stream().map(Path::toString).toList();
            Files.write(home.resolve(FILE), lines);
        } catch (final IOException e) {
            // the recents are a convenience — a failed remember never blocks the open
        }
    }
}
