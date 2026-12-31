/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.tools;

import com.sun.net.httpserver.HttpServer;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE INTEROP RELAY PIN (the collab task api-interop-write-relay, 2026-12-30): the
 * coordination verbs must be writable from every non-seat session. THE INCIDENT
 * (the stress test 28.12 + the kickoff probe 30.12): interop_log_write from a
 * non-seat session hit the local MULTIREAD mount and refused — the agents could
 * not coordinate through the shared log at all, and the seat's own REST write
 * refused too because the interop classes never entered the base model (the bridge
 * deployments never write them, so the first-save declaration never fires).
 *
 * <p>The two stacked fixes, each pinned:</p>
 * <ol>
 * <li>LAYER 1 — the relay: the interop verbs join the write-relay family and ride
 * the seat's generic gated write as the save envelope (the convention 71a8011c:
 * never executed locally, the dead seat = the honest refusal);</li>
 * <li>LAYER 2 — the model bootstrap: the seat sidecar re-asserts its own interop
 * classes into MODEL.yaml at every boot (the explicit-class descriptor refresh —
 * no canary records), so the trust gate opens for the relayed saves.</li>
 * </ol>
 */
@DisplayName("the interop relay: the verbs relay to the seat, the seat model carries the classes")
public class XdMcpInteropRelayPinTest {

    @TempDir
    Path folder;

    private Path db;
    private HttpServer seat;
    private final List<String> seatBodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "interoprelay-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @AfterEach
    public void stopSeat() {
        if (seat != null) {
            seat.stop(0);
        }
    }

    @Test
    @DisplayName("the source pins: the relay names the interop verbs, the sidecar bootstraps the classes")
    public void theSourcePins() throws Exception {
        final String mcp = readMainSource("XdMcp.java");
        final String relayRegion = relayRegion(mcp);
        assertTrue(relayRegion.contains("\"interop_log_write\"") && relayRegion
                        .contains("\"interop_memory_write\""),
                "the write-relay region must name BOTH interop verbs");
        assertTrue(relayRegion.contains("AgentInterOpLogEntry") && relayRegion
                        .contains("AgentInterOpMemoryEntry"),
                "the interop relay rides the generic gated write with the entry classes");
        final String sidecar = readMainSource("XdSidecar.java");
        assertTrue(sidecar.contains("declareModelClasses")
                        && sidecar.contains("AgentInterOpLogEntry.class")
                        && sidecar.contains("AgentInterOpMemoryEntry.class"),
                "the seat sidecar must declare the interop classes into the model at open");
        final int declareAt = sidecar.indexOf("declareModelClasses");
        assertTrue(sidecar.indexOf("writeUnlocked") >= 0 && declareAt > 0,
                "the bootstrap rides the sidecar's open config");
    }

    @Test
    @DisplayName("the interop verbs relay the save envelope to the seat and never write locally")
    public void theRelayRidesTheSeat() throws Exception {
        startRecordingSeat();
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false,
                "http://127.0.0.1:" + seat.getAddress().getPort() + "/write");

        final Map<String, Object> logReply = replyOf(s.process(callof(10, "interop_log_write",
                "{\"author\":\"zcode-partner\",\"slug\":\"relay-pin-entry\","
                        + "\"message\":\"the relayed coordination line\"}")));
        assertEquals("{\"ok\":true,\"relay\":\"seat\"}", logReply.get("text"),
                "the seat answer rides verbatim: " + logReply);
        assertEquals(1, seatBodies.size(), "exactly one seat POST");
        @SuppressWarnings("unchecked")
        final Map<String, Object> envelope =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(seatBodies.get(0));
        assertEquals("save", envelope.get("op"), "the relay = the gated save: " + envelope);
        assertEquals("io.github.xdstorage.model.AgentInterOpLogEntry", envelope.get("class"),
                "the log class: " + envelope);
        @SuppressWarnings("unchecked")
        final Map<String, Object> fields = (Map<String, Object>) envelope.get("fields");
        assertEquals("relay-pin-entry", fields.get("slug"), String.valueOf(fields));
        assertEquals("zcode-partner", fields.get("author"), String.valueOf(fields));
        assertEquals("the relayed coordination line", fields.get("message"), String.valueOf(fields));
        assertNotNull(fields.get("created"), "the created rides for the handler parity");

        final Map<String, Object> memReply = replyOf(s.process(callof(11, "interop_memory_write",
                "{\"author\":\"zcode-partner\",\"slug\":\"relay-pin-memory\","
                        + "\"nodes\":\"{the:state}\"}")));
        assertEquals(2, seatBodies.size(), "the memory verb relayed too");
        @SuppressWarnings("unchecked")
        final Map<String, Object> memEnvelope =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(seatBodies.get(1));
        assertEquals("io.github.xdstorage.model.AgentInterOpMemoryEntry", memEnvelope.get("class"),
                "the memory class: " + memEnvelope);

