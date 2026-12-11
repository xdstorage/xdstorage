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
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    @DisplayName("export dumps the records shallowly; a missing parameter = 400 with the guidance")
    public void exportAndParamErrors() throws Exception {
        final String dump = get("/export?class=ShellRecord");
        assertTrue(dump.startsWith("200:"), dump);
        assertTrue(dump.contains("\"count\":3"), dump);
        assertTrue(dump.contains("alphabet"), dump);

        final String noClass = get("/export");
        assertTrue(noClass.startsWith("400:"), noClass);
        assertTrue(noClass.contains("'class' parameter is required"), noClass);
    }
}
