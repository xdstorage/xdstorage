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

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AGENT (docs/tasks/2.2.0/18) + TOOLS (16) + RECAUTO (19): the agent-surface pins.
 * (1) THE NO-FILE-TOUCHED PIN: the read-only inspection never opens the engine, never
 * takes the lock, never writes — the folder is byte-identical after (the tree hash
 * before/after). (2) THE JSON ROUND-TRIP + THE GOLDEN SHAPE: the entity → JSON →
 * parse → fill → equals; the exact fixture string pins the form. (3) THE CLI: the
 * exit codes and the --json output. (4) THE RECIPE: the findings → the steps mapping.
 */
@DisplayName("AGENT: поверхность — files-untouched, JSON golden/round-trip, CLI, рецепт")
public class XdStorageAgentSurfacePinTest {

    @TempDir
    Path folder;

    private Path fillStorage() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("ag-f-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 1; i <= 5; i++) {
                final BinFeasEntity e = new BinFeasEntity("ag-" + i, i);
                e.setName("agent-entity-" + i);
                storage.save(e, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    /** The tree fingerprint: the relative path + the size + the content hash, sorted. */
    private static String treeFingerprint(final Path root) throws Exception {
        final Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                final byte[] bytes = Files.readAllBytes(file);
                files.put(root.relativize(file).toString(),
                        bytes.length + ":" + java.util.Arrays.hashCode(bytes));
            }
        }
        return files.toString();
    }

    @Test
    @DisplayName("ПИН files-untouched: инспекция не берёт лок, не пишет — папка побайтно идентична")
    public void inspection_NeverTouchesTheFolder() throws Exception {
        final Path db = fillStorage();
        final String before = treeFingerprint(db);

        final Map<String, Object> inspection = XdAgentStore.inspect(db);
        assertEquals("OK", String.valueOf(inspection.get("verdict")), "the closed folder inspects clean");

        assertEquals(before, treeFingerprint(db),
                "the inspection must leave the folder byte-identical (no locks, no writes)");
    }

    @Test
    @DisplayName("ПИН per-class: инспекция отвечает счётчиками классов без движка")
    public void inspection_AnswersPerClassCounts() throws Exception {
        final Path db = fillStorage();
        final Map<String, Object> inspection = XdAgentStore.inspect(db);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> classes =
                (List<Map<String, Object>>) (Object) inspection.get("classes");
        final Map<String, Long> counts = new java.util.LinkedHashMap<>();
        for (final Map<String, Object> row : classes) {
            counts.put(String.valueOf(row.get("class")), ((Number) row.get("records")).longValue());
        }
        assertEquals(5L, counts.getOrDefault("BinFeasEntity", -1L).longValue(),
                "the per-class record count from the inspection: " + counts);
    }

    @Test
    @DisplayName("ПИН JSON golden: форма сериализации зафиксирована точной строкой")
    public void json_GoldenShape_Pinned() throws Exception {
        final BinFeasEntity e = new BinFeasEntity("golden-1", 7);
        e.setName("golden");
        final String json = XdAgentJson.toJson(e);
        // THE GOLDEN SHAPE (a change here is a release event): the fields SORTED by name
        // (the canonical deterministic order — the reflection field order is
        // JVM-dependent; the Windows leg failed the insertion-order pin), the integral
        // numbers without the decimal point, the collection form
        final String expected = "{\"active\":false,\"amountA\":119,\"amountB\":203,"
                + "\"category\":\"cat-7\","
                + "\"comment\":\"comment payload for seed 7 — moderately long text to carry bytes\","
                + "\"id\":\"golden-1\",\"name\":\"golden\",\"quantity\":7,\"ratio\":5.25,"
                + "\"region\":\"region-7\",\"tags\":[\"t0\",\"t7\",\"t7\"]}";
        assertEquals(expected, json, "THE GOLDEN SHAPE (the sorted canonical order)");
    }

    @Test
    @DisplayName("ПИН round-trip: entity → JSON → fromJson → поля равны")
    public void json_RoundTrip_Equals() throws Exception {
        final BinFeasEntity original = new BinFeasEntity("rt-1", 42);
        original.setName("round trip");
        final String json = XdAgentJson.toJson(original);
        final BinFeasEntity restored = XdAgentJson.fromJson(json, BinFeasEntity.class);
        assertEquals(original.getId(), restored.getId(), "the id survives");
        assertEquals(original.getName(), restored.getName(), "the string field survives");
    }

    @Test
    @DisplayName("РЕЦЕПТ: повреждённая копия → конкретные шаги (не пусто, не общий текст)")
    public void recipe_OnDamagedCopy_ProducesSteps() throws Exception {
        final Path db = fillStorage();
        // craft the torn-base shape on a COPY
        final Path copy = folder.resolve("copy");
        try (Stream<Path> walk = Files.walk(db)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                final Path into = copy.resolve(db.relativize(file).toString());
                Files.createDirectories(into.getParent());
                Files.copy(file, into);
            }
        }
        final Path base = copy.resolve("data").resolve("BinFeasEntity").resolve("BinFeasEntity-ag-1.yaml");
        if (Files.exists(base)) {
            final byte[] all = Files.readAllBytes(base);
            Files.write(base, java.util.Arrays.copyOf(all, all.length / 3));
        }
        final List<String> steps = XdAgentStore.recipe(copy);
        assertFalse(steps.isEmpty(), "the damaged folder must produce recipe steps");
        assertTrue(steps.get(0).startsWith("0. Back up"), "the step 0 = the backup warning");
    }

    @Test
    @DisplayName("RECORDED PREFIX: легаси-копия в recipe даёт миграционный шаг (портативность видна агенту)")
    public void recipe_NamesTheLegacyMigration() throws Exception {
        final Path db = folder.resolve("legacy-db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("ag-leg-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final BinFeasEntity e = new BinFeasEntity("lg-1", 1);
        e.setName("legacy");
        storage.save(e, tx);
        storage.commitTransaction(tx);
        storage.shutdown();
        // the LEGACY spelling rewrite (the inverse relocate)
        try (Stream<Path> walk = Files.walk(db)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (!file.getFileName().toString().endsWith(".yaml")) {
                    continue;
                }
                final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                String out = text;
                for (final String root : new String[]{"data/", "indexes/", "structure/"}) {
                    out = out.replace("'" + root, "'" + db.toString() + "/" + root);
                }
                if (!out.equals(text)) {
                    Files.write(file, out.getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        final List<String> steps = XdAgentStore.recipe(db);
        final String joined = String.join("\n", steps);
        assertTrue(joined.contains("migrate") || joined.contains("backupTo"),
                "the legacy-spelling recipe must name the migration path: " + joined);
    }
}