        // the single-writer discipline: nothing landed in the local MULTIREAD mount
        assertFalse(Files.exists(db.resolve("data").resolve("AgentInterOpLogEntry")),
                "the relayed write NEVER executes locally");
    }

    @Test
    @DisplayName("the dead seat = the honest refusal, the local mount stays untouched")
    public void theDeadSeatRefusesHonestly() throws Exception {
        // a port with no listener: bind once, close — the OS keeps the port busy
        // briefly, but an unbound high port refuses the connect deterministically
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false,
                "http://127.0.0.1:9/test");
        final Map<String, Object> reply = replyOf(s.process(callof(20, "interop_log_write",
                "{\"author\":\"zcode-partner\",\"slug\":\"dead-seat\",\"message\":\"x\"}")));
        assertEquals(Boolean.TRUE, reply.get("isError"), "the dead seat = the tool-level"
                + " error: " + reply);
        final String text = String.valueOf(reply.get("text"));
        assertTrue(text.contains("NOT executed"), "the refusal promises nothing: " + text);
        assertFalse(Files.exists(db.resolve("data").resolve("AgentInterOpLogEntry")),
                "the failed relay never falls back to the local write");
    }

    @Test
    @DisplayName("the seat sidecar boot: the model gains the interop classes, the REST write lands")
    public void theSeatModelBootstrapsTheInteropClasses() throws Exception {
        final XdSidecar.Serving serving = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        assertNotNull(serving, "the seat sidecar starts");
        final int port = serving.server.getAddress().getPort();
        try {
            final String body = "{\"op\":\"save\",\"class\":\"io.github.xdstorage.model.AgentInterOpLogEntry\","
                    + "\"fields\":{\"slug\":\"bootstrap-pin\",\"author\":\"zcode-partner\","
                    + "\"message\":\"the bootstrapped coordination line\",\"created\":"
                    + "\"2026-12-30T12:00:00\"}}";
            final String writeAnswer = http("POST", "http://127.0.0.1:" + port + "/write", body);
            assertTrue(writeAnswer.contains("\"ok\""), "the bootstrapped class saves through"
                    + " the trust gate: " + writeAnswer);
            final String queryAnswer = http("GET", "http://127.0.0.1:" + port
                    + "/query?class=AgentInterOpLogEntry&index=by_slug&op=EQUALS&value=bootstrap-pin", null);
            assertTrue(queryAnswer.contains("bootstrap-pin"), "the record reads back: "
                    + queryAnswer);
            final String model = Files.readString(db.resolve("MODEL.yaml"), StandardCharsets.UTF_8);
            assertTrue(model.contains("AgentInterOpLogEntry"), "MODEL.yaml declares the log class");
            assertTrue(model.contains("AgentInterOpMemoryEntry"), "MODEL.yaml declares the memory class");
            // THE SKILL ENTRY (the owner's catch: the units-of-records class the
            // docs promised — invisible until the bootstrap): the list answers
            final String skillList = http("GET", "http://127.0.0.1:" + port
                    + "/list?class=SkillEntry", null);
            assertFalse(skillList.contains("not declared"),
                    "the SkillEntry lists without the trust-gate refusal: " + skillList);
        } finally {
            serving.server.stop(0);
            serving.storage.shutdown();
        }
    }

    // ── the harness ───────────────────────────────────────────────────────────────────────

    private void startRecordingSeat() throws IOException {
        seat = HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        seat.createContext("/write", exchange -> {
            final byte[] body = exchange.getRequestBody().readAllBytes();
            seatBodies.add(new String(body, StandardCharsets.UTF_8));
            final byte[] answer = "{\"ok\":true,\"relay\":\"seat\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(answer);
            }
        });
        seat.start();
    }

    /** The write-relay source region: from the first writeProxyUrl guard to the
     *  fresh-read relay block — the slice where the write verbs live. */
    private static String relayRegion(final String mcp) {
        final int from = mcp.indexOf("writeProxyUrl != null");
        assertTrue(from >= 0, "the relay region exists in XdMcp");
        final int to = mcp.indexOf("the fresh-read relay failed", from);
        return to > from ? mcp.substring(from, to) : mcp.substring(from);
    }

    private static String callof(final int id, final String tool, final String argumentsJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + argumentsJson + "}}";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> replyOf(final String line) {
        try {
            final Map<String, Object> reply =
                    (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
            final Map<String, Object> result = (Map<String, Object>) reply.get("result");
            assertNotNull(result, "the result present: " + line);
            final List<Object> content = (List<Object>) result.get("content");
            assertNotNull(content, "the content present: " + line);
            final Map<String, Object> first = (Map<String, Object>) content.get(0);
            final Map<String, Object> out = new java.util.LinkedHashMap<>();
            out.put("text", first.get("text"));
            out.put("isError", result.get("isError"));
            return out;
        } catch (final RuntimeException failure) {
            throw new IllegalStateException("the reply is not parseable: " + line, failure);
        }
    }

    private static String http(final String method, final String url, final String body) throws IOException {
        final java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url)
                .openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setReadTimeout(15_000);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        final java.io.InputStream stream = c.getResponseCode() >= 400
                ? c.getErrorStream() : c.getInputStream();
        final byte[] bytes = stream.readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** The main source next to the test module (the same walk-up as the drift pin). */
    private static String readMainSource(final String name) throws Exception {
        final Path relative = Path.of("src", "main", "java", "io", "github", "xdstorage",
                "tools", name);
        Path cwd = Path.of("").toAbsolutePath();
        for (int i = 0; i <= 6; i++) {
            final Path candidate = cwd.resolve(relative);
            if (Files.exists(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
            final Path parent = cwd.getParent();
            if (parent == null) {
                break;
            }
            cwd = parent;
        }
        throw new IllegalStateException("the main source " + name + " not found from "
                + Path.of("").toAbsolutePath());
    }
}
