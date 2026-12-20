package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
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

/**
 * MCPPROTO (docs/tasks/2.3.0/75), the stdio edge met in the field: a client's encoder writes a
 * form feed inside a note body as the two-character escape \f (RFC 8259 §7). The house parser
 * refused it, the message died as the -32700 parse error, and that answer names no request - to
 * the client the request simply never came back. A load of 219 notes over stdio stood still on
 * the one note carrying a U+000C. Pinned at the session: the request reaches the tool, the
 * document is written, and the next read returns the body whole.
 */
@DisplayName("MCPPROTO: the RFC 8259 escapes \\b and \\f in a request line reach the session")
public class XdMcpEscapesPinTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mcp-escapes-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // the schema seed (the declare-on-first-save contract): the documents' parent and
            // one document, so the gated write passes the trust gate
            storage.save(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT, tx);
            final io.github.xdstorage.model.DocumentEntry probe = new io.github.xdstorage.model.DocumentEntry();
            probe.setProject(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT);
            probe.setSlug("seed-probe");
            probe.setDescription("declares DocumentEntry for the test");
            probe.setTitle("seed-probe");
            probe.setAuthor("test");
            storage.save(probe, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("memory_write whose body carries \\f and \\b: the answer names the request, the document reads back whole")
    public void aBodyWithTheShortEscapesIsWrittenAndReadBack() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final String write = s.process("{\"jsonrpc\":\"2.0\",\"id\":91,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"memory_write\",\"arguments\":{\"slug\":\"flipbook-order\","
                + "\"description\":\"the probe\",\"body\":\"before\\fafter\\bback\",\"author\":\"test\"}}}");

        final Map<String, Object> reply = parse(write);
        assertEquals(91L, ((Number) reply.get("id")).longValue(),
                "the answer names the request, not a parse error: " + write);
        final Map<String, Object> result = resultOf(reply);
        assertNotNull(result, write);
        assertFalse(Boolean.TRUE.equals(result.get("isError")), String.valueOf(result.get("content")));

        final Map<String, Object> read = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":92,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"slug\":\"flipbook-order\"}}}"));
        final String text = textOf(read);
        @SuppressWarnings("unchecked")
        final Map<String, Object> inner = (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(text);
        @SuppressWarnings("unchecked")
        final Map<String, Object> record = (Map<String, Object>) inner.get("record");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> paragraphs = (List<Map<String, Object>>) record.get("paragraphs");
        assertEquals("before\fafter\bback", paragraphs.get(0).get("body"), text);
    }

    @Test
    @DisplayName("memory_write whose description carries \\f: the description lands whole")
    public void aDescriptionWithTheShortEscapeIsWritten() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final String write = s.process("{\"jsonrpc\":\"2.0\",\"id\":93,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"memory_write\",\"arguments\":{\"slug\":\"escaped-label\","
                + "\"description\":\"top\\fbottom\",\"body\":\"the body\",\"author\":\"test\"}}}");

        final Map<String, Object> reply = parse(write);
        assertEquals(93L, ((Number) reply.get("id")).longValue(), write);
        final Map<String, Object> read = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":94,\"method\":\"tools/call\",\"params\":{\"name\":\"memory_read\","
                        + "\"arguments\":{\"slug\":\"escaped-label\"}}}"));
        final String text = textOf(read);
        @SuppressWarnings("unchecked")
        final Map<String, Object> inner = (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(text);
        assertEquals("top\fbottom", ((Map<?, ?>) inner.get("record")).get("description"), text);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resultOf(final Map<String, Object> reply) {
        return (Map<String, Object>) reply.get("result");
    }

    /** The tool's own JSON, the text of the answer's first content item. */
    private static String textOf(final Map<String, Object> reply) {
        final List<?> content = (List<?>) resultOf(reply).get("content");
        return String.valueOf(((Map<?, ?>) content.get(0)).get("text"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(final String line) {
        assertNotNull(line, "the reply line must exist");
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
    }
}
