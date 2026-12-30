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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE READ-YOUR-WRITES PIN (the collab task api-read-your-writes-implementation):
 * the write-followed-by-overview-check pattern must not break on the folded-view
 * lag. THE INCIDENT (28.12): memory_write returned ok and the immediate
 * memory_update refused with no DocumentEntry with slug — the by_slug index had
 * not folded yet. The slices pinned here: the update deep-scan fallback (the
 * cross-open shape: the writer closed, the fresh open must still find the
 * record) and the overview-surface hints (the empty labels/recent answers name
 * the folded view and point to the deep read).
 */
@DisplayName("the read-your-writes pin: the update finds the fresh record, the overviews hint the lag")
public class XdReadYourWritesPinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("memory_update resolves the slug the fresh open's folded index misses")
    public void theUpdateFindsTheFreshRecordAcrossOpens() throws Exception {
        final Path db = folder.resolve("db");
        // THE WRITER INSTANCE: seed + write + close (the seat process dies)
        final XdMcp.Session writer = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> written = replyOf(writer.process(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":"
                        + "\"memory_write\",\"arguments\":{\"slug\":\"fresh-write-probe\","
                        + "\"description\":\"the cross-open probe\",\"body\":\"the fresh body\"}}}"));
        assertTrue(written.containsKey("text"), "the write answers: " + written);
        writer.close();

        // THE FRESH OPEN (a new instance over the same folder): the by_slug
        // index may lag the journal until the fold — the update must still find
        // the record (the deep-scan fallback)
        final XdMcp.Session reader = new XdMcp.Session(db.toString(), true);
        final Map<String, Object> updated = replyOf(reader.process(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":"
                        + "\"memory_update\",\"arguments\":{\"slug\":\"fresh-write-probe\","
                        + "\"append_body\":\"the appended tail\"}}}"));
        final String text = String.valueOf(updated.get("text"));
        assertTrue(text.contains("\"ok\"") && !text.contains("no DocumentEntry"),
                "the update found the fresh record across the opens: " + text);
        reader.close();
    }

    @Test
    @DisplayName("the overview surfaces hint the folded lag on the empty answers")
    public void theOverviewSurfacesHintTheLag() {
        final XdMcp.Session s = new XdMcp.Session(folder.resolve("db2").toString(), true);
        final Map<String, Object> labels = replyOf(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":{\"name\":"
                        + "\"memory_labels\",\"arguments\":{}}}"));
        final String labelsText = String.valueOf(labels.get("text"));
        assertTrue(labelsText.contains("fold"), "the empty labels answer hints the folded"
                + " view: " + labelsText);
        final Map<String, Object> recent = replyOf(s.process(
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":"
                        + "\"memory_recent\",\"arguments\":{}}}"));
        final String recentText = String.valueOf(recent.get("text"));
        assertTrue(recentText.contains("fold"), "the empty recent answer hints the folded"
                + " view: " + recentText);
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
