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
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PORTREL (docs/tasks/2.2.0/52): the recorded-path contract pins. The engine persists the
 * id-index/search values as the OPEN-TIME folder spelling + the relative tail, verbatim —
 * these pins fix the relocation semantics the format must satisfy:
 * <ul>
 *   <li><b>A (the redirect, red-before proven 2026-12-02)</b> — a raw {@code cp -r} copy
 *       answers with the ORIGINAL's files: with the original gone the copy cannot serve
 *       its own records (null), with the original present the copy's writes land in the
 *       original (two writers);</li>
 *   <li><b>B (the CWD anchor, red-before proven)</b> — a relative-spelled folder opened
 *       from another working directory misses every recorded lookup;</li>
 *   <li><b>C (the compat chain, red-before proven)</b> — a legacy absolute-spelled folder
 *       survives its parent's rename;</li>
 *   <li><b>D (the keeper)</b> — the official {@code backupTo} copy stays self-contained
 *       (green today via FilesCopy.relocate; the pin guards the property through the
 *       change).</li>
 * </ul>
 * After the storage-relative recording + the tail-cut re-anchor land, A/B/C go green and
 * the recorded form on disk is {@code data/<Class>/...} — storage-relative, forward
 * slashes, prefix-free.
 */
@DisplayName("PORTREL: контракт записанных путей — копия/CWD/переименование/backupTo")
public class XdStorageRecordedPathsContractTest {

    private static final long TX_TIMEOUT = 60_000L;

    @TempDir
    Path folder;

    // ---- the helpers ----

    private static IXdFileStorage open(final String name, final Path dir) throws Exception {
        return XdStorageProvider.newOrGetFileStorage(name, dir.toString(), 128, FilesFormat.YAML);
    }

