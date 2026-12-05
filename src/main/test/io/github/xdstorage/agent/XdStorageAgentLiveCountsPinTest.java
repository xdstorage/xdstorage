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

package io.github.xdstorage.agent;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MULTIAGENT (docs/tasks/2.2.0/59): THE LIVE-COUNTS pins. The live-folder inspect used
 * to answer «records: 0» while the whole written state sat in the per-fragment commit
 * journals (the un-checkpointed shape: the bases absent) — the wrongest possible
 * answer for the memory-store agent. THE FIX: `records` keeps its pinned base-files
 * meaning; `journalRecords` carries the journal's replay-net estimate (the distinct
 * UPSERT ids minus the distinct DELETE ids, read from the journals' own texts) and
 * `estimatedRecords` = the sum. THE PIN: the live shape never undercounts — the
 * journal-carried records are visible in the JSON.
 */
@DisplayName("MULTIAGENT 59: живая инспекция не занижает — journalRecords несут коммиты")
public class XdStorageAgentLiveCountsPinTest {

    @TempDir
    Path folder;

    @SuppressWarnings("unchecked")
    private static Map<String, Object> classRow(final Map<String, Object> inspection, final String className) {
        for (final Object row : (java.util.List<Object>) inspection.get("classes")) {
            final Map<String, Object> typed = (Map<String, Object>) row;
            if (className.equals(typed.get("class"))) {
                return typed;
            }
        }
        throw new AssertionError("no class row for " + className + " in " + inspection);
    }

    @Test
    @DisplayName("живой shape (журналы держат 40, базы не записаны): journalRecords=40, estimated=40")
    public void liveShape_TheJournalsCarry_TheInspectReports() throws Exception {
        final Path db = folder.resolve("live");
        // THE LIVE SHAPE: the writer committed 40 records and did NOT checkpoint (no
        // clean shutdown — the bases absent, the journals hold the whole written state)
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("lc-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 40; i++) {
            storage.save(new BenchmarkEntity("lc-" + i, "payload-" + i), tx);
        }
        storage.commitTransaction(tx);

        final Map<String, Object> inspection = XdAgentStore.inspect(db);
        final Map<String, Object> row = classRow(inspection, "BenchmarkEntity");
        assertEquals(0L, row.get("records"), "the base-files count stays 0 (the pinned meaning)");
        assertEquals(40L, row.get("journalRecords"),
                "THE PIN: the live inspect never undercounts the journal-carried records");
        assertEquals(40L, row.get("estimatedRecords"), "the estimate = the base + the journal");
        assertTrue(((java.util.List<Object>) inspection.get("findings")).stream()
                        .anyMatch(f -> String.valueOf(f).contains("IN USE")),
                "the IN USE honesty rides along");
        storage.shutdown();
    }

    @Test
    @DisplayName("после чистого шатдауна: records=40 (базы), journalRecords=0 (журналы опустели)")
    public void afterCleanShutdown_TheBaseCountCarries() throws Exception {
        final Path db = folder.resolve("clean");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("lc2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 0; i < 40; i++) {
            storage.save(new BenchmarkEntity("cl-" + i, "payload-" + i), tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        final Map<String, Object> inspection = XdAgentStore.inspect(db);
        final Map<String, Object> row = classRow(inspection, "BenchmarkEntity");
        assertEquals(40L, row.get("records"), "the checkpointed bases carry the count");
        assertEquals(40L, row.get("estimatedRecords"), "the estimate = the base (the journals empty)");
        assertEquals(0L, row.get("journalRecords"), "the checkpoint emptied the journals");
    }
}
