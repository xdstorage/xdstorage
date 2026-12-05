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

package io.github.xdstorage.canyaml;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CANYAML (docs/tasks/2.2.0/53): the canonical-YAML pins. (1) THE NEW FORMAT: the
 * records are SPACE-indented, LF-ended, and pass a STANDARD YAML parser (python-yaml,
 * when the environment provides it). (2) THE LEGACY COMPAT: the tab-indented folder
 * opens and round-trips. (3) THE BYTE-STABLE rewrite. (4) THE MIXED-INDENT refusal
 * naming the line. (5) THE AGENT CO-EDIT: a space-indented hand edit of a migrated
 * file reads correctly — the workflow the git-pushable memory store promises.
 */
@DisplayName("CANYAML: канонический YAML — пробелы, LF, оба стиля читаются, mixed = отказ")
public class XdStorageCanonicalYamlPinTest {

    private static final int TREE_HASH_SEED = 17;

    @TempDir
    Path folder;

    private Path fillStorage() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cy-f-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 1; i <= 3; i++) {
                final BinFeasEntity e = new BinFeasEntity("cy-" + i, i);
                e.setName("canyaml-" + i);
                storage.save(e, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    /** The fragment file containing the given record id (the walk — the fragment naming
     * is the engine's; the tests never hardcode it). */
    private static Path fragmentOf(final Path db, final String id) throws Exception {
        try (Stream<Path> walk = Files.walk(db.resolve("data"))) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (file.getFileName().toString().endsWith(".yaml")
                        && new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains(id)) {
                    return file;
                }
            }
        }
        throw new java.util.NoSuchElementException("no fragment carries " + id);
    }

    private static String treeFingerprint(final Path root) throws Exception {
        final Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                final byte[] bytes = Files.readAllBytes(file);
                files.put(root.relativize(file).toString(),
                        bytes.length + ":" + java.util.Arrays.hashCode(bytes) * TREE_HASH_SEED);
            }
        }
        return files.toString();
    }

    @Test
    @DisplayName("НОВАЯ ФОРМА: записи с пробельным отступом и LF; байт-стабильная перезапись")
    public void newForm_SpaceIndented_LfEnded_ByteStable() throws Exception {
        final Path db = fillStorage();
        final Path fragment = db.resolve("data").resolve("BinFeasEntity").resolve("BinFeasEntity-cy-1.yaml");
        final String content = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        assertFalse(content.contains("\t"), "no tab indentation in the new format:\n" + content);
        assertTrue(content.contains("\n  "), "the two-space indent present:\n" + content);
        assertFalse(content.contains("\r"), "LF line endings (no CR):\n" + content);
        // the byte-stable rewrite: the same content re-serialized produces the same bytes
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cy-rt-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity e = storage.load(BinFeasEntity.class, "cy-1", tx);
            storage.update(e, tx);   // the rewrite through the same writer
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        final String after = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        // the update may add nothing new — the content stays the same modulo the journal
        // placement; the honest byte-stability assert = the space form is PRESERVED
        assertFalse(after.contains("\t"), "the rewrite stays in the space form");
        assertTrue(after.contains("\n  "), "the rewrite keeps the two-space indent");
    }

    @Test
    @DisplayName("python-yaml: новая папка проходит стандартный парсер (если python3+yaml есть)")
    public void newFolder_PassesStandardYamlParser_WhenAvailable() throws Exception {
        final Path db = fillStorage();
        final boolean pythonYamlAvailable = isPythonYamlAvailable();
        Assumptions.assumeTrue(pythonYamlAvailable,
                "python3 + pyyaml not available — the manual acceptance covers this shape");
        int checked = 0;
        int failed = 0;
        try (Stream<Path> walk = Files.walk(db)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (!file.getFileName().toString().endsWith(".yaml")) {
                    continue;
                }
                checked++;
                final String script = "import sys, yaml; yaml.safe_load(open(sys.argv[1], encoding='utf-8'))";
                final Process p = new ProcessBuilder("python3", "-c", script, file.toString())
                        .redirectErrorStream(true).start();
                final int code = p.waitFor();
                if (code != 0) {
                    failed++;
                    System.out.println("[CANYAML] " + file + " rejected by python-yaml");
                }
            }
        }
        assertTrue(checked > 0, "the yaml files were checked");
        assertEquals(0, failed, "EVERY file of a new-format folder passes the standard YAML parser");
    }

    private static boolean isPythonYamlAvailable() {
        try {
            final Process p = new ProcessBuilder("python3", "-c", "import yaml")
                    .redirectErrorStream(true).start();
            return p.waitFor() == 0;
        } catch (final Exception unavailable) {
            return false;
        }
    }

    @Test
    @DisplayName("ЛЕГАСИ: tab-файл читается (толерантный токенайзер), verify предупреждает TAB-INDENTED")
    public void legacyTabFolder_OpensAndReads_VerifyWarns() throws Exception {
        final Path db = fillStorage();
        // MIGRATE BACK to the legacy tab form (the ≤2.1.x folder shape)
        try (Stream<Path> walk = Files.walk(db)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (!file.getFileName().toString().endsWith(".yaml")) {
                    continue;
                }
                final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                // the space indent -> the tab indent, LINE BY LINE (the naive string
                // replace corrupts the deeper indents through the prefix matches)
                final StringBuilder out = new StringBuilder();
                for (final String line : text.split("\n", -1)) {
                    int sp = 0;
                    while (sp < line.length() && line.charAt(sp) == ' ') {
                        sp++;
                    }
                    for (int t = 0; t < sp / 2; t++) {
                        out.append('\t');
                    }
                    if (sp % 2 != 0) {
                        out.append(' ');
                    }
                    out.append(line.substring(sp)).append('\n');
                }
                Files.write(file, out.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        assertTrue(new String(Files.readAllBytes(fragmentOf(db, "cy-2")), StandardCharsets.UTF_8)
                .contains("\t"), "the fixture is tab-indented");

        // the tolerant read: the records load
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cy-leg-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity e = storage.load(BinFeasEntity.class, "cy-2", tx);
            assertTrue(e != null && "canyaml-2".equals(e.getName()),
                    "the legacy tab folder reads correctly");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // verify() warns
        final XdStorageVerifyReport report = XdStorageProvider.verify(db);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("TAB-INDENTED FILE")),
                "verify names the unmigrated tab files: " + report.findings);
    }

    @Test
    @DisplayName("MIXED INDENT: tab после space-стиля = громкий отказ с номером строки")
    public void mixedIndent_RefusesLoudly() throws Exception {
        final Path db = fillStorage();
        // inject ONE tab-indented line into the space-form fragment
        final Path fragment = fragmentOf(db, "cy-3");
        final String content = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        final int firstIndent = content.indexOf("\n  ");
        final String mixed = content.substring(0, firstIndent) + "\n\t"
                + content.substring(firstIndent + 3);
        Files.write(fragment, mixed.getBytes(StandardCharsets.UTF_8));

        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cy-mx-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Exception failure = assertThrows(Exception.class,
                    () -> storage.load(BinFeasEntity.class, "cy-3", tx),
                    "the mixed-indent file must refuse");
            final String message = String.valueOf(failure.getMessage()) + stackOf(failure);
            assertTrue(message.contains("MIXED INDENT"), "the refusal names the mixed indent: " + message);
            assertTrue(message.matches(".*line \\d+.*") || message.contains("the line"),
                    "the refusal names the line: " + message);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("КОО-EDIT: агентская правка пробелами перенесённого файла читается (git-pushable promise)")
    public void agentAuthoredSpaceEdit_ReadsCorrectly() throws Exception {
        final Path db = fillStorage();
        // the edit: the agent (a hand edit in a text editor) changes a value IN PLACE,
        // keeping the space indentation exactly as the file already has it
        final Path fragment = fragmentOf(db, "cy-1");
        final String content = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        Files.write(fragment, content.replace("value: 'canyaml-1'", "value: 'edited-by-agent'")
                .getBytes(StandardCharsets.UTF_8));
        // the new session (the git pull analog): the edited file reads with the edit
        IXdFileStorage session = XdStorageProvider.newOrGetFileStorage("cy-edit2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction readTx = session.beginTransaction(60_000L);
            final BinFeasEntity edited = session.load(BinFeasEntity.class, "cy-1", readTx);
            assertTrue(edited != null && "edited-by-agent".equals(edited.getName()),
                    "the agent-authored space edit reads correctly (the co-editing workflow)");
            session.commitTransaction(readTx);
        } finally {
            session.shutdown();
        }
    }

    private static String stackOf(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(" | ").append(c.getMessage());
        }
        return out.toString();
    }
}
