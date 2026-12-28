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
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE ONE-CALL ORIENTATION PIN (the owner's ask 2026-12-28): the agent connecting
 * to an unfamiliar base calls storage_api_map ONCE and gets the honest map — the
 * classes with the counts, the search indexes (name → fields), the fulltext
 * indexes WITH THE NAMES (the annotation attribute the model rows never carried —
 * the agent could not scope storage_fulltext_search index= without the
 * guesswork), and the curated HOW-TO. Plus the honesty guards: the unknown index
 * name refuses loudly naming the valid ones (the silent zero = the false
 * negative), and the initialize instructions promise the base playbook ONLY when
 * the record exists.
 */
@DisplayName("storage_api_map: the one-call map, the honest index guard, the honest playbook promise")
public class XdMcpApiMapPinTest {

    @TempDir
    Path folder;

    private Path seedBase() throws Exception {
        final Path db = folder.resolve("db-" + UUID.randomUUID());
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "apimap-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("apimap-note");
            doc.setTitle("the api map pin target");
            doc.setDescription("the structure probe");
            doc.setLabels(new ArrayList<>(List.of("pin")));
            final DocumentParagraphEntry p = new DocumentParagraphEntry();
            p.setTitle("body");
            p.setBody("маяк для полнотекстового поиска");
            doc.getParagraphs().add(p);
            doc.syncSearchText();
            storage.save(doc, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("apimap-task");
            task.setTitle("the api map task target");
            task.setStatus(TaskStatus.OPEN);
            task.syncSearchText();
            storage.save(task, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> answerOf(final Map<String, Object> reply) {
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        assertNotNull(result, "the result present: " + reply);
        final List<Object> content = (List<Object>) result.get("content");
        assertNotNull(content, "the content present");
        final Map<String, Object> first = (Map<String, Object>) content.get(0);
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson
                .parse(String.valueOf(first.get("text")));
    }

    private static Map<String, Object> parse(final String line) {
        return (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(line);
    }

    @Test
    @DisplayName("the map = the first tool; the classes carry the search indexes, the FTS names, the how-to")
    public void apiMapIsTheFirstToolAndCarriesTheStructure() throws Exception {
        final XdMcp.Session s = new XdMcp.Session(seedBase().toString(), true);
        final Map<String, Object> listReply = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"));
        final Map<String, Object> listResult = (Map<String, Object>) listReply.get("result");
        final List<Object> tools = (List<Object>) listResult.get("tools");
        final Map<String, Object> first = (Map<String, Object>) tools.get(0);
        assertEquals("storage_api_map", first.get("name"),
                "the orientation map = the FIRST tool the client sees");

        final Map<String, Object> answer = answerOf(parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                        + "\"params\":{\"name\":\"storage_api_map\",\"arguments\":{}}}")));
        final Map<String, Object> api = (Map<String, Object>) answer.get("api");
        assertNotNull(api, "the api structure present");
        assertEquals("UNLOCKED (--write)", api.get("write_mode"),
                "the write mode honest");
        final List<Object> classes = (List<Object>) api.get("classes");
        assertNotNull(classes, "the classes present");
        Map<String, Object> docRow = null;
        Map<String, Object> taskRow = null;
        for (final Object row : classes) {
            final Map<String, Object> cm = (Map<String, Object>) row;
            if ("DocumentEntry".equals(cm.get("class"))) {
                docRow = cm;
            }
            if ("TaskEntry".equals(cm.get("class"))) {
                taskRow = cm;
            }
        }
        assertNotNull(docRow, "DocumentEntry mapped");
        assertEquals(Long.valueOf(1), ((Number) docRow.get("count")).longValue(),
                "the live count carried");
        final List<Object> indexes = (List<Object>) docRow.get("indexes");
        assertNotNull(indexes, "the search indexes carried");
        assertTrue(indexes.toString().contains("by_slug") && indexes.toString().contains("unique"),
                "the index names + the unique flags carried: " + indexes);
        final Map<String, Object> fulltext = (Map<String, Object>) docRow.get("fulltext");
        assertEquals("document-index", fulltext.get("index_name"),
                "the FTS INDEX NAME published (the describe rows never carried it)");
        assertNotNull(answer.get("how_to_search"), "the search how-to present");
        assertNotNull(answer.get("how_to_write"), "the write how-to present");
        assertNotNull(answer.get("traps"), "the traps present");
        assertTrue(String.valueOf(answer.get("how_to_search")).contains("memory_labels")
                        && String.valueOf(answer.get("how_to_search")).contains("storage_fulltext_search"),
                "the how-to names the real tools");
        assertTrue(String.valueOf(answer.get("playbook")).contains("no playbook record"),
                "the playbook pointer honest on a base without the record");
        assertNotNull(taskRow, "TaskEntry mapped");
        assertEquals("task-index", ((Map<String, Object>) taskRow.get("fulltext")).get("index_name"),
                "the second class's own FTS index name");

        // THE FTS SECTION (the owner's expansion ask): the full-text surface
        // documented in the map — the parameters, the answer anatomy, the
        // per-index documents counts, the honesty rules, the worked examples
        final Map<String, Object> fts = (Map<String, Object>) answer.get("fts");
        assertNotNull(fts, "the fts section present");
        assertNotNull(fts.get("what_it_is"), "the fts what-it-is present");
        assertNotNull(fts.get("parameters"), "the fts parameters present");
        assertNotNull(fts.get("answer_anatomy"), "the fts answer anatomy present");
        assertNotNull(fts.get("ranking"), "the fts ranking present");
        final List<Object> honestyRules = (List<Object>) fts.get("honesty_rules");
        assertNotNull(honestyRules, "the honesty rules present");
        assertTrue(honestyRules.toString().contains("NOT typo-tolerant"),
                "the stem honesty carried");
        final List<Object> ftsIndexes = (List<Object>) fts.get("fulltext_indexes");
        assertNotNull(ftsIndexes, "the fulltext_indexes present");
        boolean docIndexFound = false;
        for (final Object row : ftsIndexes) {
            final Map<String, Object> fi = (Map<String, Object>) row;
            if ("document-index".equals(fi.get("index_name"))) {
                docIndexFound = true;
                assertEquals(Long.valueOf(1), ((Number) fi.get("documents")).longValue(),
                        "the per-index live document count carried");
                assertEquals("BUILT", fi.get("state"), "the index state carried");
            }
        }
        assertTrue(docIndexFound, "document-index listed in the fts section");
        final List<Object> examples = (List<Object>) fts.get("examples");
        assertNotNull(examples, "the worked examples present");
        assertTrue(examples.size() >= 3, "the examples cover the search shapes");
        // the enriched how_to_search carries the inline examples
        final String howTo = String.valueOf(answer.get("how_to_search"));
        assertTrue(howTo.contains("memory_search {\"labels\":")
                        && howTo.contains("storage_fulltext_search {\"query\":")
                        && howTo.contains("storage_query {\"class\""),
                "the how-to steps carry the concrete call examples");

        // THE FULL TOOL CATALOG: every registered tool appears in exactly one
        // family, with the required/optional args split and the summary — the
        // map = the complete API description (the owner's ask)
        final List<Object> families = (List<Object>) answer.get("tool_families");
        assertNotNull(families, "the tool_families present");
        final java.util.Set<String> cataloged = new java.util.HashSet<>();
        int catalogedCount = 0;
        for (final Object famRow : families) {
            final Map<String, Object> fm = (Map<String, Object>) famRow;
            assertNotNull(fm.get("when"), "the family when-line present");
            for (final Object toolRow : (List<Object>) fm.get("tools")) {
                final Map<String, Object> te = (Map<String, Object>) toolRow;
                final String name = String.valueOf(te.get("name"));
                assertTrue(cataloged.add(name),
                        "the tool cataloged exactly once: " + name);
                catalogedCount++;
                assertNotNull(te.get("summary"), "the summary present for " + name);
                assertNotNull(te.get("required"), "the required args present for " + name);
            }
        }
        assertEquals(27, catalogedCount, "every registered tool cataloged");
        // the spot checks: the required args split honestly
        boolean fullTextSearchCataloged = false;
        for (final Object famRow : families) {
            for (final Object toolRow : (List<Object>) ((Map<String, Object>) famRow).get("tools")) {
                final Map<String, Object> te = (Map<String, Object>) toolRow;
                if ("storage_fulltext_search".equals(te.get("name"))) {
                    fullTextSearchCataloged = true;
                    assertTrue(((List<Object>) te.get("required")).contains("query"),
                            "query = required on the fulltext search entry");
                    assertTrue(((List<Object>) te.get("optional")).contains("index"),
                            "index = optional on the fulltext search entry");
                }
            }
        }
        assertTrue(fullTextSearchCataloged, "the fulltext search entry present");
        // the read guide present
        final String readHowTo = String.valueOf(answer.get("how_to_read"));
        assertTrue(readHowTo.contains("paragraph_from")
                && readHowTo.contains("char_offset")
                && readHowTo.contains("memory_read_image"),
                "the read guide covers the windows and the images");
    }

    @Test
    @DisplayName("the unknown FTS index refuses loudly naming the valid ones (never the silent zero)")
    public void unknownIndexRefusesNamingValid() throws Exception {
        final XdMcp.Session s = new XdMcp.Session(seedBase().toString(), true);
        final Map<String, Object> answer = answerOf(parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":"
                        + "{\"name\":\"storage_fulltext_search\",\"arguments\":"
                        + "{\"query\":\"маяк\",\"index\":\"wrong-guess\"}}}")));
        assertEquals(Boolean.FALSE, answer.get("ok"), "the refusal, not the silent zero");
        assertTrue(String.valueOf(answer.get("error")).contains("wrong-guess"),
                "the error names the bad input");
        final List<Object> valid = (List<Object>) answer.get("valid_index_names");
        assertNotNull(valid, "the valid names carried");
        assertTrue(valid.contains("document-index") && valid.contains("task-index"),
                "both classes' FTS index names listed: " + valid);

        // the valid name passes and answers
        final Map<String, Object> good = answerOf(parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":"
                        + "{\"name\":\"storage_fulltext_search\",\"arguments\":"
                        + "{\"query\":\"маяк\",\"index\":\"document-index\"}}}")));
        final List<Object> hits = (List<Object>) good.get("hits");
        assertNotNull(hits, "the hits present");
        assertEquals(1, hits.size(), "the scoped search answers through the valid name");
    }

    @Test
    @DisplayName("the handshake carries the full API description (the rendered map in instructions)")
    public void instructionsPlaybookPromiseIsHonest() throws Exception {
        final Path db = seedBase();
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> init = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":"
                        + "{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{},"
                        + "\"clientInfo\":{\"name\":\"pin\",\"version\":\"1\"}}}"));
        final Map<String, Object> result = (Map<String, Object>) init.get("result");
        final String instructions = String.valueOf(result.get("instructions"));
        // THE HANDSHAKE = THE FULL DESCRIPTION (the owner's ask): the structure
        // with the counts and the FTS names, the tool families, the how-tos,
        // the fts guide, the traps — no separate call required
        assertTrue(instructions.contains("XDSTORAGE API"),
                "the handshake opens with the api map header");
        assertTrue(instructions.contains("DocumentEntry (1 recs"),
                "the structure line with the live count carried");
        assertTrue(instructions.contains("document-index"),
                "the FTS index name woven into the handshake");
        assertTrue(instructions.contains("TOOLS — SEARCH:")
                        && instructions.contains("TOOLS — WRITE (gated):"),
                "the tool families carried");
        assertTrue(instructions.contains("HOW TO SEARCH:")
                        && instructions.contains("HOW TO READ:")
                        && instructions.contains("HOW TO WRITE:")
                        && instructions.contains("FULL-TEXT (fts):")
                        && instructions.contains("TRAPS:"),
                "all the how-to sections carried");
        assertTrue(instructions.contains("NOT typo-tolerant"),
                "the fts honesty rules carried");
        assertTrue(instructions.contains("memory_read_image"),
                "the full tool inventory named (the once-unregistered tool)");
        assertFalse(instructions.contains("THIS BASE CARRIES ITS OWN PLAYBOOK"),
                "no false playbook promise on a base without the record");
        assertTrue(instructions.contains("PLAYBOOK: no playbook record"),
                "the honest playbook pointer carried");
    }

    @Test
    @DisplayName("the dead relay falls back to the REAL local answer (the notice rides ahead)")
    public void relayFallbackDeliversLocalAnswer() throws Exception {
        // THE QWEN FEEDBACK (2026-12-28): the relay failure answered the NOTICE ONLY —
        // «the local mount answer follows» promised an answer that never came (the
        // empty body). The fix: the local dispatch runs, the notice rides ahead.
        final XdMcp.Session s = new XdMcp.Session(seedBase().toString(), true,
                "http://127.0.0.1:9");   // the dead relay port
        final Map<String, Object> reply = parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":40,\"method\":\"tools/call\",\"params\":"
                        + "{\"name\":\"memory_read\",\"arguments\":{\"slug\":\"apimap-note\"}}}"));
        final Map<String, Object> result = (Map<String, Object>) reply.get("result");
        final List<Object> content = (List<Object>) result.get("content");
        assertEquals(2, content.size(),
                "the notice + the real answer, never the notice alone");
        final String notice = String.valueOf(((Map<String, Object>) content.get(0)).get("text"));
        assertTrue(notice.contains("LOCAL MOUNT") && notice.contains("relay failed"),
                "the notice names the relay failure and the local-mount source");
        final Map<String, Object> answer = (Map<String, Object>) io.github.xdstorage.agent
                .XdAgentJson.parse(String.valueOf(((Map<String, Object>) content.get(1)).get("text")));
        assertEquals(Boolean.TRUE, answer.get("found"),
                "the REAL document answer delivered from the local mount");
        assertEquals("apimap-note", ((Map<?, ?>) answer.get("record")).get("slug"),
                "the local answer = the asked document");
        assertFalse(Boolean.TRUE.equals(result.get("isError")),
                "the caveated success, not an error — the answer is usable");
    }

    @Test
    @DisplayName("the map says the task layer is dormant when TaskEntry is not declared")
    public void mapMarksDormantTaskLayer() throws Exception {
        // THE QWEN FEEDBACK: the base carries TaskLinkEntry = 8 while TaskEntry = NOT
        // declared at all — the map drew the TASKS & GRAPH family as if it were live.
        final Path db = folder.resolve("docs-only-" + UUID.randomUUID());
        IXdFileStorage s0 = XdStorageProvider.newOrGetFileStorage(
                "dorm-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s0.beginTransaction(60_000L);
            s0.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("dorm-note");
            doc.setTitle("dorm");
            doc.syncSearchText();
            s0.save(doc, tx);
            s0.commitTransaction(tx);
        } finally {
            s0.shutdown();
        }
        final XdMcp.Session s = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> answer = answerOf(parse(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":50,\"method\":\"tools/call\",\"params\":"
                        + "{\"name\":\"storage_api_map\",\"arguments\":{}}}")));
        final List<Object> families = (List<Object>) answer.get("tool_families");
        String tasksWhen = null;
        for (final Object famRow : families) {
            final Map<String, Object> fm = (Map<String, Object>) famRow;
            if ("TASKS & GRAPH".equals(fm.get("family"))) {
                tasksWhen = String.valueOf(fm.get("when"));
            }
        }
        assertNotNull(tasksWhen, "the TASKS & GRAPH family present");
        assertTrue(tasksWhen.contains("TaskEntry = NOT declared"),
                "the dormant task layer named honestly");
        assertTrue(tasksWhen.contains("REFUSE honestly"),
                "the honest refusal behavior named");
    }
}
