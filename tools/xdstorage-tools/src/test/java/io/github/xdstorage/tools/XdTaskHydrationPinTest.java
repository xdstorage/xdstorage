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
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE TASK HYDRATION PIN (the collab task task-read-hydration, the
 * mcp-comfort-review finding 1): the task-centric workflows (the collab
 * protocol lives on the tasks!) stop paying the 3-call id dance —
 * memory_tasks {hydrate:"body"} inlines the capped paragraph bodies (the
 * honest truncation marker naming the full size) and the acceptances
 * ({criteria, done}) into the list records; WITHOUT the hydrate = the cheap
 * shells (the contract: the opt-in, the list stays cheap).
 */
@DisplayName("the task hydration pin: the opt-in bodies + the acceptances inline, the shells stay cheap")
public class XdTaskHydrationPinTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "hydrpin-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("hydration-pin-task");
            task.setTitle("The Hydration Pin Task");
            task.setStatus(TaskStatus.OPEN);
            final TaskParagraphEntry paragraph = new TaskParagraphEntry();
            paragraph.setTitle("body");
            final String longBody = "the long body paragraph. ".repeat(120);   // ~2900 chars
            paragraph.setBody(longBody);
            task.getParagraphs().add(paragraph);
            final TaskAcceptanceEntry acceptance = new TaskAcceptanceEntry();
            acceptance.setCriteria("the pin criterion green");
            task.getAcceptances().add(acceptance);
            storage.save(task, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("hydrate=body inlines the capped body + the acceptances; the shells stay cheap")
    public void theHydrationContract() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        // THE HYDRATED ASK
        final Map<String, Object> hydrated = replyOf(s.process(call(10, "memory_tasks",
                "{\"status\":\"OPEN\",\"hydrate\":\"body\"}")));
        final String hydratedText = String.valueOf(hydrated.get("text"));
        assertTrue(hydratedText.contains("\"hydrated\":true"), "the hydration flag rides: "
                + hydratedText.substring(0, Math.min(200, hydratedText.length())));
        assertTrue(hydratedText.contains("bodyTruncated"), "the long body = capped with the"
                + " honest marker");
        assertTrue(hydratedText.contains("the long body paragraph"), "the body text inlines");
        assertTrue(hydratedText.contains("the pin criterion green"), "the acceptance criteria"
                + " inline");
        // THE BARE ASK = the cheap shells
        final Map<String, Object> bare = replyOf(s.process(call(11, "memory_tasks",
                "{\"status\":\"OPEN\"}")));
        final String bareText = String.valueOf(bare.get("text"));
        assertFalse(bareText.contains("\"hydrated\""), "the bare ask = no hydration flag: "
                + bareText.substring(0, Math.min(200, bareText.length())));
        assertFalse(bareText.contains("the long body paragraph"), "the shells carry no body");
        s.close();
    }

    @Test
    @DisplayName("the bridge mode: the relayed memory_tasks hydrates through the seat's /tasks")
    public void theBridgeModeRelayHydrates() throws Exception {
        // THE PARITY PIN (live-caught 2026-12-30): the raw /query relay silently
        // lost the hydration and the board — the relay must hit the seat's
        // /tasks route carrying the SAME semantics as the local dispatch
        final XdSidecar.Serving seat = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        assertNotNull(seat, "the seat starts");
        try {
            final XdMcp.Session relayed = new XdMcp.Session(db.toString(), false,
                    "http://127.0.0.1:" + seat.server.getAddress().getPort() + "/write");
            final Map<String, Object> map = replyOf(relayed.process(call(30, "memory_tasks",
                    "{\"status\":\"OPEN\",\"hydrate\":\"body\"}")));
            final String text = String.valueOf(map.get("text"));
            assertTrue(text.contains("the long body paragraph"),
                    "the relayed answer carries the inlined body: "
                            + text.substring(0, Math.min(300, text.length())));
            assertTrue(text.contains("the pin criterion green"),
                    "the acceptances inline through the relay");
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
}
