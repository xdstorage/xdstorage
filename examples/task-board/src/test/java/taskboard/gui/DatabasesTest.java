package taskboard.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The recents of the picker: remembered to the top, deduplicated, capped, tolerant of junk. */
class DatabasesTest {

    @Test
    void remembersToTopDeduplicatesAndCaps(@TempDir final Path home) {
        final Path a = Path.of("/data/a");
        final Path b = Path.of("/data/b");
        final Path c = Path.of("/data/c");

        Databases.remember(home, a);
        Databases.remember(home, b);
        Databases.remember(home, a); // the re-open moves to the top, no duplicate

        assertEquals(List.of(a, b), Databases.load(home));

        for (int i = 0; i < 15; i++) {
            Databases.remember(home, Path.of("/data/x" + i));
        }
        final List<Path> capped = Databases.load(home);
        assertTrue(capped.size() <= 12, "the list is capped");
        assertEquals(Path.of("/data/x14"), capped.get(0), "the most recent leads");
    }

    @Test
    void missingRecentsFileIsEmptyAndNeverThrown(@TempDir final Path home) {
        assertEquals(List.of(), Databases.load(home));
    }

    @Test
    void junkLineIsSkippedNotFatal(@TempDir final Path home) throws Exception {
        java.nio.file.Files.createDirectories(home);
        java.nio.file.Files.writeString(home.resolve("databases.list"), "/data/ok\n\u0000 junk \n");
        final List<Path> loaded = Databases.load(home);
        assertEquals(Path.of("/data/ok"), loaded.get(0), "the good line serves even next to junk");
        assertTrue(loaded.size() <= 2, "the junk never fatal");
    }
}
