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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE SCHEMA-DRIFT PIN (the collab task api-schema-drift-pin, 2026-12-30): the tool
 * schema must always be a SUPERSET of the keys its handler actually reads. THE
 * INCIDENT that pinned this: docWrite learned type/title (QWENFIXES #2) but the
 * memory_write declaration in XdMcp never carried them, so the strict MCP clients
 * sliced the parameters off before the handler ever saw them — the fix was committed
 * as 16e59897 and then silently LOST at the merge e4442218. A merge that drops a
 * parameter again fails here at test time, not at the base time.
 *
 * <p>Three layers, each independently red on the lost-fix shape:</p>
 * <ol>
 * <li>THE SOURCE SCAN: the contract keys of every gated write tool are extracted
 * from the live sources (the dispatch case block + the handler method body) and
 * compared against the schema a real client sees over initialize → tools/list;</li>
 * <li>THE COVERAGE GUARD: every tool whose case block carries the lock guard must
 * have a table row — a new write tool without a row is a red, not a silent skip;</li>
 * <li>THE BEHAVIORAL PROOF: type/title ride a real memory_write → memory_read
 * cycle, and an unknown type refuses loudly naming the valid values.</li>
 * </ol>
 */
@DisplayName("the schema-drift pin: the declared tool schema ⊇ the handler's read keys")
public class XdMcpSchemaDriftPinTest {

    /** The operator-key exemption: the explicit-id contract (the sparse id spaces,
     * the operator-chosen ids) stays the REST /write hatch — the MCP schemas
     * deliberately hide it, because the hand-picked agent ids are the KB collision
     * wounds' root (the Hi-Lo vs the journal-era id incident, 2026-12-28). A future
     * handler key that is not meant for the agents joins this map WITH the reason,
     * never a silent skip. */
    private static final Map<String, Set<String>> OPERATOR_KEYS = Map.of(
            "memory_write", Set.of("id"),
            "memory_task_add", Set.of("id"));

    /** The tool → the handler method carrying the argument reads; null = the keys
     * live in the dispatch case block only (the positional-extraction tools). */
    private static final Map<String, String> HANDLERS = new LinkedHashMap<>();

    static {
        HANDLERS.put("storage_write", null);
        HANDLERS.put("memory_write_batch", null);
        HANDLERS.put("memory_update", null);
        HANDLERS.put("memory_write", "docWrite");
        HANDLERS.put("memory_link_add", "linkAdd");
        HANDLERS.put("memory_task_add", "taskAdd");
        HANDLERS.put("memory_task_update", "taskUpdate");
        HANDLERS.put("memory_acceptance", "acceptance");
        HANDLERS.put("interop_log_write", "interopLogWrite");
        HANDLERS.put("interop_memory_write", "interopMemoryWrite");
    }

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        // the schema seed: the model classes declare on the first save (the direct
        // open between the gates), the session opens after the seed shuts down
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "schemadrift-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("every gated write tool declares at least what its handler reads")
    public void theSchemaSupersetPin() throws Exception {
        final String mcpSource = readMainSource("XdMcp.java");
        final String kbOpsSource = readMainSource("XdKbOps.java");
        // both sides read from the SOURCE: the compiled classes lag the working tree
        // and would mask exactly the drift this pin hunts (the red-before caught the
        // first draft reading the declared side through the compiled Session)
        final Map<String, Set<String>> declared = declaredSchemasFromSource(mcpSource);
        final Map<String, Set<String>> contract = new LinkedHashMap<>();
        for (final Map.Entry<String, String> row : HANDLERS.entrySet()) {
            final Set<String> keys = new LinkedHashSet<>(caseBlockKeys(mcpSource, row.getKey()));
            if (row.getValue() != null) {
                keys.addAll(methodBodyKeys(kbOpsSource, row.getValue()));
            }
            assertFalse(keys.isEmpty(), "the contract scan found no keys for " + row.getKey()
                    + " — the scan anchor drifted, fix the table before trusting the green");
            contract.put(row.getKey(), keys);
        }
        for (final Map.Entry<String, Set<String>> row : contract.entrySet()) {
            final Set<String> schema = declared.get(row.getKey());
            assertNotNull(schema, "the write tool " + row.getKey()
                    + " carries no schema in tools/list — the declaration is gone");
            final Set<String> missing = new TreeSet<>(row.getValue());
            missing.removeAll(schema);
            missing.removeAll(OPERATOR_KEYS.getOrDefault(row.getKey(), Set.of()));
            assertTrue(missing.isEmpty(), "THE SCHEMA DRIFT on " + row.getKey()
                    + ": the handler reads " + missing
                    + " but the declared schema carries only " + schema
                    + " — the strict MCP clients slice the undeclared parameters off"
                    + " (the 16e59897 lost-at-e4442218 failure mode; see this pin's javadoc)");
        }
    }

    @Test
    @DisplayName("every lock-guarded write tool has a drift-table row")
    public void theCoverageGuard() throws Exception {
        final String mcpSource = readMainSource("XdMcp.java");
        final Set<String> guarded = new TreeSet<>();
        final Matcher cases = Pattern.compile("case \"([a-z_]+)\"").matcher(mcpSource);
        while (cases.find()) {
            final String name = cases.group(1);
            final int next = nextCaseIndex(mcpSource, cases.end());
            if (mcpSource.substring(cases.start(), next).contains("is locked — the server must")) {
                guarded.add(name);
            }
        }
        assertEquals(new TreeSet<>(HANDLERS.keySet()), guarded,
                "the lock-guarded write tools and the drift table diverged — a new write"
                        + " tool needs its table row (the tool → the handler anchor), not a silent skip");
    }

    @Test
    @DisplayName("the restored type/title ride the real write → read cycle; the unknown type refuses loudly")
    public void theRestoredParamsReachTheHandler() {
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> written = answerOf(call(s, 10, "memory_write",
                "{\"slug\":\"schema-drift-pin\",\"description\":\"the restored params\","
                        + "\"body\":\"the pin body\",\"type\":\"GUIDE\",\"title\":\"The Drift Pin Guide\","
                        + "\"author\":\"zcode-partner\"}"));
        assertEquals(Boolean.TRUE, written.get("ok"), String.valueOf(written));
        final Map<String, Object> read = answerOf(call(s, 11, "memory_read",
                "{\"slug\":\"schema-drift-pin\"}"));
        assertEquals(Boolean.TRUE, read.get("found"), String.valueOf(read));
        @SuppressWarnings("unchecked")
        final Map<String, Object> record = (Map<String, Object>) read.get("record");
        assertEquals("GUIDE", record.get("type"), "the type rode the write: " + record);
        assertEquals("The Drift Pin Guide", record.get("title"), "the title rode the write: " + record);

        // the honest refusal: an unknown type names the valid values, never a silent NOTE
        final Map<String, Object> refusedReply = call(s, 12, "memory_write",
                "{\"slug\":\"schema-drift-bad\",\"type\":\"NOT_A_TYPE\"}");
        final Map<String, Object> refusedResult = (Map<String, Object>) refusedReply.get("result");
        assertNotNull(refusedResult, "the refusal rides the result: " + refusedReply);
        assertEquals(Boolean.TRUE, refusedResult.get("isError"), "the refusal is the tool-level"
                + " error: " + refusedResult);
        @SuppressWarnings("unchecked")
        final List<Object> refusalContent = (List<Object>) refusedResult.get("content");
        final String refusal = String.valueOf(
                ((Map<String, Object>) refusalContent.get(0)).get("text"));
        assertTrue(refusal.contains("unknown DocumentType"), "the refusal names the cause: " + refusal);
        assertTrue(refusal.contains("GUIDE"), "the refusal lists the valid values: " + refusal);
    }

    // ── the scan machinery ────────────────────────────────────────────────────────────────

    /** The contract keys visible in the dispatch case block: the require(...) pulls
     * and every map read (get / getOrDefault) — the positional-extraction tools
     * carry their whole contract here. */
    private static Set<String> caseBlockKeys(final String source, final String tool) {
        final Matcher start = Pattern.compile("case \"" + Pattern.quote(tool) + "\"").matcher(source);
        if (!start.find()) {
            throw new IllegalStateException("no dispatch case for " + tool + " — the table row is stale");
        }
        final String block = source.substring(start.start(), nextCaseIndex(source, start.end()));
        return extractKeys(block);
    }

    /** The contract keys inside the handler method body (the brace-counted slice). */
    private static Set<String> methodBodyKeys(final String source, final String method) {
        final Matcher signature = Pattern.compile("static Map<String, Object> " + method + "\\(")
                .matcher(source);
        if (!signature.find()) {
            throw new IllegalStateException("no handler method " + method + " — the table row is stale");
        }
        final int open = source.indexOf('{', signature.end());
        int depth = 0;
        int close = -1;
        for (int i = open; i < source.length(); i++) {
            if (source.charAt(i) == '{') {
                depth++;
            } else if (source.charAt(i) == '}') {
                depth--;
                if (depth == 0) {
                    close = i;
                    break;
                }
            }
        }
        assertTrue(close > open, "the unbalanced body of " + method);
        return extractKeys(source.substring(open, close));
    }

    /** get / getOrDefault string-literal keys plus the require(...) pulls. */
    private static Set<String> extractKeys(final String body) {
        final Set<String> keys = new LinkedHashSet<>();
        final Matcher reads = Pattern.compile("\\w+\\.get(?:OrDefault)?\\(\"([A-Za-z_]+)\"")
                .matcher(body);
        while (reads.find()) {
            keys.add(reads.group(1));
        }
        final Matcher requires = Pattern.compile("require\\(\\s*\\w+,\\s*\"([A-Za-z_]+)\"\\s*\\)")
                .matcher(body);
        while (requires.find()) {
            keys.add(requires.group(1));
        }
        return keys;
    }

    private static int nextCaseIndex(final String source, final int from) {
        final Matcher next = Pattern.compile("case \"|default:").matcher(source);
        return next.find(from) ? next.start() : source.length();
    }

    /** The declared schemas parsed straight from the tools.add(tool(...)) source —
     * the first new String[] {...} of a declaration = the parameter list (the same
     * array the tool factory turns into the inputSchema properties). */
    private static Map<String, Set<String>> declaredSchemasFromSource(final String mcpSource) {
        final Map<String, Set<String>> schemas = new LinkedHashMap<>();
        final Matcher declarations = Pattern.compile(
                        "tools\\.add\\(tool\\(\"([a-z_]+)\"(.*?)\\)\\);", Pattern.DOTALL)
                .matcher(mcpSource);
        while (declarations.find()) {
            final String name = declarations.group(1);
            final Set<String> params = new LinkedHashSet<>();
            final Matcher arrays = Pattern.compile("new String\\[\\]\\s*\\{([^}]*)\\}")
                    .matcher(declarations.group(2));
            // the parameter-less tools carry no array at all — the factory emits the
            // empty-object inputSchema for them (the storage_api_map family)
            if (arrays.find()) {
                for (final String part : arrays.group(1).split(",")) {
                    final String trimmed = part.trim().replace("\"", "");
                    if (!trimmed.isEmpty()) {
                        params.add(trimmed);
                    }
                }
            }
            schemas.put(name, params);
        }
        assertFalse(schemas.isEmpty(), "no tool declarations parsed from XdMcp — the anchor drifted");
        return schemas;
    }

    /** The main source next to the test module: the surefire working directory is
     * the module base, the walk-up covers the invocations from the other depths. */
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
                + Path.of("").toAbsolutePath() + " — the pin scans the live sources, not copies");
    }

    // ── the session harness (the XdKbMcpPinTest conventions) ──────────────────────────────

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
        final List<Object> content = (List<Object>) result.get("content");
        assertNotNull(content, "the content present");
        final String text = String.valueOf(((Map<String, Object>) content.get(0)).get("text"));
        try {
            return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(text);
        } catch (final Exception failure) {
            throw new IllegalStateException("the tool answer is not JSON: " + text, failure);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(final String line) {
        try {
            return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
        } catch (final Exception failure) {
            throw new IllegalStateException("the reply is not JSON: " + line, failure);
        }
    }
}