    private static void saveEntity(final IXdFileStorage storage, final String id, final String name)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(TX_TIMEOUT);
        final BinFeasEntity entity = new BinFeasEntity(id, 1);
        entity.setName(name);
        storage.save(entity, tx);
        storage.commitTransaction(tx);
    }

    private static BinFeasEntity loadEntity(final IXdFileStorage storage, final String id) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(TX_TIMEOUT);
        final BinFeasEntity loaded = storage.load(BinFeasEntity.class, id, tx);
        storage.commitTransaction(tx);
        return loaded;
    }

    /** The raw {@code cp -r} emulation: the whole tree, the lock file skipped, NO prefix rewrite. */
    private static void rawCopy(final Path source, final Path target) throws Exception {
        try (Stream<Path> walk = Files.walk(source)) {
            for (final Path file : walk.filter(Files::isRegularFile).collect(java.util.stream.Collectors
                    .toList())) {
                if (file.getFileName().toString().equals(".xdstorage.lock")) {
                    continue;
                }
                final Path into = target.resolve(source.relativize(file).toString());
                Files.createDirectories(into.getParent());
                Files.copy(file, into, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** The concatenated content of {@code data/**&#47;*-<id>.yaml} inside the folder, "" when absent. */
    private static String fragmentContent(final Path storageFolder, final String id) throws Exception {
        final Path dataDir = storageFolder.resolve("data").resolve("BinFeasEntity");
        if (!Files.isDirectory(dataDir)) {
            return "";
        }
        final StringBuilder out = new StringBuilder();
        try (Stream<Path> walk = Files.walk(dataDir)) {
            for (final Path file : walk.filter(Files::isRegularFile).collect(java.util.stream.Collectors
                    .toList())) {
                if (file.getFileName().toString().endsWith("-" + id + ".yaml")) {
                    out.append(new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        }
        return out.toString();
    }

    private static void deleteTree(final Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path path : walk.sorted(java.util.Comparator.reverseOrder())
                    .collect(java.util.stream.Collectors.toList())) {
                Files.deleteIfExists(path);
            }
        }
    }

    // ---- pin A: the raw-copy redirect ----

    @Test
    @DisplayName("ПИН A1: cp -r копия без оригинала обслуживает СВОИ записи (red-before: load = null)")
    public void rawCopy_ServesItsOwnRecords_WhenTheOriginalIsGone() throws Exception {
        final Path original = folder.resolve("orig");
        IXdFileStorage storage = open("portrel-a1-" + System.nanoTime(), original);
        saveEntity(storage, "a1", "original-value");
        storage.shutdown();

        final Path copy = folder.resolve("copy");
        rawCopy(original, copy);
        deleteTree(original);   // the redirect source is gone — the copy stands alone

        IXdFileStorage copyStorage = open("portrel-a1-copy-" + System.nanoTime(), copy);
        try {
            final BinFeasEntity loaded = loadEntity(copyStorage, "a1");
            assertNotNull(loaded, "the copy must serve its own records after the original is gone"
                    + " (red-before: the recorded original path resolves nowhere -> null)");
            assertEquals("original-value", loaded.getName(), "the copy serves the copied content");
        } finally {
            copyStorage.shutdown();
        }
    }

    @Test
    @DisplayName("ПИН A2: апдейт через копию не трогает оригинал (red-before: пишет в оригинал)")
    public void copyUpdate_MustNotTouchTheOriginal() throws Exception {
        final Path original = folder.resolve("orig");
        IXdFileStorage storage = open("portrel-a2-" + System.nanoTime(), original);
        saveEntity(storage, "a2", "before");
        storage.shutdown();

        final Path copy = folder.resolve("copy");
        rawCopy(original, copy);   // the original STAYS — the two-writers shape

        IXdFileStorage copyStorage = open("portrel-a2-copy-" + System.nanoTime(), copy);
        try {
            final BinFeasEntity loaded = loadEntity(copyStorage, "a2");
            assertNotNull(loaded, "the copy must resolve the record from its own tree");
            loaded.setName("after");
            final IXdStorageTransaction tx = copyStorage.beginTransaction(TX_TIMEOUT);
            copyStorage.update(loaded, tx);
            copyStorage.commitTransaction(tx);
        } finally {
            copyStorage.shutdown();
        }

        assertEquals("before", fragmentContent(original, "a2").contains("after") ? "touched" : "before",
                "the original's fragment must stay untouched by the copy's update"
                        + " (red-before: the copy writes the original's file)");
        assertTrue(fragmentContent(copy, "a2").contains("after"),
                "the copy's own fragment must carry the update");
    }

    // ---- pin B: the CWD anchor ----

    @Test
    @DisplayName("ПИН B: относительное открытие из другого CWD (child-процесс) — записи разрешаются (red-before: null)")
    public void relativeSpelledFolder_ReopenedFromAnotherWorkingDirectory_ServesRecords() throws Exception {
        final Path workDir = folder.resolve("work");
        Files.createDirectories(workDir);

        // the child: CWD = workDir, opens ./pinb-db (RELATIVE), saves b1, closes
        final String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        final String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        final File childLog = folder.resolve("pinb-child.log").toFile();
        final Process child = new ProcessBuilder(javaBin, "-cp", classpath,
                XdStoragePortrelRelativeFillMain.class.getName())
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(childLog)
                .start();
        assertTrue(child.waitFor(120, TimeUnit.SECONDS), "the fill child must finish");
        assertEquals(0, child.exitValue(), "the fill child must exit cleanly; log: " + childLog);

        // the parent: a DIFFERENT working directory, the same folder by its ABSOLUTE path
        final Path absolute = workDir.resolve("pinb-db");
        IXdFileStorage storage = open("portrel-b-" + System.nanoTime(), absolute);
        try {
            final BinFeasEntity loaded = loadEntity(storage, "b1");
            assertNotNull(loaded, "a relative-spelled folder must serve records after the opening"
                    + " process's CWD is gone (red-before: the CWD-anchored spelling resolves"
                    + " against THIS process's CWD -> null)");
            assertEquals("pinb-fill", loaded.getName());
        } finally {
            storage.shutdown();
        }
    }

    // ---- pin C: the legacy compat chain ----

    @Test
    @DisplayName("ПИН C: легаси-папка (абсолютные написания) переживает переименование родителя (red-before: null)")
    public void legacyFolder_SurvivesItsParentRename() throws Exception {
        final Path base = folder.resolve("legacy");
        final Path db = base.resolve("db");
        IXdFileStorage storage = open("portrel-c-" + System.nanoTime(), db);
        saveEntity(storage, "c1", "legacy-value");
        storage.shutdown();

        final Path movedBase = folder.resolve("legacy2");
        Files.move(base, movedBase);

        IXdFileStorage reopened = open("portrel-c2-" + System.nanoTime(), movedBase.resolve("db"));
        try {
            final BinFeasEntity loaded = loadEntity(reopened, "c1");
            assertNotNull(loaded, "a legacy absolute-spelled folder must keep working after its"
                    + " parent was renamed (the compat chain: read-compat, no loud refusal)");
            assertEquals("legacy-value", loaded.getName());
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("ПИН-хранитель: легаси-папка открывается тем же написанием и работает (зелёный и до, и после)")
    public void legacyFolder_SameSpelling_ReopenKeepsWorking() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = open("portrel-g-" + System.nanoTime(), db);
        saveEntity(storage, "g1", "guard-value");
        storage.shutdown();

        IXdFileStorage reopened = open("portrel-g2-" + System.nanoTime(), db);
        try {
            final BinFeasEntity loaded = loadEntity(reopened, "g1");
            assertNotNull(loaded, "the plain same-spelling reopen must never break");
            assertEquals("guard-value", loaded.getName());
        } finally {
            reopened.shutdown();
        }
    }

    // ---- pin D: the official backupTo copy ----

    @Test
    @DisplayName("ПИН D: backupTo-копия самостоятельна после удаления оригинала (зелёный хранитель)")
    public void backupToCopy_StaysSelfContained_AfterTheOriginalIsGone() throws Exception {
        final Path original = folder.resolve("orig");
        IXdFileStorage storage = open("portrel-d-" + System.nanoTime(), original);
        saveEntity(storage, "d1", "backup-value");
        storage.backupTo(folder.resolve("backup"));   // shuts the storage down by contract

        deleteTree(original);

        IXdFileStorage backupStorage = open("portrel-d-copy-" + System.nanoTime(), folder.resolve("backup"));
        try {
            final BinFeasEntity loaded = loadEntity(backupStorage, "d1");
            assertNotNull(loaded, "the backupTo copy must stay self-contained (the pin guards the"
                    + " property through the storage-relative change)");
            assertEquals("backup-value", loaded.getName());
        } finally {
            backupStorage.shutdown();
        }
    }
}
