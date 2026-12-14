package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.ShellRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AGENTSIDECAR (docs/tasks/2.3.0/13): the HTTP pins. THE CONTRACT: five read-only
 * endpoints answer the JSON over the real HTTP; the trust gate opens the DECLARED
 * classes only (a foreign class name = the JSON error naming the declared set); the
 * unknown endpoint = 404; a missing parameter = 400 with the guidance; every answer
 * carries count/records shaped for the agents.
 */
@DisplayName("AGENTSIDECAR: read-only HTTP over one open storage, the trust gate inherited")
public class XdSidecarTest {

    @TempDir
    Path folder;

    private Path db;
    private XdSidecar.Serving serving;

    @BeforeEach
    public void start() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sc-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new ShellRecord(1L, "alpha", 10L), tx);
            storage.save(new ShellRecord(2L, "beta", 20L), tx);
            storage.save(new ShellRecord(3L, "alphabet", 30L), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        serving = XdSidecar.start(db.toString(), 0);
        org.junit.jupiter.api.Assertions.assertNotNull(serving);
    }

    @AfterEach
    public void stop() {
        if (serving != null) {
            serving.server.stop(0);
            serving.storage.shutdown();
        }
    }

    private String get(final String pathAndQuery) throws Exception {
        final URL url = new URL("http://localhost:" + serving.server.getAddress().getPort() + pathAndQuery);
        final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        final int code = connection.getResponseCode();
        final java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream();
        final StringBuilder body = new StringBuilder();
        try (final BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                body.append(line);
            }
        }
        return code + ":" + body;
    }

    @Test
    @DisplayName("health answers ok with the folder and the version; the unknown endpoint = 404")
    public void healthAndNotFound() throws Exception {
        final String health = get("/health");
        assertTrue(health.startsWith("200:"), health);
        assertTrue(health.contains("\"ok\":true") || health.contains("\"ok\": true"), health);
        assertTrue(health.contains(db.toString()), health);

        final String missing = get("/nope");
        assertTrue(missing.startsWith("404:"), missing);
        assertTrue(missing.contains("no such endpoint"), missing);
    }

    @Test
    @DisplayName("model lists the declared classes off MODEL.yaml")
    public void modelListsTheClasses() throws Exception {
        final String model = get("/model");
        assertTrue(model.startsWith("200:"), model);
        assertTrue(model.contains("io.github.xdstorage.entities.ShellRecord"), model);
        assertTrue(model.contains("by_label"), model);
    }

    @Test
    @DisplayName("query through the declared index answers the records; the trust gate refuses a foreign class by name")
    public void queryWorksAndTheTrustGateHolds() throws Exception {
        final String found = get("/query?class=ShellRecord&index=by_label&op=EQUALS&value=alpha");
        assertTrue(found.startsWith("200:"), found);
        assertTrue(found.contains("\"count\":1"), found);
        assertTrue(found.contains("alpha"), found);

        final String IN = get("/query?class=ShellRecord&index=by_label&op=IN&value=alpha,beta");
        assertTrue(IN.contains("\"count\":2"), IN);

        // the foreign class = the trust refusal, the declared set named
        final String foreign = get("/query?class=java.lang.String&index=none&op=EQUALS&value=x");
        assertTrue(foreign.contains("trust gate"), foreign);
        assertTrue(foreign.contains("io.github.xdstorage.entities.ShellRecord"), foreign);
    }

    @Test
    @DisplayName("inspect answers the survey; two concurrent requests both complete (the serialized executor)")
    public void inspectAndConcurrency() throws Exception {
        final String survey = get("/inspect");
        assertTrue(survey.startsWith("200:"), survey);
        assertTrue(survey.contains("ShellRecord"), survey);

        // two parallel GETs: the serialized executor queues them — both answer, neither hangs
        final String[] answers = new String[2];
        final Thread first = new Thread(() -> {
            try {
                answers[0] = get("/health");
            } catch (final Exception failure) {
                answers[0] = "failed: " + failure;
            }
        });
        final Thread second = new Thread(() -> {
            try {
                answers[1] = get("/model");
            } catch (final Exception failure) {
                answers[1] = "failed: " + failure;
            }
        });
        first.start();
        second.start();
        first.join(10_000);
        second.join(10_000);
        assertTrue(answers[0].startsWith("200:"), answers[0]);
        assertTrue(answers[1].startsWith("200:"), answers[1]);
    }

    @Test
    @DisplayName("a declared-but-not-on-classpath class = the honest refusal naming the restart recipe; the port conflict refuses the second start")
    public void theClasspathAndPortRefusals() throws Exception {
        // the MODEL declares a class this JVM cannot load: the trust gate = the honest
        // recipe (not a bare class name)
        final Path model = db.resolve("MODEL.yaml");
        final String original = new String(Files.readAllBytes(model), StandardCharsets.UTF_8);
        Files.write(model, original.replace("io.github.xdstorage.entities.ShellRecord",
                "no.such.app.GhostRecord").getBytes(StandardCharsets.UTF_8));
        try {
            final String ghost = get("/query?class=GhostRecord&index=by_label&op=EQUALS&value=x");
            assertTrue(ghost.contains("NOT on the sidecar's classpath"), ghost);
            assertTrue(ghost.contains("the application's entity classes"), ghost);
        } finally {
            Files.write(model, original.getBytes(StandardCharsets.UTF_8));
        }

        // the port already taken: the second start = null, the first serving keeps working
        final int taken = serving.server.getAddress().getPort();
        final XdSidecar.Serving second = XdSidecar.start(db.toString(), taken);
        org.junit.jupiter.api.Assertions.assertNull(second, "the second start on the taken port refuses");
        assertTrue(get("/health").startsWith("200:"), "the first serving survives the conflict");
    }

    @Test
    @DisplayName("SIDECARSEC: the server binds the LOOPBACK by default — the base is not on the network")
    public void theDefaultBindIsTheLoopback() throws Exception {
        // the wildcard bind (0.0.0.0) would expose the base to the network — the default
        // must be the loopback; --bind exists for the deliberate remote cases
        final java.net.InetAddress bind = serving.server.getAddress().getAddress();
        assertTrue(bind.isLoopbackAddress(), "the default bind = the loopback, got: " + bind.getHostAddress());
    }

    @Test
    @DisplayName("AGENTWRITE: POST /write is LOCKED on the read-only server; --write unlocks update/delete through the engine")
    public void theGatedHttpPost() throws Exception {
        final int port = serving.server.getAddress().getPort();

        // the read-only server: POST /write refused with the way out named
        final String locked = post(port, "{\"op\":\"update\",\"class\":\"ShellRecord\",\"id\":1,"
                + "\"fields\":{\"amount\":99}}");
        assertTrue(locked.startsWith("403:"), locked);
        assertTrue(locked.contains("--write"), locked);

        // the write-mode server: update lands, the follow-up GET proves it
        final XdSidecar.Serving writable = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        org.junit.jupiter.api.Assertions.assertNotNull(writable);
        final int writePort = writable.server.getAddress().getPort();
        try {
            final String updated = post(writePort, "{\"op\":\"update\",\"class\":\"ShellRecord\",\"id\":1,"
                    + "\"fields\":{\"amount\":99}}");
            assertTrue(updated.startsWith("200:"), updated);

            // the follow-up GET proves it — through the CHEAP range read (the export is off)
            final String prove = getOn(writePort, "/range?class=ShellRecord&from_id=1&to_id=1");
            assertTrue(prove.contains("99"), prove);

            final String deleted = post(writePort, "{\"op\":\"delete\",\"class\":\"ShellRecord\",\"id\":2}");
            assertTrue(deleted.startsWith("200:"), deleted);
            final String after = getOn(writePort, "/search?class=ShellRecord&text=beta");
            assertTrue(after.contains("\"count\":0"), after);
        } finally {
            writable.server.stop(0);
            writable.storage.shutdown();
        }
    }

    private String getOn(final int port, final String pathAndQuery) throws Exception {
        final URL url = new URL("http://localhost:" + port + pathAndQuery);
        final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        final StringBuilder body = new StringBuilder();
        try (final BufferedReader reader = new BufferedReader(
                new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                body.append(line);
            }
        }
        return connection.getResponseCode() + ":" + body;
    }

    private String post(final int port, final String jsonBody) throws Exception {
        final URL url = new URL("http://localhost:" + port + "/write");
        final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.getOutputStream().write(jsonBody.getBytes(StandardCharsets.UTF_8));
        final int code = connection.getResponseCode();
        final java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream();
        final StringBuilder body = new StringBuilder();
        try (final BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                body.append(line);
            }
        }
        return code + ":" + body;
    }

    @Test
    @DisplayName("/export is OFF by default: the loud refusal names the cheap family; the operator hatch = --allow-export")
    public void exportIsOffByDefaultWithTheOperatorHatch() throws Exception {
        // THE DEFAULT (the agents' surface): the full-class dump is refused — it
        // floods the context; the refusal names the replacements.
        final String refused = get("/export?class=ShellRecord");
        assertTrue(refused.startsWith("403:"), refused);
        assertTrue(refused.contains("/search"), refused);
        assertTrue(refused.contains("/read"), refused);

        final String noClass = get("/export");
        assertTrue(noClass.startsWith("403:"), noClass);

        // THE OPERATOR HATCH: the sidecar started with --allow-export serves the dump
        // (the owner's audits — not the agents' surface).
        final XdSidecar.Serving audit = XdSidecar.start(db.toString(), 0, false, "127.0.0.1", true);
        try {
            final int auditPort = audit.server.getAddress().getPort();
            final String dump = getOn(auditPort, "/export?class=ShellRecord");
            assertTrue(dump.startsWith("200:"), dump);
            assertTrue(dump.contains("\"count\":3"), dump);
            assertTrue(dump.contains("alphabet"), dump);
        } finally {
            audit.server.stop(0);
            audit.storage.shutdown();
        }
    }

    @Test
    @DisplayName("the knowledge-read endpoints: /search, /read?id, /range, /recent — the cheap server-side ops")
    public void knowledgeReadEndpointsServe() throws Exception {
        // THE SEED: MemoryEntry declared (the same dance as the gates — the direct open
        // between the sidecar generations).
        final IXdFileStorage seeder = XdStorageProvider.newOrGetFileStorage("seed-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        final long noteId;
        try {
            final IXdStorageTransaction tx = seeder.beginTransaction(60_000L);
            final io.github.xdstorage.entities.MemoryEntry note =
                    new io.github.xdstorage.entities.MemoryEntry();
            note.setSlug("sidecar-probe");
            note.setDescription("the sidecar knowledge probe");
            note.setBody("the body mentioning SEARCHABLE-TOKEN");
            note.setAuthor("test");
            note.setTags(java.util.Arrays.asList("probe-tag", "extra"));
            seeder.save(note, tx);
            seeder.commitTransaction(tx);
            noteId = note.getId();
        } finally {
            seeder.shutdown();
        }

        // /search: the text scan scoped to the fields, with the limit.
        final String search = get("/search?class=MemoryEntry&text=searchable-token&fields=body&limit=10");
        assertTrue(search.contains("sidecar-probe"), "the text search finds the note: " + search);
        final String byTagSearch = get("/search?class=MemoryEntry&tags=probe-tag");
        assertTrue(byTagSearch.contains("sidecar-probe"), "the tag search finds the note");
        final String emptySearch = get("/search?class=MemoryEntry&text=no-such-token-xyz");
        assertTrue(emptySearch.contains("memory_tags"), "the zero-hit answer recommends memory_tags");

        // /read?id= : the direct record read — no slug lookup, no export scan.
        final String read = get("/read?class=MemoryEntry&id=" + noteId);
        assertTrue(read.contains("sidecar-probe"), "the id read returns the record: " + read);
        final String readMiss = get("/read?class=MemoryEntry&id=99999");
        assertTrue(readMiss.contains("memory_search"), "the read miss recommends memory_search");

        // /range: the id window — the overview without storage_export.
        final String range = get("/range?class=MemoryEntry&from_id=1&to_id=" + noteId);
        assertTrue(range.contains("sidecar-probe"), "the range read covers the note");

        // /recent: the newest first.
        final String recent = get("/recent?class=MemoryEntry&n=1");
        assertTrue(recent.contains("sidecar-probe"), "the recent view lists the note: " + recent);

        // /tags?min_count= : the count-filtered orientation map.
        final String tags = get("/tags?class=MemoryEntry&min_count=2");
        assertFalse(tags.contains("probe-tag"), "the min_count filter drops the singleton tags: " + tags);
        final String tagsAll = get("/tags?class=MemoryEntry");
        assertTrue(tagsAll.contains("probe-tag"), "the unfiltered tag map keeps the singleton");
    }
}
