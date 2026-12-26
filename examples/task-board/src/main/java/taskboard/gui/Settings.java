package taskboard.gui;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * The application's settings: one properties file under the application's home
 * ({@code settings.properties}). The same discipline as {@link Databases} — the settings are a
 * convenience: a missing, broken or unwritable file never blocks the application, the caller
 * answers the fallback it gave.
 */
final class Settings {

    /** The settings file, under the application's home. */
    private static final String FILE = "settings.properties";

    private final Properties properties = new Properties();

    private Settings() {
    }

    /** Reads the settings of the home folder; a missing or broken file answers empty ones. */
    static Settings load(final Path home) {
        final Settings settings = new Settings();
        final Path file = home.resolve(FILE);
        if (Files.isRegularFile(file)) {
            try (final Reader reader = Files.newBufferedReader(file)) {
                settings.properties.load(reader);
            } catch (final IOException | RuntimeException e) {
                // a broken file = no settings; the caller's fallbacks answer
            }
        }
        return settings;
    }

    /** Writes the settings into the home folder; a failed write never blocks the caller. */
    void save(final Path home) {
        try {
            Files.createDirectories(home);
            try (final Writer writer = Files.newBufferedWriter(home.resolve(FILE))) {
                properties.store(writer, "task-board settings");
            }
        } catch (final IOException | RuntimeException e) {
            // the settings are a convenience — a failed save never blocks the application
        }
    }

    /** The whole number the key carries, or the fallback when it is missing or not a number. */
    int getInt(final String key, final int fallback) {
        final String value = properties.getProperty(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (final NumberFormatException e) {
            return fallback;
        }
    }

    /** Sets the whole number under the key — {@link #save(Path)} writes it out. */
    void setInt(final String key, final int value) {
        properties.setProperty(key, Integer.toString(value));
    }
}