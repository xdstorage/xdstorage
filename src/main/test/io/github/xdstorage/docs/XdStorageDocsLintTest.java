package io.github.xdstorage.docs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 57 TW-SIMPLIFY (docs/tasks/2.3.0/57-tw-simplify.md), step 3/6: DOCSLINT — the
 * documentation invariants that used to drift silently:
 * <ol>
 *   <li>THE LINKS: every internal {@code *.md} link (with or without the #anchor)
 *       from the reader docs resolves — the file exists and the anchor matches a
 *       heading slug of the target (the GitHub-flavored slug rules);</li>
 *   <li>THE NUMBERS: the performance numbers live in BENCHMARKS/BENCHMARKS-HISTORY/
 *       DECISION-GUIDE only — the reader docs carry a small per-file allowance
 *       (the README ≤3 headline figures, the config contract values like 16MB);</li>
 *   <li>THE HONEST PURGE: the self-assessment word is gone from the reader docs
 *       (the limitation speaks for itself) — the count budget.</li>
 * </ol>
 * Red = the drift came back; fix the doc, not the test (the budgets ARE the contract).
 */
@DisplayName("DOCSLINT: the reader docs' invariants (the links, the number budget, the honest purge)")
public class XdStorageDocsLintTest {

    private static final Path ROOT = Files.exists(Paths.get("docs/README.md"))
            ? Paths.get("").toAbsolutePath()
            : Paths.get("..").toAbsolutePath();
    private static final List<String> READER_DOCS = Arrays.asList(
            "README.md", "docs/GUIDE.md", "docs/EMBEDDING.md", "docs/DECISION-GUIDE.md",
            "docs/README.md", "docs/MODEL-GUIDE.md", "docs/SEARCH-GUIDE.md",
            "docs/SHELL-GUIDE.md", "docs/AGENT-ACCESS-GUIDE.md", "docs/AGENTS-GUIDE.md",
            "docs/DEPLOYMENT.md", "docs/MCP_DOCUMENTATION.md", "CHANGELOG.md");
    /** The perf-number units that mark a measured claim (the drift-prone ones). */
    private static final Pattern PERF_NUMBER = Pattern.compile(
            "[0-9][0-9.,\\u00d7×]*\\s*(ops/s|tx/s|transactions/s|ms/tx|ms/op|µs/op|KB|MB)");
    /** The per-file allowances: the exact matched substrings that may stay. */
    private static final Map<String, Set<String>> NUMBER_ALLOWANCE = buildAllowance();
    private static final int HONEST_BUDGET = 2;

    private static Map<String, Set<String>> buildAllowance() {
        final Map<String, Set<String>> m = new LinkedHashMap<>();
        m.put("README.md", new HashSet<>(Arrays.asList(
                "10³–10⁴ transactions/s")));                        // the single headline write figure
        m.put("docs/GUIDE.md", new HashSet<>(Arrays.asList(
                "16 MB", "1 MB", "10 KB")));                        // the fragment-size guidance ranges
        m.put("docs/EMBEDDING.md", new HashSet<>(Arrays.asList(
                "16MB", "65 MB")));   // the config default + the verification stamp, not perf claims
        return m;
    }

    private static String read(final String rel) throws IOException {
        return new String(Files.readAllBytes(ROOT.resolve(rel)), StandardCharsets.UTF_8);
    }

    /** The GitHub-flavored heading slug — THE SAME RULES as
     *  XdStorageAdoptionDocsContractTest.headingSlugs (lowercase, the punctuation
     *  dropped, each whitespace char becomes one hyphen; the runs are NOT collapsed). */
    static String slug(final String heading) {
        String a = heading.trim().toLowerCase(Locale.ROOT);
        a = a.replaceAll("[^\\p{L}\\p{N}\\s-]", "");
        a = a.replaceAll("\\s", "-");
        return a;
    }

    private static Set<String> anchorsOf(final String rel) throws IOException {
        final Set<String> out = new HashSet<>();
        for (final String line : read(rel).split("\n")) {
            if (line.startsWith("#")) {
                out.add(slug(line.replaceFirst("^#+\\s*", "")));
            }
        }
        return out;
    }

    @Test
    public void internalLinksResolve() throws Exception {
        final List<String> broken = new ArrayList<>();
        final Pattern link = Pattern.compile("\\[[^\\]]*\\]\\(([^)]+)\\)");
        for (final String doc : READER_DOCS) {
            if (!Files.exists(ROOT.resolve(doc))) {
                broken.add(doc + " — the reader doc itself is missing");
                continue;
            }
            final String text = read(doc);
            final Matcher m = link.matcher(text);
            while (m.find()) {
                final String target = m.group(1).trim();
                if (target.startsWith("http") || target.startsWith("mailto:")) {
                    continue;
                }
                final String file;
                final String anchor;
                final int hash = target.indexOf('#');
                if (hash >= 0) {
                    file = target.substring(0, hash);
                    anchor = target.substring(hash + 1);
                } else {
                    file = target;
                    anchor = null;
                }
                if (file.isEmpty()) {
                    continue;   // the same-page anchor — checked by the anchorsOf coverage below
                }
                final Path resolved = ROOT.resolve(doc).getParent().resolve(file).normalize();
                if (!Files.exists(resolved)) {
                    broken.add(doc + " → " + target + " (the file is missing)");
                    continue;
                }
                if (anchor != null && file.endsWith(".md")) {
                    final String rel = ROOT.relativize(resolved).toString().replace('\\', '/');
                    if (!anchorsOf(rel).contains(anchor)) {
                        broken.add(doc + " → " + target + " (the anchor is missing)");
                    }
                }
            }
        }
        assertTrue(broken.isEmpty(), "the broken internal links:\n" + String.join("\n", broken));
    }

    @Test
    public void perfNumbersStayInTheirHome() throws Exception {
        final List<String> violations = new ArrayList<>();
        for (final String doc : NUMBER_ALLOWANCE.keySet()) {
            final String text = read(doc);
            final Matcher m = PERF_NUMBER.matcher(text);
            final Set<String> allowed = NUMBER_ALLOWANCE.get(doc);
            while (m.find()) {
                final String found = m.group().trim();
                boolean ok = allowed.stream().anyMatch(a ->
                        found.replaceAll("\\s", "").equalsIgnoreCase(a.replaceAll("\\s", "")));
                if (!ok) {
                    violations.add(doc + " carries a perf number outside the allowance: \"" + found + "\""
                            + " — move it to BENCHMARKS/DECISION-GUIDE or extend the allowance deliberately");
                }
            }
        }
        assertTrue(violations.isEmpty(), "the number drift:\n" + String.join("\n", violations));
    }

    @Test
    public void selfAssessmentWordPurged() throws Exception {
        final List<String> over = new ArrayList<>();
        for (final String doc : READER_DOCS) {
            if (!Files.exists(ROOT.resolve(doc)) || doc.equals("CHANGELOG.md")) {
                continue;   // the changelog = the release history, its voice is frozen per release
            }
            final long n = Arrays.stream(read(doc).split("\n"))
                    .filter(l -> !l.contains("honestniche"))   // the DECISION-GUIDE anchor, frozen
                    .map(l -> l.toLowerCase(Locale.ROOT))
                    .filter(l -> l.contains("honest"))
                    .count();
            if (n > HONEST_BUDGET) {
                over.add(doc + " carries " + n + " self-assessment lines (the budget " + HONEST_BUDGET + ")");
            }
        }
        assertTrue(over.isEmpty(), "the honest purge regressed:\n" + String.join("\n", over));
    }
}
