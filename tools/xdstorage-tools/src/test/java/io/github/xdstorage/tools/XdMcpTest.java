package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.entities.ShellRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCPGATE (docs/tasks/2.3.0/26): the MCP-over-stdio pins. THE CONTRACT: one JSON-RPC 2.0
 * message per line; initialize answers the protocol version and the server info;
 * tools/list catalogs the storage_* tools (storage_write listed ONLY when the server was
 * spawned with --write); tools/call runs the tool and answers content[0].text = the JSON
 * answer; the trust gate failures = the tool-level isError results; a notification (no
 * id) answers nothing; a garbage line = the -32700 parse error.
 */
@DisplayName("MCPGATE: JSON-RPC over stdio, the storage_* tools, the gated write")
public class XdMcpTest {

    @TempDir
    Path folder;

    private Path db;

    /** The id the schema seed took — the id-based memory tests read through it. */
    static long seedNoteId;

    @BeforeEach
    public void fill() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mcp-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // the common project = the documents' parent (the dangling reference
            // would poison the lazy loads)
            storage.save(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT, tx);
            storage.save(new ShellRecord(1L, "alpha", 10L), tx);
            storage.save(new ShellRecord(2L, "beta", 20L), tx);
            // THE SCHEMA SEED (60-KBMCP): the KB model classes declare for the memory
            // tests (declare-on-first-save — the direct open = the seed between the
            // gates). The note = the document (the body = paragraphs[0], the facets
            // = the labels).
            final io.github.xdstorage.model.DocumentEntry probe =
                    new io.github.xdstorage.model.DocumentEntry();
            probe.setProject(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT);
            probe.setSlug("seed-probe");
            probe.setDescription("declares DocumentEntry for the tests");
            probe.setTitle("seed-probe");
            probe.setAuthor("test");
            probe.setLabels(new ArrayList<>(java.util.Arrays.asList("seed-tag")));
            final io.github.xdstorage.model.DocumentParagraphEntry seedBody =
                    new io.github.xdstorage.model.DocumentParagraphEntry();
            seedBody.setTitle("body");
            seedBody.setBody("the schema seed probe");
            probe.setParagraphs(new ArrayList<>(java.util.Arrays.asList(seedBody)));
            storage.save(probe, tx);
            storage.commitTransaction(tx);
            seedNoteId = probe.getId();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("initialize answers the protocol version and the server info")
    public void initializeHandshake() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> reply = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}"));
        assertEquals("2.0", reply.get("jsonrpc"));
        assertEquals(1L, ((Number) reply.get("id")).longValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result);
        assertTrue(String.valueOf(result.get("protocolVersion")).length() >= 10,
                "the protocol version named");
        assertNotNull(result.get("serverInfo"), "the server info present");
    }

    @Test
    @DisplayName("tools/list catalogs the read tools; storage_write listed only behind --write")
    public void toolsListRespectsTheWriteGate() {
        final XdMcp.Session locked = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> lockedReply = XdMcpTest.parse(locked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> lockedResult = (Map<String, Object>) lockedReply.get("result");
        final String lockedCatalog = String.valueOf(lockedResult.get("tools"));
        assertTrue(lockedCatalog.contains("storage_query"), lockedCatalog);
        assertFalse(lockedCatalog.contains("storage_write"), "the locked server hides the write tool");
        // MEMORY-MCP: the full-class dump is OFF on the agent surface — the cheap
        // family (memory_labels/search/read) covers the questions; the dump floods.
        assertFalse(lockedCatalog.contains("storage_export"), "storage_export is off");
        final Map<String, Object> exportCall = XdMcpTest.parse(locked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":50,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_export\","
                        + "\"arguments\":{\"class\":\"ShellRecord\"}}}"));
        assertTrue(String.valueOf(exportCall.get("error")).contains("not found")
                        || String.valueOf(exportCall.get("error")).contains("export"),
                "the export call refuses honestly: " + exportCall.get("error"));

        final XdMcp.Session unlocked = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> unlockedReply = XdMcpTest.parse(unlocked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> unlockedResult = (Map<String, Object>) unlockedReply.get("result");
        assertTrue(String.valueOf(unlockedResult.get("tools")).contains("storage_write"),
                "--write lists storage_write");
    }

    @Test
    @DisplayName("tools/call storage_query answers the JSON answer in content[0].text; the trust gate = isError")
    public void queryAndTrustGate() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> reply = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_query\","
                        + "\"arguments\":{\"class\":\"ShellRecord\",\"index\":\"by_label\",\"op\":\"EQUALS\",\"value\":\"alpha\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> content = (List<Map<String, Object>>) result.get("content");
        assertTrue(String.valueOf(content.get(0).get("text")).contains("\"count\":1"),
                String.valueOf(content));

        final Map<String, Object> foreign = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_query\","
                        + "\"arguments\":{\"class\":\"java.lang.String\",\"index\":\"x\",\"op\":\"EQUALS\",\"value\":\"1\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> foreignResult = (Map<String, Object>) foreign.get("result");
        assertEquals(Boolean.TRUE, foreignResult.get("isError"), "the trust refusal = the tool-level error");
        assertTrue(String.valueOf(foreignResult.get("content")).contains("trust gate"),
                "the refusal names the gate");
    }

    @Test
    @DisplayName("storage_write behind --write: update lands (the follow-up query proves); locked = the tool-level refusal")
    public void theGatedWrite() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> write = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"update\",\"class\":\"ShellRecord\",\"id\":1,"
                        + "\"fields\":{\"amount\":99}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> writeResult = (Map<String, Object>) write.get("result");
        assertFalse(Boolean.TRUE.equals(writeResult.get("isError")), String.valueOf(write));

        final Map<String, Object> prove = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_query\","
                        + "\"arguments\":{\"class\":\"ShellRecord\",\"index\":\"by_label\",\"op\":\"EQUALS\",\"value\":\"alpha\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> proveResult = (Map<String, Object>) prove.get("result");
        assertTrue(String.valueOf(proveResult.get("content")).contains("99"),
                "the write is visible to the next query");

        final XdMcp.Session locked = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> refused = XdMcpTest.parse(locked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> refusedResult = (Map<String, Object>) refused.get("result");
        assertEquals(Boolean.TRUE, refusedResult.get("isError"), "the locked write = the tool-level error");
    }

    @Test
    @DisplayName("a notification (no id) answers nothing; a garbage line = the -32700 parse error; an unknown tool = -32601")
    public void theProtocolEdges() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false);
        assertNull(s.process("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"),
                "the notifications are silent");
        final Map<String, Object> parseError = XdMcpTest.parse(s.process("this is not json"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> error = (Map<String, Object>) parseError.get("error");
        assertEquals(-32700L, ((Number) error.get("code")).longValue());
        final Map<String, Object> unknown = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/call\",\"params\":{\"name\":\"no_such_tool\",\"arguments\":{}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> unknownError = (Map<String, Object>) unknown.get("error");
        assertEquals(-32601L, ((Number) unknownError.get("code")).longValue());
    }

    @Test
    @DisplayName("memory_update: finds by slug, appends to the body; the miss refuses honestly; behind --write")
    public void memoryUpdateAppendsBySlugAndRefusesTheMiss() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        s.process("{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_write\","
                + "\"arguments\":{\"slug\":\"mcp-update-probe\","
                + "\"description\":\"the probe\",\"body\":\"the base text\",\"author\":\"qwen\"}}}");

        final Map<String, Object> reply = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_update\","
                        + "\"arguments\":{\"slug\":\"mcp-update-probe\",\"append_body\":\"СДЕЛАНО: the fix landed\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the append answers");
        assertFalse(Boolean.TRUE.equals(result.get("isError")),
                String.valueOf(result.get("content")));

        final Map<String, Object> read = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"slug\":\"mcp-update-probe\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> readResult = (Map<String, Object>) read.get("result");
        final String readText = String.valueOf(((List<?>) readResult.get("content")).get(0));
        assertTrue(readText.contains("the base text"), "the original body preserved");
        assertTrue(readText.contains("СДЕЛАНО: the fix landed"), "the append landed");

        final Map<String, Object> miss = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":13,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_update\","
                        + "\"arguments\":{\"slug\":\"no-such-note\",\"append_body\":\"x\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> missResult = (Map<String, Object>) miss.get("result");
        assertTrue(Boolean.TRUE.equals(missResult.get("isError")), "the miss = the honest isError");
    }

    @Test
    @DisplayName("memory_update behind the lock refuses like storage_write")
    public void memoryUpdateLockedWithoutWrite() {
        final XdMcp.Session locked = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> reply = XdMcpTest.parse(locked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":14,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_update\","
                        + "\"arguments\":{\"slug\":\"x\",\"append_body\":\"y\"}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertTrue(Boolean.TRUE.equals(result.get("isError")), "the locked server refuses memory_update");
    }

    @Test
    @DisplayName("the empty-save guard is class-aware: TaskLink saves by the from/to pair, the pair-less and the slug-less refuse")
    public void emptySaveGuardIsClassAware() throws Exception {
        // THE SEED: TaskLink declared via the direct open (declare-on-first-save —
        // the trust gate needs the class declared before the gated write).
        final IXdFileStorage seedStorage = XdStorageProvider.newOrGetFileStorage("guard-seed-"
                + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = seedStorage.beginTransaction(60_000L);
            final io.github.xdstorage.model.TaskLinkEntry seed =
                    new io.github.xdstorage.model.TaskLinkEntry();
            seed.setFromSlug("task-a");
            seed.setToSlug("task-b");
            seed.setKind(io.github.xdstorage.model.LinkKind.RELATES_TO);
            seed.setToKind(io.github.xdstorage.model.TargetKind.TASK);
            seed.setAuthor("test");
            seedStorage.save(seed, tx);
            seedStorage.commitTransaction(tx);
        } finally {
            seedStorage.shutdown();
        }

        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);

        // (1) THE PAIR-LESS TaskLinkEntry payload refuses — the flat/empty catch still
        // fires, naming the pair the class saves by (the class-aware message).
        final Map<String, Object> pairless = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":20,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"TaskLinkEntry\",\"fields\":{\"note\":\"x\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> pairlessResult = (Map<String, Object>) pairless.get("result");
        assertTrue(Boolean.TRUE.equals(pairlessResult.get("isError")),
                "the pair-less TaskLinkEntry save refuses");
        assertTrue(String.valueOf(((List<?>) pairlessResult.get("content")).get(0)).contains("fromSlug"),
                "the refusal names the fromSlug/toSlug identity");

        // (2) THE LEGITIMATE PAIR save passes the guard (the class-blind guard BLOCKED
        // it — found live when the task-graph projection imported a new edge).
        final Map<String, Object> edge = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":21,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"TaskLinkEntry\",\"fields\":{\"fromSlug\":\"task-a\","
                        + "\"toSlug\":\"task-c\",\"kind\":\"RELATES_TO\",\"toKind\":\"TASK\",\"author\":\"test\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> edgeResult = (Map<String, Object>) edge.get("result");
        assertFalse(Boolean.TRUE.equals(edgeResult.get("isError")),
                "the pair TaskLinkEntry save passes the guard: " + edgeResult.get("content"));

        // (3) THE SHIPPED RULE stands for the documents: the slug-less DocumentEntry refuses.
        final Map<String, Object> slugless = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":22,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"DocumentEntry\","
                        + "\"fields\":{\"description\":\"no slug here\",\"body\":\"x\",\"author\":\"test\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> sluglessResult = (Map<String, Object>) slugless.get("result");
        assertTrue(Boolean.TRUE.equals(sluglessResult.get("isError")),
                "the slug-less MemoryEntry save refuses (the shipped guard)");
    }

    @Test
    @DisplayName("the memory_* read family: the tools always present, the search/read/recent/tasks/links serve over the mount")
    public void memoryReadFamilyServesOverTheMount() throws Exception {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), false);

        // (1) THE FAMILY IS LISTED — the read tools exist WITHOUT --write (the reads
        // are the mount's job; the write stays the gated surface).
        final Map<String, Object> list = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":30,\"method\":\"tools/list\"}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> listResult = (Map<String, Object>) list.get("result");
        final List<?> names = new java.util.ArrayList<String>() {{
            for (final Object t : (List<?>) listResult.get("tools")) {
                add(String.valueOf(((Map<?, ?>) t).get("name")));
            }
        }};
        for (final String expected : new String[] {"memory_labels", "memory_search", "memory_read",
                "memory_recent", "memory_tasks", "memory_links", "memory_by_id_range"}) {
            assertTrue(names.contains(expected), "the tool listed: " + expected + " in " + names);
        }

        // (2) memory_labels = the counts map (the orientation view).
        final Map<String, Object> tags = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":31,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_labels\","
                        + "\"arguments\":{}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> tagsResult = (Map<String, Object>) tags.get("result");
        final String tagsText = String.valueOf(((List<?>) tagsResult.get("content")).get(0));
        assertTrue(tagsText.contains("seed-tag"), "the seeded tag appears with its count: " + tagsText);

        // (3) memory_search by tags → the seeded note found (the shallow form, no body).
        final Map<String, Object> search = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":32,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_search\","
                        + "\"arguments\":{\"tags\":\"seed-tag\"}}}"));
        final String searchText = XdMcpTest.contentText(search);
        assertTrue(searchText.contains("seed-probe"), "the tag search finds the note: " + searchText);

        // (4) memory_search by TEXT over the scoped fields → the hit; and the ZERO-hit
        // answer carries the memory_labels hint (Part 3's recommendation rules).
        final Map<String, Object> textSearch = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":33,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_search\","
                        + "\"arguments\":{\"text\":\"declares\",\"fields\":\"description\",\"limit\":\"10\"}}}"));
        assertTrue(XdMcpTest.contentText(textSearch).contains("seed-probe"),
                "the scoped text search finds the note");
        final Map<String, Object> emptySearch = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":34,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_search\","
                        + "\"arguments\":{\"text\":\"no-such-token-xyz\"}}}"));
        assertTrue(XdMcpTest.contentText(emptySearch).contains("memory_labels"),
                "the zero-hit answer recommends memory_labels: " + XdMcpTest.contentText(emptySearch));

        // (5) memory_read by SLUG and by ID (the direct read — no full export scan).
        final Map<String, Object> bySlug = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":35,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"slug\":\"seed-probe\"}}}"));
        assertTrue(XdMcpTest.contentText(bySlug).contains("the schema seed probe"),
                "the slug read returns the whole record");
        final Map<String, Object> byId = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":36,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"id\":\"" + XdMcpTest.seedNoteId + "\"}}}"));
        assertTrue(XdMcpTest.contentText(byId).contains("seed-probe"),
                "the id read returns the record: " + XdMcpTest.contentText(byId));
        final Map<String, Object> readMiss = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":37,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"slug\":\"no-such-slug\"}}}"));
        assertTrue(XdMcpTest.contentText(readMiss).contains("memory_search"),
                "the read miss recommends memory_search");

        // (6) memory_by_id_range → the id window (the overview without storage_export).
        final Map<String, Object> range = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":38,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_by_id_range\","
                        + "\"arguments\":{\"from_id\":\"1\",\"to_id\":\"" + XdMcpTest.seedNoteId + "\"}}}"));
        assertTrue(XdMcpTest.contentText(range).contains("seed-probe"),
                "the range read covers the seeded note");

        // (7) memory_recent → the newest first.
        final Map<String, Object> recent = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":39,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_recent\","
                        + "\"arguments\":{\"n\":\"3\"}}}"));
        assertTrue(XdMcpTest.contentText(recent).contains("seed-probe"), "the recent view lists the note");
    }

    @Test
    @DisplayName("memory_tasks and memory_links serve the task graph over the mount")
    public void memoryTasksAndLinksServeOverTheMount() throws Exception {
        // THE SEED: the task-graph classes declared via the direct open.
        final IXdFileStorage seedStorage = XdStorageProvider.newOrGetFileStorage("task-seed-"
                + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = seedStorage.beginTransaction(60_000L);
            final io.github.xdstorage.model.TaskEntry task = new io.github.xdstorage.model.TaskEntry();
            task.setProject(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT);
            task.setSlug("task-2.3.0-99-memory-mcp");
            task.setTrain("2.3.0");
            task.setStatus(io.github.xdstorage.model.TaskStatus.OPEN);
            task.setTitle("the memory mcp pin task");
            final io.github.xdstorage.model.TaskParagraphEntry taskBody =
                    new io.github.xdstorage.model.TaskParagraphEntry();
            taskBody.setTitle("body");
            taskBody.setBody("the pin body");
            task.setParagraphs(new ArrayList<>(java.util.Arrays.asList(taskBody)));
            seedStorage.save(task, tx);
            final io.github.xdstorage.model.TaskLinkEntry link =
                    new io.github.xdstorage.model.TaskLinkEntry();
            link.setFromSlug("task-2.3.0-99-memory-mcp");
            link.setToSlug("task-2.3.0-26-mcpgate");
            link.setKind(io.github.xdstorage.model.LinkKind.RELATES_TO);
            link.setToKind(io.github.xdstorage.model.TargetKind.TASK);
            seedStorage.save(link, tx);
            seedStorage.commitTransaction(tx);
        } finally {
            seedStorage.shutdown();
        }

        final XdMcp.Session s = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> tasks = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":40,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_tasks\","
                        + "\"arguments\":{\"train\":\"2.3.0\"}}}"));
        assertTrue(XdMcpTest.contentText(tasks).contains("task-2.3.0-99-memory-mcp"),
                "the tasks view lists the seeded task: " + XdMcpTest.contentText(tasks));
        final Map<String, Object> links = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":41,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_links\","
                        + "\"arguments\":{\"slug\":\"task-2.3.0-99-memory-mcp\",\"dir\":\"from\"}}}"));
        assertTrue(XdMcpTest.contentText(links).contains("task-2.3.0-26-mcpgate"),
                "the links view lists the seeded edge: " + XdMcpTest.contentText(links));
    }

    @Test
    @DisplayName("storage_write accepts the fields as a JSON STRING (the llama-ui client shape) — the honest error only for the genuinely empty")
    public void storageWriteAcceptsStringEncodedFields() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        // THE INCIDENT SHAPE (2026-12-15, 100/100 failures in the architect session):
        // the client sends the fields as a STRING-encoded JSON object — the server
        // must parse it, not substitute the empty map (the guard then refused
        // «needs the fields wrapper» 100 times and the agent concluded the tool was
        // broken). The call is BUILT as a map and serialized — the fields value is a
        // Java String holding the JSON, exactly the wire shape that failed.
        final java.util.Map<String, Object> fieldsString = new java.util.HashMap<>();
        fieldsString.put("slug", "string-fields-probe");
        fieldsString.put("description", "the string-encoded save");
        fieldsString.put("author", "test");
        final java.util.Map<String, Object> args = new java.util.HashMap<>();
        args.put("op", "save");
        args.put("class", "DocumentEntry");
        args.put("fields", XdAgentStore.toJson(fieldsString));
        final java.util.Map<String, Object> params = new java.util.HashMap<>();
        params.put("name", "storage_write");
        params.put("arguments", args);
        final java.util.Map<String, Object> call = new LinkedHashMap<>();
        call.put("jsonrpc", "2.0");
        call.put("id", 60);
        call.put("method", "tools/call");
        call.put("params", params);
        final Map<String, Object> reply = XdMcpTest.parse(s.process(XdAgentStore.toJson(call)));
        final Map<String, Object> result = XdMcpTest.resultOf(reply);
        assertFalse(Boolean.TRUE.equals(result.get("isError")),
                "the string-encoded fields save: " + result.get("content"));

        // the genuinely-empty fields still refuse with the honest guidance
        final java.util.Map<String, Object> emptyArgs = new java.util.HashMap<>();
        emptyArgs.put("op", "save");
        emptyArgs.put("class", "MemoryEntry");
        emptyArgs.put("fields", "");
        final java.util.Map<String, Object> emptyParams = new java.util.HashMap<>();
        emptyParams.put("name", "storage_write");
        emptyParams.put("arguments", emptyArgs);
        final java.util.Map<String, Object> emptyCall = new LinkedHashMap<>();
        emptyCall.put("jsonrpc", "2.0");
        emptyCall.put("id", 61);
        emptyCall.put("method", "tools/call");
        emptyCall.put("params", emptyParams);
        final Map<String, Object> emptyReply = XdMcpTest.parse(s.process(XdAgentStore.toJson(emptyCall)));
        final Map<String, Object> emptyResult = XdMcpTest.resultOf(emptyReply);
        assertTrue(Boolean.TRUE.equals(emptyResult.get("isError")),
                "the genuinely-empty fields still refuse");
    }

    @Test
    @DisplayName("in the proxy mode the memory reads relay to the seat-holder — the FRESH reads despite the stale mount")
    public void proxyModeMemoryReadsRelayToTheSeatHolder() throws Exception {
        // THE TOPOLOGY (the live production shape): the sidecar = the seat-holder on
        // the SAME db the MCP child mounts read-only. The MCP child opens FIRST (the
        // stale snapshot), THEN the fresh note arrives through the seat-holder's gated
        // /write, THEN the MCP memory_read RELAYS to the seat-holder and sees it.
        final XdSidecar.Serving sidecar = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        final int seatPort = sidecar.server.getAddress().getPort();
        try {
            // (a) THE MCP CHILD FIRST: the stale mount + the relay wired to the seat-holder.
            final XdMcp.Session s = new XdMcp.Session(db.toString(), false,
                    "http://127.0.0.1:" + seatPort + "/write");

            // (b) THE FRESH WRITE through the seat-holder (the true relay path): the
            // KB doc-write verb (the body = paragraphs[0] server-side).
            final java.util.Map<String, Object> writePayload = new java.util.LinkedHashMap<>();
            writePayload.put("slug", "fresh-after-mount-open");
            writePayload.put("description", "written through the seat after the mount opened");
            writePayload.put("body", "the fresh body");
            writePayload.put("author", "test");
            writePayload.put("labels", "fresh-tag");
            final java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL("http://127.0.0.1:" + seatPort + "/document").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.getOutputStream().write(XdAgentStore.toJson(writePayload).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            final String writeAnswer = new java.io.BufferedReader(
                    new java.io.InputStreamReader(conn.getInputStream(),
                            java.nio.charset.StandardCharsets.UTF_8)).readLine();
            assertTrue(writeAnswer.contains("\"ok\":true"), "the seat write lands: " + writeAnswer);

            // (c) THE MCP memory_read RELAYS → the fresh note FOUND (the stale mount
            // alone would answer «not found»).
            final Map<String, Object> read = XdMcpTest.parse(s.process(
                    "{\"jsonrpc\":\"2.0\",\"id\":70,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                            + "\"arguments\":{\"slug\":\"fresh-after-mount-open\"}}}"));
            final Map<String, Object> result = XdMcpTest.resultOf(read);
            assertFalse(Boolean.TRUE.equals(result.get("isError")),
                    "the relayed read finds the fresh note: " + result.get("content"));
            assertTrue(String.valueOf(((List<?>) result.get("content")).get(0))
                    .contains("the fresh body"), "the relayed read returns the fresh record");
        } finally {
            sidecar.server.stop(0);
            sidecar.storage.shutdown();
        }
    }

    private static String contentText(final Map<String, Object> reply) {
        return String.valueOf(((List<?>) XdMcpTest.resultOf(reply).get("content")).get(0));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resultOf(final Map<String, Object> reply) {
        return (Map<String, Object>) reply.get("result");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(final String line) {
        assertNotNull(line, "the reply line must exist");
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
    }
}
