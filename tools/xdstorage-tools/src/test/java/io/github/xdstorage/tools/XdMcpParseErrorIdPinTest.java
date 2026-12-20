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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCPPROTO (docs/tasks/2.3.0/75), the stdio edge met in the field: the -32700 answer to a line
 * that is not JSON carried the id as the STRING "null". A client matches answers to requests by
 * id, found no request with that id, dropped the answer - and waited out its timeout for a
 * request the server had refused in a millisecond. JSON-RPC 2.0 §5 asks for the JSON null here.
 * Pinned on the wire text and on the parsed reply: the parse-error answers carry the JSON null,
 * the answers to a readable request echo its id as it came, number or string.
 */
@DisplayName("MCPPROTO: the parse-error answer carries the JSON-null id, a readable id is echoed as it came")
public class XdMcpParseErrorIdPinTest {

    @TempDir
    Path folder;

    private Path db;

    private XdMcp.Session s;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mcp-error-id-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT, tx);
            storage.save(new io.github.xdstorage.entities.ShellRecord(1L, "alpha", 10L), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        s = new XdMcp.Session(db.toString(), false);
    }

    @Test
    @DisplayName("a line that is not JSON: the answer's id is the JSON null, on the wire and after the parse")
    public void aGarbageLineAnswersWithTheJsonNullId() {
        final String reply = s.process("this is not json");
        assertTrue(reply.contains("\"id\":null"), "the JSON null on the wire: " + reply);
        assertFalse(reply.contains("\"id\":\"null\""), "not the string: " + reply);
        assertParseErrorWithNoId(reply);
    }

    @Test
    @DisplayName("a JSON line that is not an object (an array, a string, a number): the JSON-null id")
    public void aNonObjectLineAnswersWithTheJsonNullId() {
        for (final String line : new String[] {"[1,2]", "\"text\"", "42", "null"}) {
            final String reply = s.process(line);
            assertTrue(reply.contains("\"id\":null"), line + " -> " + reply);
            assertParseErrorWithNoId(reply);
        }
    }

    @Test
    @DisplayName("a broken line that shows an id: still the JSON-null id - the id of an unparsable line cannot be trusted")
    public void aTruncatedLineAnswersWithTheJsonNullId() {
        final String reply = s.process("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":");
        assertTrue(reply.contains("\"id\":null"), reply);
        assertFalse(reply.contains("\"id\":7"), "no id is read off a broken document: " + reply);
        assertParseErrorWithNoId(reply);
    }

    @Test
    @DisplayName("a readable request with an unknown method: its id comes back as it came, a number or a string")
    public void aReadableIdIsEchoedAsItCame() {
        final Map<String, Object> byNumber = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"no/such_method\"}"));
        assertEquals(9L, ((Number) byNumber.get("id")).longValue());
        assertEquals(-32601L, ((Number) ((Map<?, ?>) byNumber.get("error")).get("code")).longValue());

        final Map<String, Object> byString = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":\"call-42\",\"method\":\"no/such_method\"}"));
        assertEquals("call-42", byString.get("id"));
    }

    private static void assertParseErrorWithNoId(final String reply) {
        final Map<String, Object> parsed = parse(reply);
        assertTrue(parsed.containsKey("id"), "the id member is there: " + reply);
        assertNull(parsed.get("id"), "and it is null, not a string: " + reply);
        assertEquals(-32700L, ((Number) ((Map<?, ?>) parsed.get("error")).get("code")).longValue());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(final String line) {
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
    }
}
