package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TOOLSERG pins (docs/tasks/2.3.0/11): T-1/T-4 — the version + storage headers on
 * every command (human = stdout, --json = stderr, --print-path forces stdout);
 * T-3 — the inspect parity summary (the TME9 miss self-reports, the verdict
 * downgrades, the exit 1); plus the schema-diff --json forwarding (the flag died
 * in the dispatcher parse before this round).
 */
@DisplayName("11 TOOLSERG: the headers on every command + the inspect parity")
public class XdToolsCliHeaderParityPinTest {

    @TempDir
    Path temp;

    private final ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
    private PrintStream oldOut;
    private PrintStream oldErr;

    @AfterEach
    void restoreStreams() {
        if (oldOut != null) {
            System.setOut(oldOut);
        }
        if (oldErr != null) {
            System.setErr(oldErr);
        }
    }

    private void capture() {
        oldOut = System.out;
        oldErr = System.err;
        outBuf.reset();   // the fresh buffers per capture — the runs must not leak
        errBuf.reset();   // into each other's stream contract asserts
        System.setOut(new PrintStream(outBuf, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(errBuf, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return outBuf.toString(StandardCharsets.UTF_8);
    }

    private String err() {
        return errBuf.toString(StandardCharsets.UTF_8);
    }

    /** A healthy two-document base (closed before the reads — inspect never locks). */
    private Path seedBase(final String name) throws Exception {
        final Path folder = temp.resolve(name);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "hdr-" + System.nanoTime(), folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry a = new DocumentEntry();
            a.setProject(ProjectEntry.COMMON_PROJECT);
            a.setSlug("hdr-note-a");
            a.setType(DocumentType.NOTE);
            a.setDescription("the header pin document a");
            a.syncSearchText();
            s.save(a, tx);
            final DocumentEntry b = new DocumentEntry();
            b.setProject(ProjectEntry.COMMON_PROJECT);
            b.setSlug("hdr-note-b");
            b.setType(DocumentType.NOTE);
            b.setDescription("the header pin document b");
            b.syncSearchText();
            s.save(b, tx);
            s.commitTransaction(tx);
            // the structure declaration (schema-diff's side input) — the same call the
            // application's migration flow makes; the call runs INSIDE its own tx
            final IXdStorageTransaction stx = s.beginTransaction(60_000L);
            s.executeStructureUpdate(DocumentEntry.class);
            s.executeStructureUpdate(ProjectEntry.class);
            s.commitTransaction(stx);
        } finally {
            s.shutdown();
        }
        return folder;
    }

    /** The journals checkpoint (the fresh commits sit un-checkpointed = the honest
     *  ORPHANED-JOURNAL WARNINGS) — compact makes the folder inspect-clean. */
    private void compact(final Path folder) {
        assertEquals(0, new XdToolsCli().run(new String[]{"compact", folder.toString()}),
                "compact exits 0");
    }

    @Test
    @DisplayName("T-1/T-4: human = the headers on stdout; --json = stderr + the parseable stdout; --print-path forces stdout")
    public void headersFollowTheStreamContract() throws Exception {
        final Path folder = seedBase("hdr-human");
        compact(folder);
        final XdToolsCli cli = new XdToolsCli();

        // (1) human: both headers above the report, on stdout
        capture();
        final int code = cli.run(new String[]{"inspect", folder.toString()});
        restoreStreams();
        assertEquals(0, code, () -> "the healthy base = exit 0; OUT=" + out() + " ERR=" + err());
        assertTrue(out().contains("tools: "), "the version header on stdout: " + out());
        assertTrue(out().contains("engine: "), "the engine version named");
        assertTrue(out().contains("storage: " + folder.toAbsolutePath()),
                "the absolute storage path on stdout: " + out());
        assertTrue(out().contains("verdict: "), "the report follows the headers");

        // (2) --json: the stdout stays parseable, the headers ride stderr
        capture();
        final int jsonCode = cli.run(new String[]{"inspect", folder.toString(), "--json"});
        restoreStreams();
        assertEquals(0, jsonCode);
        final String jsonOut = out().trim();
        assertTrue(jsonOut.startsWith("{"), "the stdout is JSON-only: " + jsonOut.substring(0, Math.min(80, jsonOut.length())));
        assertFalse(jsonOut.contains("storage:"), "no storage line inside the JSON stream");
        assertTrue(err().contains("storage: " + folder.toAbsolutePath()),
                "the headers on stderr in --json: " + err());
        assertTrue(err().contains("tools: "), "the version header on stderr too");

        // (3) --print-path + --json: the storage line forced back to stdout (the opt-in)
        capture();
        final int forced = cli.run(new String[]{"inspect", folder.toString(), "--json", "--print-path"});
        restoreStreams();
        assertEquals(0, forced);
        assertTrue(out().contains("storage: " + folder.toAbsolutePath()),
                "the forced stdout storage line: " + out());
    }

    @Test
    @DisplayName("T-3: parity ok on the healthy base; the deleted data file = MISMATCH self-report + the verdict + the exit 1")
    public void paritySelfReportsTheIndexMiss() throws Exception {
        final Path healthy = seedBase("parity-ok");
        compact(healthy);
        final XdToolsCli cli = new XdToolsCli();

        // (1) the healthy base: parity ok everywhere, verdict OK, exit 0
        capture();
        final int ok = cli.run(new String[]{"inspect", healthy.toString(), "--json"});
        restoreStreams();
        assertEquals(0, ok);
        final String healthyJson = out();
        assertTrue(healthyJson.contains("\"parity\":\"ok\"") || healthyJson.contains("\"parity\": \"ok\""),
                "the summary parity ok: " + healthyJson.substring(0, Math.min(300, healthyJson.length())));
        assertTrue(healthyJson.contains("\"verdict\":\"OK\"") || healthyJson.contains("\"verdict\": \"OK\""),
                "the clean verdict");

        // (2) the damage: one data file gone, the index tree stays — the TME9 miss
        final Path broken = temp.resolve("parity-broken");
        copyTree(healthy, broken);
        try (Stream<Path> walk = Files.walk(broken.resolve("data").resolve("DocumentEntry"))) {
            final Path victim = walk.filter(p -> p.toString().endsWith(".yaml")).findFirst().orElse(null);
            if (victim != null) {
                Files.delete(victim);
            }
        }
        capture();
        final int bad = cli.run(new String[]{"inspect", broken.toString(), "--json"});
        restoreStreams();
        assertEquals(1, bad, "the parity mismatch = exit 1");
        final String brokenJson = out();
        assertTrue(brokenJson.contains("MISMATCH(DocumentEntry: records "), "the self-report: " + brokenJson);
        assertTrue(brokenJson.contains("\"verdict\":\"PARITY MISMATCH\"")
                        || brokenJson.contains("\"verdict\": \"PARITY MISMATCH\""),
                "the verdict downgrades: " + brokenJson.substring(0, Math.min(200, brokenJson.length())));
        assertTrue(brokenJson.contains("PARITY MISMATCH: a class carries records"), "the finding line");
    }

    @Test
    @DisplayName("schema-diff --json through the CLI: the dispatcher forwards the flag (it died in the parse before)")
    public void schemaDiffJsonForwarding() throws Exception {
        final Path a = seedBase("sd-a");
        final Path b = seedBase("sd-b");
        capture();
        new XdToolsCli().run(new String[]{"schema-diff", a.toString(), b.toString(), "--json"});
        restoreStreams();
        final String json = out().trim();
        // the identical seeds = the empty diff — but in the JSON form ([]), not the
        // human "OK: no differences found." (before this round the flag died in the
        // dispatcher parse and the human form printed regardless of --json)
        assertTrue(json.startsWith("[") || json.startsWith("{"),
                "the stdout is the JSON form now: " + json.substring(0, Math.min(80, json.length())));
        assertFalse(json.contains("OK: no differences"), "not the human form");
    }

    private static void copyTree(final Path from, final Path to) throws Exception {
        try (Stream<Path> walk = Files.walk(from)) {
            walk.forEach(src -> {
                try {
                    final Path dst = to.resolve(from.relativize(src).toString());
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(dst);
                    } else {
                        Files.createDirectories(dst.getParent());
                        Files.copy(src, dst);
                    }
                } catch (final java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
