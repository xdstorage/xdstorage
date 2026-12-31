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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE BASE DECLARATIVE CONTRACT PIN (the collab task base-declarative-contract,
 * the owner's order 2026-12-30): every newly created base must (1) declare WHAT
 * it exists for — the purpose REQUIRED at the init (the honest refusal without
 * it); (2) carry the how-to-work declarations (the api-guide + the
 * collab-protocol standard documents); (3) declare the state model
 * declaratively (OPEN = queued, WIP = in progress with the owner named, DONE =
 * closed with the verification, the parallel = the role labels + the plans).
 * The surfaces (the initialize instructions, /health, the api map) carry the
 * purpose and warn loudly on the absence.
 */
@DisplayName("the base contract pin: the purpose required, the guides created, the surfaces carry both")
public class XdBaseInitPinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("base-init refuses honestly without the purpose; the purpose lands in the project and the guides")
    public void theInitContract() throws Exception {
        final Path db = folder.resolve("db");
        // THE REFUSAL: no purpose = no base identity card
        final int refused = new XdToolsCli().run(new String[]{"base-init", db.toString()});
        assertEquals(2, refused, "the purpose-less init refuses with the usage exit");
        // THE HONEST INIT
        final int exit = new XdToolsCli().run(new String[]{"base-init", db.toString(),
                "--purpose", "the senior-java knowledge base: the books, the tasks and"
                        + " the working protocols for the reading stream"});
        assertEquals(0, exit, "the purposeful init exits clean");
        // THE LOCK DISCIPLINE: the reads first, the session closed before the re-run
        String protocolBody;
        String guideBody;
        XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        try {
            final Map<String, Object> purposeDoc = replyOf(s.process(call(10, "memory_read",
                    "{\"slug\":\"collab-protocol\"}")));
            protocolBody = bodyOf(purposeDoc.get("text"));
            final Map<String, Object> apiGuide = replyOf(s.process(call(11, "memory_read",
                    "{\"slug\":\"api-guide\"}")));
            guideBody = bodyOf(apiGuide.get("text"));
        } finally {
            s.close();
        }
        assertTrue(protocolBody.contains("OPEN = QUEUED"), "the protocol declares the state"
                + " model: " + protocolBody.substring(0, Math.min(400, protocolBody.length())));
        assertTrue(protocolBody.contains("WIP = IN PROGRESS"), "the WIP semantics declared");
        assertTrue(protocolBody.contains("DONE = CLOSED"), "the DONE semantics declared");
        assertTrue(protocolBody.contains("ARCHIVED"), "the ARCHIVED semantics declared");
        assertTrue(protocolBody.toLowerCase().contains("parallel"), "the parallel work"
                + " declared");
        assertTrue(protocolBody.contains("interop_log_write"), "the announcements channel"
                + " declared");
        assertTrue(guideBody.contains("memory_labels"), "the api-guide declares the read"
                + " discipline");
        // THE IDEMPOTENT RE-RUN (the lock freed): the guides skip, the purpose updates
        final int rerun = new XdToolsCli().run(new String[]{"base-init", db.toString(),
                "--purpose", "the updated purpose line"});
        assertEquals(0, rerun, "the re-run exits clean");
        s = new XdMcp.Session(db.toString(), true);
        try {
            final String instructions = instructionsOf(s.process(
                    "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"initialize\",\"params\":{}}"));
            assertTrue(instructions.contains("THE BASE PURPOSE: the updated purpose line"),
                    "the re-run updated the purpose: "
                            + instructions.substring(0, Math.min(300, instructions.length())));
        } finally {
            s.close();
        }
    }

    @Test
    @DisplayName("the surfaces carry the purpose and warn loudly on its absence")
    public void theSurfacesCarryThePurpose() throws Exception {
        // THE FRESH BASE (no init): the instructions warn loudly
        final Path fresh = folder.resolve("fresh");
        final XdMcp.Session freshSession = new XdMcp.Session(fresh.toString(), true);
        final String freshInstructions = instructionsOf(freshSession.process(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}"));
        assertTrue(freshInstructions.contains("THE BASE PURPOSE IS NOT DECLARED"),
                "the fresh base warns loudly: "
                        + freshInstructions.substring(0, Math.min(300,
                        freshInstructions.length())));
        freshSession.close();
        // THE INITIALIZED BASE: the purpose rides the handshake
        final Path db = folder.resolve("db");
        assertEquals(0, new XdToolsCli().run(new String[]{"base-init", db.toString(),
                "--purpose", "the probe purpose: the collab round records"}), "the init ok");
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final String instructions = instructionsOf(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"initialize\",\"params\":{}}"));
        assertTrue(instructions.contains("THE BASE PURPOSE: the probe purpose"),
                "the handshake carries the purpose: "
                        + instructions.substring(0, Math.min(400, instructions.length())));
        assertTrue(instructions.contains("THE COLLABORATION"), "the handshake carries the"
                + " collab pointers");
        assertTrue(instructions.contains("collab-protocol"), "the handshake names the"
                + " protocol slug");
        // THE API MAP carries the structured contract
        final Map<String, Object> map = replyOf(s.process(call(3, "storage_api_map", "{}")));
        assertTrue(String.valueOf(map.get("text")).contains("the probe purpose"),
                "the api map carries the purpose: " + map.get("text"));
        s.close();
    }

    @Test
    @DisplayName("the birth ask: the first write without the purpose births the marker + the hint; with the purpose = the description")
    public void theBirthAsk() throws Exception {
        // THE UNDECLARED BIRTH: the first write answers with the loud hint, the
        // project births with the marker description
        final Path db = folder.resolve("birth");
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> written = replyOf(s.process(call(20, "memory_write",
                "{\"slug\":\"birth-probe\",\"body\":\"x\",\"author\":\"zcode-partner\"}")));
        final String text = String.valueOf(written.get("text"));
        assertTrue(text.contains("base_purpose_hint")
                        && text.contains("THE BASE PURPOSE IS NOT DECLARED"),
                "the undeclared birth carries the loud hint: " + text);
        // THE DECLARED BIRTH: the purpose lands as the project description, the
        // answer echoes it, the hint is gone
        final Map<String, Object> declared = replyOf(s.process(call(21, "memory_write",
                "{\"slug\":\"birth-probe-2\",\"body\":\"y\",\"author\":\"zcode-partner\","
                        + "\"purpose\":\"the probe base purpose\"}")));
        final String declaredText = String.valueOf(declared.get("text"));
        assertTrue(declaredText.contains("\"base_purpose\":\"the probe base purpose\""),
                "the declared birth echoes the purpose: " + declaredText);
        assertTrue(!declaredText.contains("base_purpose_hint"), "the hint gone after the"
                + " declaration: " + declaredText);
        s.close();
        // the description = the purpose (the raw verification)
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "birthpin-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ProjectEntry project = storage.load(ProjectEntry.class, "common", tx);
            storage.rollbackTransaction(tx);
            assertNotNull(project, "the common project exists");
            assertEquals("the probe base purpose", project.getDescription(),
                    "the purpose = the project description");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the bridge-mode freshness: the relayed session sees the seat's purpose, not its stale local mount")
    public void theBridgeModeSeesTheSeatPurpose() throws Exception {
        // the base with the declared purpose; the seat = the real sidecar, the
        // relay session = the fresh instance over the same folder
        final Path db = folder.resolve("relay");
        assertEquals(0, new XdToolsCli().run(new String[]{"base-init", db.toString(),
                "--purpose", "the seat-declared purpose line"}), "the init ok");
        final XdSidecar.Serving seat = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        assertNotNull(seat, "the seat starts");
        try {
            final XdMcp.Session relayed = new XdMcp.Session(db.toString(), false,
                    "http://127.0.0.1:" + seat.server.getAddress().getPort() + "/write");
            final Map<String, Object> map = replyOf(relayed.process(call(30,
                    "storage_api_map", "{}")));
            final String text = String.valueOf(map.get("text"));
            assertTrue(text.contains("the seat-declared purpose line"),
                    "the relayed api map carries the seat's declared purpose: "
                            + text.substring(0, Math.min(300, text.length())));
            relayed.close();
        } finally {
            seat.server.stop(0);
            seat.storage.shutdown();
        }
    }

    // ── the harness ───────────────────────────────────────────────────────────────────────

    private static String call(final int id, final String tool, final String argumentsJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + argumentsJson + "}}";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> replyOf(final String line) {
        final Map<String, Object> reply =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the result present: " + line);
        final List<Object> content = (List<Object>) result.get("content");
        assertNotNull(content, "the content present: " + line);
        final Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("text", ((Map<String, Object>) content.get(0)).get("text"));
        out.put("isError", result.get("isError"));
        return out;
    }

    /** The deep-read answer's paragraph body (the text = the JSON record). */
    private static String bodyOf(final Object text) {
        final Map<String, Object> parsed =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(String.valueOf(text));
        @SuppressWarnings("unchecked")
        final Map<String, Object> record = (Map<String, Object>) parsed.get("record");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> paragraphs =
                (List<Map<String, Object>>) record.get("paragraphs");
        final StringBuilder body = new StringBuilder();
        for (final Map<String, Object> paragraph : paragraphs) {
            body.append(paragraph.get("body")).append('\n');
        }
        return body.toString();
    }

    /** The initialize reply's instructions (the JSON-RPC result field, the plain
     *  string — not the tools/call content shape). */
    @SuppressWarnings("unchecked")
    private static String instructionsOf(final String line) {
        final Map<String, Object> reply =
                (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the initialize result present: " + line);
        return String.valueOf(result.get("instructions"));
    }

    @Test
    @DisplayName("the capability visibility: the fresh base names the jar's model classes in the handshake")
    public void theFreshBaseNamesTheCapabilities() throws Exception {
        // THE CLEAN BASE (no docs, no purpose): the handshake must name the
        // undeclared jar model classes — the agent sees the full capability set
        // at the first contact (the owner's «чтобы было понятно сразу»)
        final Path fresh = folder.resolve("cap-fresh");
        final XdMcp.Session s = new XdMcp.Session(fresh.toString(), true);
        final String instructions = instructionsOf(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":20,\"method\":\"initialize\",\"params\":{}}"));
        s.close();
        assertTrue(instructions.contains("IN THE JAR, NOT YET IN THIS BASE"),
                "the fresh handshake names the undeclared model classes: "
                        + instructions.substring(0, Math.min(300, instructions.length())));
        assertTrue(instructions.contains("SkillEntry") && instructions.contains("TaskLinkEntry"),
                "the capability lines name the concrete classes");
        // THE LOCK DISCIPLINE: the session closed before the base-init
        assertEquals(0, new XdToolsCli().run(new String[]{"base-init", fresh.toString(),
                "--purpose", "the capability visibility probe"}), "the init ok");
        final XdMcp.Session after = new XdMcp.Session(fresh.toString(), true);
        try {
            final String afterInit = instructionsOf(after.process(
                    "{\"jsonrpc\":\"2.0\",\"id\":21,\"method\":\"initialize\",\"params\":{}}"));
            assertTrue(afterInit.contains("the capability visibility probe"),
                    "the purpose rides after the init");
            // the declared classes (DocumentEntry, ProjectEntry...) flip to in_base —
            // the warning stays only for the still-undeclared classes (SkillEntry etc.)
            assertTrue(afterInit.contains("IN THE JAR, NOT YET IN THIS BASE"),
                    "the warning correctly persists for the still-undeclared classes");
        } finally {
            after.close();
        }
    }

}
