package io.github.xdstorage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE DOCS HUB CONTRACT (task 2.4.0/14; the 2.1.0/21 lint pattern extended):
 * the docs must not rot and must not scatter.
 *
 * 1. every relative markdown link in docs/README.md (the hub) resolves;
 * 2. NO ORPHANS: every docs/*.md (the root level) is linked from the hub by
 *    name; every task train has its README index linked from the hub;
 * 3. THE PROTECTED FIRST SCREEN (the owner's, binding): the main README's
 *    head keeps the MCP + the QuickStart + the honest when-NOT markers —
 *    the hub consolidation never buries the front door.
 */
@DisplayName("2.4.0/14: the docs hub contract")
public class XdStorageDocsHubContractTest {

    private static Path repoRoot() {
        // the surefire cwd = the module dir = the repo root (the single-module build;
        // the CI checkouts = the same shape — the 2.1.0/21 precedent)
        return Paths.get("").toAbsolutePath().normalize();
    }

    private static String read(final Path path) throws Exception {
        return new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("every relative markdown link in the docs hub resolves")
    public void hubLinksResolve() throws Exception {
        final Path root = repoRoot();
        final String hub = read(root.resolve("docs").resolve("README.md"));
        final Matcher links = Pattern.compile("\\(([^()\\s]+\\.md)\\)").matcher(hub);
        final List<String> broken = new ArrayList<>();
        while (links.find()) {
            final Path resolved = root.resolve("docs").resolve(links.group(1)).normalize();
            if (!Files.exists(resolved)) {
                broken.add(links.group(1));
            }
        }
        assertTrue(broken.isEmpty(), "the dead hub links: " + broken);
    }

    @Test
    @DisplayName("no orphan docs: every root-level doc is on a hub shelf")
    public void noOrphanDocs() throws Exception {
        final Path root = repoRoot();
        final String hub = read(root.resolve("docs").resolve("README.md"));
        final List<String> orphans = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root.resolve("docs"), 1)) {
            for (final Path doc : (Iterable<Path>) walk::iterator) {
                final String name = doc.getFileName().toString();
                if (!name.endsWith(".md") || name.equals("README.md")) {
                    continue;
                }
                if (!hub.contains(name)) {
                    orphans.add(name);
                }
            }
        }
        assertTrue(orphans.isEmpty(), "the orphan docs (not on any hub shelf): " + orphans
                + " — add them to docs/README.md or move to docs/history/");
    }

    @Test
    @DisplayName("every task train has its README index linked from the hub")
    public void trainIndexesLinked() throws Exception {
        final String hub = read(repoRoot().resolve("docs").resolve("README.md"));
        for (final String train : new String[]{"2.1.0", "2.2.0", "2.3.0", "2.4.0"}) {
            assertTrue(hub.contains("tasks/" + train + "/README.md"),
                    "the train " + train + " is not linked from the docs hub");
            assertTrue(Files.exists(repoRoot().resolve("docs").resolve("tasks")
                    .resolve(train).resolve("README.md")),
                    "the train " + train + " lacks its README index");
        }
    }

    @Test
    @DisplayName("THE PROTECTED FIRST SCREEN: the main README keeps the MCP/QuickStart/when-NOT markers")
    public void protectedFirstScreen() throws Exception {
        final String readme = read(repoRoot().resolve("README.md"));
        final String head = readme.substring(0, Math.min(readme.length(), 4000));
        assertTrue(head.contains("MCP"), "the README head lost the MCP mention");
        assertTrue(head.toLowerCase().contains("quickstart")
                        || head.toLowerCase().contains("five minutes"),
                "the README head lost the quickstart (the five-minutes section)");
        // the when-NOT section = the README's honest core: the section must EXIST
        // (the visibility = via the README's structure), the head window = too
        // fragile for the growing front matter
        assertTrue(readme.contains("## When not"),
                "the README lost the honest when-NOT section");
    }
}
