package taskmgr;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Copies a golden data folder from the test resources into a temporary folder. The tests open
 * golden folders there, never where they lie: opening a storage writes to its folder.
 */
public final class GoldenFolders {

    private GoldenFolders() {
    }

    /**
     * Copies the folder.
     *
     * @param name   the folder under the test resources, for example {@code tme9-golden}
     * @param target where to put it; created when it does not exist
     * @return the copy
     * @throws IOException when the resources cannot be read or the target written
     */
    public static Path copy(final String name, final Path target) throws IOException {
        final Path source;
        try {
            source = Path.of(GoldenFolders.class.getResource("/" + name).toURI());
        } catch (final URISyntaxException | NullPointerException e) {
            throw new IllegalStateException("no test resource /" + name, e);
        }
        try (Stream<Path> walk = Files.walk(source)) {
            for (final Path path : walk.toList()) {
                Files.copy(path, target.resolve(source.relativize(path).toString()));
            }
        }
        return target;
    }
}
