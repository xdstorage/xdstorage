package taskboard.gui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The application's settings file: a round trip through the home folder, the defaults when
 * nothing is remembered yet, and the rule that a broken or unwritable file never blocks the
 * application — the settings are a convenience.
 */
class SettingsTest {

    @TempDir
    Path home;

    @Test
    @DisplayName("load: a home without a settings file answers the fallbacks, and never fails")
    void loadOfNothing() {
        final Settings settings = Settings.load(home);
        assertEquals(0, settings.getInt("board.wip.limit", 0), "nothing remembered: the fallback");
        assertEquals(1280, settings.getInt("window.width", 1280), "nothing remembered: the fallback");
    }

    @Test
    @DisplayName("a value survives the round trip through the file")
    void roundTrip() {
        final Settings settings = Settings.load(home);
        settings.setInt("window.width", 1600);
        settings.setInt("board.wip.limit", 3);
        settings.save(home);

        final Settings again = Settings.load(home);
        assertEquals(1600, again.getInt("window.width", 1280));
        assertEquals(3, again.getInt("board.wip.limit", 0));
    }

    @Test
    @DisplayName("a broken settings file answers the fallbacks — it never throws")
    void brokenFile() throws Exception {
        Files.createDirectories(home);
        // bytes that are not UTF-8 text at all — the reader stumbles, the settings fall back
        Files.write(home.resolve("settings.properties"), new byte[] {(byte) 0xC3, (byte) 0x28, (byte) 0xFF});
        final Settings settings = Settings.load(home);
        assertEquals(7, settings.getInt("window.width", 7), "the broken file falls back");
        // and a good save replaces the broken one
        settings.setInt("window.width", 900);
        settings.save(home);
        assertEquals(900, Settings.load(home).getInt("window.width", 7));
    }

    @Test
    @DisplayName("a number that is not a number falls back instead of throwing")
    void garbageValue() throws Exception {
        Files.createDirectories(home);
        Files.writeString(home.resolve("settings.properties"), "window.width=wide\n");
        assertEquals(5, Settings.load(home).getInt("window.width", 5), "the garbage falls back");
        assertTrue(true, "and nothing threw");
    }
}