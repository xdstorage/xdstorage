package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.TaskStatus;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 60-KBMCP: the KB model MCP pins — the memory_* family retargeted to the KB
 * domain model + the new ergonomic verbs. THE CONTRACT (one JSON-RPC 2.0 message
 * per line, the XdMcp.Session harness):
 *
 * <ol>
 * <li>memory_write creates the document in the common project (the body =
 * paragraphs[0]) and memory_read hydrates the paragraphs (THE DEEP READ — the
 * body rides the answer);</li>
 * <li>memory_update appends to the last paragraph and adds the labels;</li>
 * <li>memory_link_add saves the edge and memory_links dir=to answers THE
 * BACKLINKS;</li>
 * <li>memory_acceptance add + toggle drive the task's checklist (the cascade
 * update);</li>
 * <li>the LOCKED server hides the new write tools (the gate is uniform).</li>
 * </ol>
 */
@DisplayName("60-KBMCP: memory_* retarget + the KB verbs over MCP stdio")
public class XdKbMcpPinTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        // THE SCHEMA SEED: the model classes declare on the first save (the direct
        // open between the gates); the task = the acceptance target
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "kbmcp-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("task-kbmcp-target");
            task.setTitle("The KB MCP pin target");
            task.setStatus(TaskStatus.OPEN);
            storage.save(task, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    private static Map<String, Object> call(final XdMcp.Session s, final int id, final String tool,
            final String argumentsJson) {
        final String line = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + argumentsJson + "}}";
        return parse(s.process(line));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> answerOf(final Map<String, Object> reply) {
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the result present: " + reply);
        final java.util.List<Object> content = (java.util.List<Object>) result.get("content");
        assertNotNull(content, "the content present");
        final Map<String, Object> first = (Map<String, Object>) content.get(0);
        final String text = String.valueOf(first.get("text"));
        try {
            return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(text);
        } catch (final Exception failure) {
            throw new IllegalStateException("the tool answer is not JSON: " + text, failure);
        }
    }

    private static Map<String, Object> parse(final String line) {
        try {
            return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
        } catch (final Exception failure) {
            throw new IllegalStateException("the reply is not JSON: " + line, failure);
        }
    }

    @Test
    @DisplayName("write → deep read (the paragraphs ride) → update → backlinks → acceptance")
    public void theFullKbVerbCycle() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);

        // 1. memory_write creates the document
        final Map<String, Object> written = answerOf(call(s, 10, "memory_write",
                "{\"slug\":\"kbmcp-note\",\"description\":\"the KB verb pin\",\"body\":\"the pin body"
                        + " mentions gravitation once\",\"tags\":\"kbmcp,pin\",\"author\":\"zcode-main\"}"));
        assertEquals(Boolean.TRUE, written.get("ok"), String.valueOf(written));
        assertEquals(1L, ((Number) written.get("paragraphs")).longValue(), String.valueOf(written));

        // 2. memory_read hydrates THE PARAGRAPHS (the deep read)
        final Map<String, Object> read = answerOf(call(s, 11, "memory_read",
                "{\"slug\":\"kbmcp-note\"}"));
        assertEquals(Boolean.TRUE, read.get("found"), String.valueOf(read));
        @SuppressWarnings("unchecked")
        final Map<String, Object> record = (Map<String, Object>) read.get("record");
        assertEquals("kbmcp-note", record.get("slug"));
        assertEquals("the KB verb pin", record.get("description"));
        @SuppressWarnings("unchecked")
        final java.util.List<Object> paragraphs = (java.util.List<Object>) record.get("paragraphs");
        assertEquals(1, paragraphs.size(), "the paragraphs hydrated: " + record);
        @SuppressWarnings("unchecked")
        final Map<String, Object> paragraph = (Map<String, Object>) paragraphs.get(0);
        assertTrue(String.valueOf(paragraph.get("body")).contains("gravitation"),
                "the body rides the deep read: " + paragraph);

        // 3. memory_update appends to the last paragraph + adds the label
        final Map<String, Object> updated = answerOf(call(s, 12, "memory_update",
                "{\"slug\":\"kbmcp-note\",\"append_body\":\"the appended tail\","
                        + "\"add_labels\":\"appended\"}"));
        assertEquals(Boolean.TRUE, updated.get("ok"), String.valueOf(updated));
        final Map<String, Object> reread = answerOf(call(s, 13, "memory_read",
                "{\"slug\":\"kbmcp-note\"}"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> rerecord = (Map<String, Object>) reread.get("record");
        @SuppressWarnings("unchecked")
        final java.util.List<Object> repargraphs = (java.util.List<Object>) rerecord.get("paragraphs");
        final String rereBody = String.valueOf(((Map<String, Object>) repargraphs.get(0)).get("body"));
        assertTrue(rereBody.contains("the appended tail"), "the append landed: " + rereBody);
        assertTrue(String.valueOf(rerecord.get("labels")).contains("appended"),
                "the label added: " + rerecord.get("labels"));

        // 4. memory_link_add → the backlink via memory_links dir=to
        final Map<String, Object> linked = answerOf(call(s, 14, "memory_link_add",
                "{\"from\":\"kbmcp-note\",\"to\":\"task-kbmcp-target\",\"to_kind\":\"TASK\","
                        + "\"kind\":\"IMPLEMENTS\",\"note\":\"the KB pin implements the target\"}"));
        assertEquals(Boolean.TRUE, linked.get("ok"), String.valueOf(linked));
        assertEquals("TASK", linked.get("to_kind"));
        final Map<String, Object> backlinks = answerOf(call(s, 15, "memory_links",
                "{\"slug\":\"task-kbmcp-target\",\"dir\":\"to\"}"));
        assertEquals(1L, ((Number) backlinks.get("count")).longValue(),
                "the backlink visible: " + backlinks);

        // 5. memory_acceptance add + toggle
        final Map<String, Object> added = answerOf(call(s, 16, "memory_acceptance",
                "{\"op\":\"add\",\"slug\":\"task-kbmcp-target\",\"criteria\":\"the pins stay green\"}"));
        assertEquals(Boolean.TRUE, added.get("ok"), String.valueOf(added));
        final Map<String, Object> toggled = answerOf(call(s, 17, "memory_acceptance",
                "{\"op\":\"toggle\",\"slug\":\"task-kbmcp-target\",\"index\":0,\"done\":true}"));
        assertEquals(Boolean.TRUE, toggled.get("ok"), String.valueOf(toggled));
        @SuppressWarnings("unchecked")
        final java.util.List<Object> acceptances = (java.util.List<Object>) toggled.get("acceptances");
        @SuppressWarnings("unchecked")
        final Map<String, Object> first = (Map<String, Object>) acceptances.get(0);
        assertEquals(Boolean.TRUE, first.get("done"), "the toggle survived: " + first);
    }

    @Test
    @DisplayName("the locked server hides the KB write tools; the retarget reads answer")
    public void theGateCoversTheNewVerbs() {
        final XdMcp.Session locked = new XdMcp.Session(db.toString(), false);
        final Map<String, Object> catalog = parse(locked.process(
                "{\"jsonrpc\":\"2.0\",\"id\":20,\"method\":\"tools/list\"}"));
        final String tools = String.valueOf(catalog.get("result"));
        assertFalse(tools.contains("memory_write"), "the locked hides memory_write");
        assertFalse(tools.contains("memory_link_add"), "the locked hides memory_link_add");
        assertFalse(tools.contains("memory_acceptance"), "the locked hides memory_acceptance");
        assertTrue(tools.contains("memory_read"), "the reads stay");

        // the retarget smoke: the reads serve the KB model (the fresh base declares it)
        final XdMcp.Session unlocked = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> miss = answerOf(call(unlocked, 21, "memory_read",
                "{\"slug\":\"no-such-note\"}"));
        assertEquals(Boolean.FALSE, miss.get("found"), String.valueOf(miss));
        assertNotNull(miss.get("hint"), "the miss carries the routing hint");
    }
}
