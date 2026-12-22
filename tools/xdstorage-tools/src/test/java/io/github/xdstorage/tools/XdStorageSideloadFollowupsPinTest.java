package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.BatchWriteRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 85-SIDELOAD follow-ups: the idempotency key (the twin suppression), the honest
 * error hygiene (the empty body never leaks the internals), the id-probe windows
 * (readRange/recent without the full export), the saturation verdict.
 */
@DisplayName("85 SIDELOAD: the idempotency, the honest errors, the windows, the saturation")
public class XdStorageSideloadFollowupsPinTest {

    @TempDir
    Path temp;

    private static String http(final int port, final String path, final String method,
                               final String body, final String idemKey) throws Exception {
        final HttpURLConnection conn = (HttpURLConnection)
                new URL("http://127.0.0.1:" + port + path).openConnection();
        conn.setRequestMethod(method);
        if (idemKey != null) {
            conn.setRequestProperty("Idempotency-Key", idemKey);
        }
        if (body != null) {
            conn.setDoOutput(true);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        final int status = conn.getResponseCode();
        final InputStream stream = status < 400 ? conn.getInputStream() : conn.getErrorStream();
        final StringBuilder answer = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                answer.append(line);
            }
        }
        return status + "|" + conn.getHeaderField("Idempotent-Replay") + "|" + answer;
    }

    private static void seed(final String folder, final String name, final int count) throws Exception {
        // THE SCHEMA-SEED RITUAL: the direct open creates the model row for the
        // entity class — the sidecar's trust gate opens the declared classes only
        final IXdFileStorage seeder = XdStorageProvider.newOrGetFileStorage(
                "sideload-seed-" + name, folder, 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = seeder.beginTransaction(60_000L);
            for (int i = 1; i <= count; i++) {
                final BatchWriteRecord r = new BatchWriteRecord();
                r.setSlug("seed-" + i);
                r.setPayload("запись " + i);
                seeder.save(r, tx);
            }
            seeder.commitTransaction(tx);
        } finally {
            seeder.shutdown();
        }
    }

    @Test
    @DisplayName("the idempotency key suppresses the twins; the empty body answers honestly; the windows probe")
    public void sideloadRound() throws Exception {
        final Path folder = temp.resolve("base");
        Files.createDirectories(folder);
        seed(folder.toString(), "main", 2);
        final XdSidecar.Serving serving = XdSidecar.start(
                folder.toString(), 18091, true, "127.0.0.1");
        try {
            // (a) THE IDEMPOTENCY: the same key twice = ONE record, the replay marked
            final String first = http(18091, "/write", "POST",
                    "{\"op\":\"save\",\"class\":\"BatchWriteRecord\","
                            + "\"fields\":{\"slug\":\"idem-1\",\"payload\":\"идемпотентная\"}}", "key-1");
            final String second = http(18091, "/write", "POST",
                    "{\"op\":\"save\",\"class\":\"BatchWriteRecord\","
                            + "\"fields\":{\"slug\":\"idem-2\",\"payload\":\"идемпотентная\"}}", "key-1");
            assertTrue(first.startsWith("200|"), "the keyed write acknowledges: " + first);
            assertTrue(second.startsWith("200|true|"),
                    "the replay carries the Idempotent-Replay marker: " + second);
            assertEquals(first.substring(first.indexOf('|', first.indexOf('|') + 1)),
                    second.substring(second.indexOf('|', second.indexOf('|') + 1)),
                    "the replay returns the stored answer body byte-identical (the second payload IGNORED)");

            // (b) NO KEY = the legacy behavior (the write lands)
            final String legacy = http(18091, "/write", "POST",
                    "{\"op\":\"save\",\"class\":\"BatchWriteRecord\","
                            + "\"fields\":{\"slug\":\"legacy-1\",\"payload\":\"обычная\"}}", null);
            assertTrue(legacy.startsWith("200|"), "the unkeyed write acknowledges");

            // (c) THE COUNT: 4 records (2 seed + 1 keyed + 1 legacy; the twin suppressed)
            final String recent = http(18091, "/recent?class=BatchWriteRecord&n=10", "GET", null, null);
            assertTrue(recent.contains("\"count\":4"), "exactly 4 records exist: " + recent);
            assertTrue(recent.contains("legacy-1"), "the newest record first (85-S4b): " + recent);

            // (d) S4b: /range = the correct window through the id probes (the
            // sidecar's allocator block = 101-200 — the blocks of 100 per open)
            final String range = http(18091, "/range?class=BatchWriteRecord&from_id=101&to_id=102&limit=10",
                    "GET", null, null);
            assertTrue(range.contains("\"count\":2"), "the window answers the 2 sidecar records: " + range);

            // (e) S5: THE EMPTY BODY = the honest refusal, not the «Index 0» leak
            final String empty = http(18091, "/write", "POST", "", null);
            assertTrue(empty.startsWith("400|"), "the empty body refuses: " + empty);
            assertTrue(empty.contains("the request body is empty"),
                    "the honest text names the shape: " + empty);
            assertFalse(empty.contains("Index"), "no internal leak: " + empty);

            // (f) S5: the garbage JSON = the honest refusal
            final String garbage = http(18091, "/write", "POST", "{{{", null);
            assertTrue(garbage.startsWith("400|"), "the garbage body refuses: " + garbage);
        } finally {
            serving.server.stop(0);
            serving.storage.shutdown();
        }
    }

    @Test
    @DisplayName("the saturation verdict trips at 4/5 of the cap")
    public void saturationVerdict() {
        final java.util.concurrent.ThreadPoolExecutor exec = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(10),
                new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        assertFalse(XdSidecar.saturated(exec), "the empty queue is not saturated");
        for (int i = 0; i < 7; i++) {
            exec.getQueue().offer(() -> { });
        }
        assertFalse(XdSidecar.saturated(exec), "7/10 is below the 4/5 line");
        exec.getQueue().offer(() -> { });
        assertTrue(XdSidecar.saturated(exec), "8/10 trips the verdict");
        assertEquals(8, exec.getQueue().size());
    }
}
