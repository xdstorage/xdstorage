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

package io.github.xdstorage.portrel;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PORTREL (docs/tasks/2.2.0/52): the COMPAT MATRIX golden fixtures — the three legacy
 * recorded spellings (absolute; CWD-relative {@code ./name}; a foreign backupTo-rewritten
 * prefix), each built by rewriting a fresh folder's recorded values to the legacy shape
 * (the inverse of the copy-time relocate), then opened under the relocation scenarios:
 * the legacy prefixes must resolve through the tail cut — the folder never redirects and
 * never refuses. Plus the disk-form pin: a NEW storage records tails only — no folder
 * prefix ever reaches the id-index file. And the verify() story: the legacy spelling
 * WARNs, the foreign prefix existing on disk is named as the redirect shape, a new-format
 * folder verifies clean of both.
 */
@DisplayName("PORTREL: компат-матрица легаси-написаний + форма на диске + verify()")
public class XdStoragePortrelCompatMatrixTest {

    @TempDir
    Path folder;

    // ---- the helpers ----

    private static IXdFileStorage open(final String name, final Path dir) throws Exception {
        return XdStorageProvider.newOrGetFileStorage(name, dir.toString(), 128, FilesFormat.YAML);
    }

    private static void saveEntity(final IXdFileStorage storage, final String id, final String name) throws
            Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final BinFeasEntity entity = new BinFeasEntity(id, 1);
        entity.setName(name);
        storage.save(entity, tx);
        storage.commitTransaction(tx);
    }

    private static BinFeasEntity loadEntity(final IXdFileStorage storage, final String id) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final BinFeasEntity loaded = storage.load(BinFeasEntity.class, id, tx);
        storage.commitTransaction(tx);
        return loaded;
    }

    /**
     * The inverse of the copy-time relocate: rewrites every recorded storage-relative value
     * to the LEGACY prefixed shape — the golden-fixture builder for the compat matrix.
     */
    private static void rewriteToLegacy(final Path storageFolder, final String legacyPrefix) throws Exception {
        try (Stream<Path> walk = Files.walk(storageFolder)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (!file.getFileName().toString().endsWith(".yaml")) {
                    continue;
                }
                final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                String out = text;
                for (final String root : new String[]{"data/", "indexes/", "structure/"}) {
                    out = out.replace("'" + root, "'" + legacyPrefix + "/" + root);
                }
                if (!out.equals(text)) {
                    Files.write(file, out.getBytes(StandardCharsets.UTF_8));
                }
            }
        }
    }

    /** The concatenated recorded-value carrier text: the tree files under indexes/ and data/. */
    private static String idIndexText(final Path storageFolder) throws Exception {
        final StringBuilder out = new StringBuilder();
        try (Stream<Path> walk = Files.walk(storageFolder)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                final String name = file.getFileName().toString();
                final String parent = file.getParent() != null ? file.getParent().getFileName().toString() : "";
                if (name.endsWith(".yaml") && (parent.equals("indexes") || parent.equals("BinFeasEntity")
                        || name.equals("index.yaml"))) {
                    out.append(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                }
            }
        }
        assertFalse(out.length() == 0, "the recorded-value carriers exist under " + storageFolder);
        return out.toString();
    }

    private static void assertLoads(final Path dir, final String id, final String expectedName) throws Exception {
        IXdFileStorage storage = open("portrel-mx-" + System.nanoTime(), dir);
        try {
            final BinFeasEntity loaded = loadEntity(storage, id);
            assertNotNull(loaded, "the record must resolve in " + dir);
            assertTrue(expectedName.equals(loaded.getName()), "the record content must survive");
        } finally {
            storage.shutdown();
        }
    }

    // ---- the cells ----

    @Test
    @DisplayName("ДИСК-ФОРМА: новая папка записывает хвосты — префикс папки не попадает в id-index (никогда)")
    public void newForm_OnDisk_TailsOnly() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-form-" + System.nanoTime(), db);
        saveEntity(storage, "f1", "form-value");
        storage.shutdown();

        final String text = idIndexText(db);
        assertTrue(text.contains("'data/BinFeasEntity/"), "the recorded value is the storage-relative tail:\n"
                + text);
        assertFalse(text.contains("'" + db.toString()), "no open-time folder prefix is recorded:\n" + text);
    }

    @Test
    @DisplayName("МАТРИЦА abs: легаси-абсолютные написания открываются и читаются (tail-cut)")
    public void legacyAbsoluteSpelling_OpensAndReads() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-mxa-" + System.nanoTime(), db);
        saveEntity(storage, "m1", "abs-legacy");
        storage.shutdown();

        rewriteToLegacy(db, db.toString());   // the 2.x-era absolute spelling
        assertTrue(idIndexText(db).contains("'" + db.toString() + "/data/"), "the fixture is legacy-shaped");
        assertLoads(db, "m1", "abs-legacy");
    }

    @Test
    @DisplayName("МАТРИЦА CWD: легаси ./name написания открываются по абсолютному пути (якорь CWD умер)")
    public void legacyCwdRelativeSpelling_OpensByAbsolutePath() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-mxc-" + System.nanoTime(), db);
        saveEntity(storage, "m2", "cwd-legacy");
        storage.shutdown();

        rewriteToLegacy(db, "./" + db.getFileName());   // the CWD-anchored spelling
        assertTrue(idIndexText(db).contains("'./" + db.getFileName() + "/data/"), "the fixture is legacy-shaped");
        assertLoads(db, "m2", "cwd-legacy");
    }

    @Test
    @DisplayName("МАТРИЦА foreign: папка с чужим префиксом (redirect-форма) читает СВОИ файлы; копия самостоятельна")
    public void legacyForeignPrefix_OpensFromItsOwnFiles_TheCopyStandsAlone() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-mxf-" + System.nanoTime(), db);
        saveEntity(storage, "m3", "foreign-legacy");
        storage.shutdown();

        final Path foreign = folder.resolve("somewhere-else");
        Files.createDirectories(foreign);   // EXISTS on disk — the redirect-shape precondition
        rewriteToLegacy(db, foreign.toString());

        // the raw cp -r of the legacy-shaped folder — the copy must serve its own records
        final Path copy = folder.resolve("copy");
        try (Stream<Path> walk = Files.walk(db)) {
            for (final Path file : walk.filter(Files::isRegularFile)
                    .collect(java.util.stream.Collectors.toList())) {
                if (file.getFileName().toString().equals(".xdstorage.lock")) {
                    continue;
                }
                final Path into = copy.resolve(db.relativize(file).toString());
                Files.createDirectories(into.getParent());
                Files.copy(file, into, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        assertLoads(copy, "m3", "foreign-legacy");
    }

    @Test
    @DisplayName("VERIFY: легаси-написание = WARNING; чужой живой префикс = redirect-находка; новая папка чиста")
    public void verify_WarnsLegacySpelling_AndNamesTheRedirect_NewFormIsClean() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-mxv-" + System.nanoTime(), db);
        saveEntity(storage, "m4", "verify-legacy");
        storage.shutdown();

        // the new-format folder verifies clean of the recorded-prefix findings
        XdStorageVerifyReport cleanReport = XdStorageProvider.verify(db);
        assertTrue(cleanReport.findings.stream().noneMatch(f -> f.startsWith("RECORDED PREFIX")),
                "a new-format folder has no legacy-spelling findings: " + cleanReport.findings);

        // the foreign prefix EXISTS — both the legacy warning and the redirect shape fire
        final Path foreign = folder.resolve("somewhere-else");
        Files.createDirectories(foreign);
        rewriteToLegacy(db, foreign.toString());
        XdStorageVerifyReport report = XdStorageProvider.verify(db);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("RECORDED PREFIX")
                        && f.contains("unmigrated recorded path")),
                "the legacy spelling warns: " + report.findings);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("REDIRECT SHAPE")),
                "the foreign live prefix is named as the redirect shape: " + report.findings);
    }
}
