package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.ShellRecord;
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

    @BeforeEach
    public void fill() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mcp-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new ShellRecord(1L, "alpha", 10L), tx);
            storage.save(new ShellRecord(2L, "beta", 20L), tx);
            // THE SCHEMA SEED: MemoryEntry declared for the memory_update tests
            // (declare-on-first-save — the direct open = the seed between the gates)
            final io.github.xdstorage.entities.MemoryEntry probe =
                    new io.github.xdstorage.entities.MemoryEntry();
            probe.setSlug("seed-probe");
            probe.setDescription("declares MemoryEntry for the tests");
            probe.setBody("the schema seed probe");
            probe.setAuthor("test");
            storage.save(probe, tx);
            storage.commitTransaction(tx);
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
        s.process("{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                + "\"arguments\":{\"op\":\"save\",\"class\":\"MemoryEntry\",\"fields\":{\"slug\":\"mcp-update-probe\","
                + "\"description\":\"the probe\",\"body\":\"the base text\",\"author\":\"qwen\"}}}}");

        final Map<String, Object> reply = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_update\","
                        + "\"arguments\":{\"slug\":\"mcp-update-probe\",\"append_body\":\"СДЕЛАНО: the fix landed\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the append answers");
        assertFalse(Boolean.TRUE.equals(result.get("isError")),
                String.valueOf(result.get("content")));

        final Map<String, Object> read = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_query\","
                        + "\"arguments\":{\"class\":\"MemoryEntry\",\"index\":\"by_slug\",\"op\":\"EQUALS\","
                        + "\"value\":\"mcp-update-probe\"}}}"));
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
            final io.github.xdstorage.entities.TaskLink seed = new io.github.xdstorage.entities.TaskLink();
            seed.setFromSlug("task-a");
            seed.setToSlug("task-b");
            seed.setKind(io.github.xdstorage.entities.LinkKind.RELATES_TO);
            seed.setToKind(io.github.xdstorage.entities.TargetKind.TASK);
            seed.setAuthor("test");
            seedStorage.save(seed, tx);
            seedStorage.commitTransaction(tx);
        } finally {
            seedStorage.shutdown();
        }

        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);

        // (1) THE PAIR-LESS TaskLink payload refuses — the flat/empty catch still
        // fires, naming the pair the class saves by (the class-aware message).
        final Map<String, Object> pairless = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":20,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"TaskLink\",\"fields\":{\"note\":\"x\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> pairlessResult = (Map<String, Object>) pairless.get("result");
        assertTrue(Boolean.TRUE.equals(pairlessResult.get("isError")),
                "the pair-less TaskLink save refuses");
        assertTrue(String.valueOf(((List<?>) pairlessResult.get("content")).get(0)).contains("fromSlug"),
                "the refusal names the fromSlug/toSlug identity");

        // (2) THE LEGITIMATE PAIR save passes the guard (the class-blind guard BLOCKED
        // it — found live when the task-graph projection imported a new edge).
        final Map<String, Object> edge = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":21,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"TaskLink\",\"fields\":{\"fromSlug\":\"task-a\","
                        + "\"toSlug\":\"task-c\",\"kind\":\"RELATES_TO\",\"toKind\":\"TASK\",\"author\":\"test\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> edgeResult = (Map<String, Object>) edge.get("result");
        assertFalse(Boolean.TRUE.equals(edgeResult.get("isError")),
                "the pair TaskLink save passes the guard: " + edgeResult.get("content"));

        // (3) THE SHIPPED RULE stands for the notes: the slug-less MemoryEntry refuses.
        final Map<String, Object> slugless = XdMcpTest.parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":22,\"method\":\"tools/call\",\"params\":{\"name\":\"storage_write\","
                        + "\"arguments\":{\"op\":\"save\",\"class\":\"MemoryEntry\","
                        + "\"fields\":{\"description\":\"no slug here\",\"body\":\"x\",\"author\":\"test\"}}}}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> sluglessResult = (Map<String, Object>) slugless.get("result");
        assertTrue(Boolean.TRUE.equals(sluglessResult.get("isError")),
                "the slug-less MemoryEntry save refuses (the shipped guard)");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(final String line) {
        assertNotNull(line, "the reply line must exist");
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
    }
}
