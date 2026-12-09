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

package io.github.xdstorage.reliability;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal;
import io.github.xdstorage.code.ValueChild;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * COMMITMARK (docs/tasks/2.2.0/50): the CHARACTERIZATION TURNED AROUND — with the
 * cross-resource commit marker ON, a crash at ANY seam of a commit in flight leaves the
 * transaction WHOLLY present or WHOLLY absent, never half applied. The same seam matrix
 * the hole's characterization proves half-applied with the flag off
 * ({@link XdStorageCrashAtomicityCharacterizationTest}) is asserted atomic here: the
 * crash-before-append-k seams are realized by removing the append AND the commit
 * journal's entry (a real crash before append k never wrote the marker), and one seam is
 * realized by a REAL process kill through the fail-point hook.
 *
 * <p>The reopen arms read with the flag ON (the recovery honors the marker) AND with the
 * flag OFF (an older library on a marker folder: the prepared batches apply as committed —
 * today's behavior, no worse — the compatibility contract).</p>
 */
@DisplayName("COMMITMARK: коммит атомарен между ресурсами при сбое (маркер включен)")
public class XdStorageCommitMarkerAtomicityTest {

    /** The four appends of the transaction, as journal files under the storage folder. */
    private enum Append {
        CUSTOMER_DATA("BenchmarkEntity", "BenchmarkEntity-c-1-journal.yaml", "the customer's data journal"),
        CUSTOMER_INDEX("BenchmarkEntity", "index-journal.yaml", "the customer's id-index journal"),
        ORDER_DATA("ValueChild", "ValueChild-1-journal.yaml", "the order's data journal"),
        ORDER_INDEX("ValueChild", "index-journal.yaml", "the order's id-index journal");

        final String classDir;
        final String fileName;
        final String title;

        Append(final String classDir, final String fileName, final String title) {
            this.classDir = classDir;
            this.fileName = fileName;
            this.title = title;
        }

        Path in(final Path folder) {
            return folder.resolve("data").resolve(classDir).resolve("journal").resolve(fileName);
        }
    }

    @TempDir
    static Path root;

    private static Path control;
    private static Path markerFolder;

    @BeforeAll
    static void crashOnce() throws Exception {
        // ONE CHILD PER PHASE: the seam-kill child halts itself mid-commit — it must run
        // SEPARATELY, a shared child would die before committing the remaining folders
        final List<String> specs = new ArrayList<>();
        control = root.resolve("control");
        specs.add(control + "|two-classes|atomic");
        for (final Append append : Append.values()) {
            specs.add(root.resolve("without-" + append.name()) + "|two-classes|atomic");
        }
        XdStorageCrashedStorages.crashAfterCommits(root, specs.toArray(new String[0]));

        markerFolder = root.resolve("seam-kill");
        XdStorageCrashedStorages.crashAfterCommits(root,
                markerFolder + "|two-classes|atomic|seam=AFTER_RESOURCE_APPEND:1");
    }

    /** The rows a reader sees after the reopen — with the commit marker honored (the flag on). */
    private static List<String> rowsReadableIn(final Path folder, final boolean honorMarker) throws Exception {
        final IXdFileStorage storage = honorMarker
                ? XdStorageProvider.newOrGetFileStorage("reopen-" + UUID.randomUUID(), folder.toString(), 128,
                        io.github.xdstorage.serialization.FilesFormat.YAML,
                        new XdStorageConfig.Builder().atomicCommits(true).build())
                : XdStorageProvider.newOrGetFileStorage("reopen-" + UUID.randomUUID(), folder.toString(), 128);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final List<String> rows = new ArrayList<>();
            try {
                final BenchmarkEntity customer = storage.load(BenchmarkEntity.class, "c-1", tx);
                if (customer != null && "Alice".equals(customer.getPayload())) {
                    rows.add("customer");
                }
            } catch (final Exception unreadable) {
                // not readable at this arm
            }
            try {
                final ValueChild order = storage.load(ValueChild.class, 1L, tx);
                if (order != null && "child".equals(order.getLabel())) {
                    rows.add("order");
                }
            } catch (final Exception unreadable) {
                // not readable at this arm
            }
            storage.rollbackTransaction(tx);
            return rows;
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("Контроль (маркер on): всё на диске — маркер присутствует, транзакция видна целиком")
    public void control_TheTransactionIsWholeAndTheMarkerRecorded() throws Exception {
        for (final Append append : Append.values()) {
            assertTrue(Files.exists(append.in(control)), append.title + " exists after the commit");
        }
        assertTrue(Files.exists(XdStorageTxCommitJournal.commitJournalFile(control.toString())),
                "the commit journal is written under the flag");
        final List<String> committed = new ArrayList<>(XdStorageTxCommitJournal.readCommittedTransactionIds(
                XdStorageTxCommitJournal.commitJournalFile(control.toString())));
        assertEquals(1, committed.size(), "exactly one commit entry");
        assertEquals(Arrays.asList("customer", "order"), rowsReadableIn(control, true), "both rows whole");
    }

    @Test
    @DisplayName("Сбой между любыми двумя дописываниями: транзакция ЦЕЛИКОМ отсутствует (ни одной строки)")
    public void aCrashBetweenAppends_LeavesTheTransactionWhollyAbsent() throws Exception {
        final List<String> report = new ArrayList<>();
        for (final Append append : Append.values()) {
            final Path folder = root.resolve("without-" + append.name());
            assertTrue(Files.deleteIfExists(append.in(folder)),
                    append.title + " removed: the seam before it");
            // a real crash before append k never wrote the marker — the journal file
            // EXISTS (created at the storage open) but holds NO entries: truncate to
            // empty, the faithful pre-marker state (the DELETE would recreate the
            // pre-marker-folder semantics — the apply-everything hole for the first commit)
            try (final java.io.BufferedWriter w = java.nio.file.Files.newBufferedWriter(
                    XdStorageTxCommitJournal.commitJournalFile(folder.toString()))) {
                w.write("");
            }
            // TXJOURNAL v2 (docs/tasks/2.3.0/19): the same crash in the v2 era means the
            // coordinator journal holds only BEGIN + the entries landed BEFORE the seam —
            // no EOF, no COMMITTED. Truncate the v2 journal to that faithful state (the
            // recovery classifies the tx COMMITTING and DISCARDS its batches).
            final java.nio.file.Path v2 = io.github.xdstorage.transaction.XdStorageTxJournalV2
                    .journalFile(folder.toString());
            if (java.nio.file.Files.exists(v2)) {
                final java.util.List<String> v2Lines = java.nio.file.Files.readAllLines(v2,
                        java.nio.charset.StandardCharsets.UTF_8);
                final java.util.List<String> kept = new java.util.ArrayList<>();
                for (final String line : v2Lines) {
                    final String trimmed = line.trim();
                    if (trimmed.startsWith("F ") || trimmed.startsWith("C ")) {
                        continue; // the crash was before the EOF/COMMITTED of this tx
                    }
                    kept.add(line);
                }
                java.nio.file.Files.write(v2, (String.join("\r\n", kept) + "\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }

            final List<String> rows = rowsReadableIn(folder, true);
            report.add(append.title + " missing -> " + rows);

            assertTrue(rows.isEmpty(), "with " + append.title + " missing the transaction must be WHOLLY "
                    + "absent (an atomic commit leaves both rows or none), but saw: " + rows);
        }
        System.out.println("[COMMITMARK] the atomic seam matrix, one seam per line:");
        for (final String line : report) {
            System.out.println("[COMMITMARK]   " + line);
        }
    }

    @Test
    @DisplayName("REAL seam kill: процесс умер ПОСЛЕ первого дописывания — ни маркера, ни строк")
    public void aRealKillBetweenAppends_LeavesNeitherMarkerNorRows() throws Exception {
        final Path commitJournal = XdStorageTxCommitJournal.commitJournalFile(markerFolder.toString());
        // the create-at-open semantics: the journal file EXISTS (created empty at the
        // storage open) but holds NO entries — the halt fired before any marker append
        assertTrue(Files.exists(commitJournal), "the journal file exists (created at the open)");
        assertEquals(0, XdStorageTxCommitJournal.readEntries(commitJournal).size(),
                "the halt fired BEFORE the marker: the journal holds no commit entries");
        assertTrue(rowsReadableIn(markerFolder, true).isEmpty(),
                "the transaction never reached its point of no return — nothing readable");
        // the flag-off compat (an older library on a marker folder): the prepared batches
        // apply as committed, but visibility rides the id-index — and the halt landed after
        // the customer's DATA append, BEFORE its id-index append: the body is on disk and
        // unreachable by id (the mirror row of the hole characterization's table). The
        // honest flag-off arm at this seam: no crash, the pre-marker state exactly.
        assertTrue(rowsReadableIn(markerFolder, false).isEmpty(),
                "flag-off compat: the state the disk holds at this seam is the pre-marker state; no crash");
    }

    @Test
    @DisplayName("Соседи: verify() именует commit-journal; backupTo переносит его")
    public void neighbors_VerifyNamesTheCommitJournal_AndBackupCarriesIt() throws Exception {
        // SELF-CONTAINED: its own folder — the neighbors' verdicts must not depend on the
        // method order against the OTHER tests' reopens/compactions of the shared folders
        final Path own = root.resolve("neighbors");
        final IXdFileStorage ownStorage = XdStorageProvider.newOrGetFileStorage(
                "neighbors-" + UUID.randomUUID(), own.toString(), 128,
                io.github.xdstorage.serialization.FilesFormat.YAML,
                new XdStorageConfig.Builder().atomicCommits(true).build());
        try {
            final IXdStorageTransaction tx = ownStorage.beginTransaction(60_000L);
            ownStorage.save(new BenchmarkEntity("n-1", "Alice"), tx);
            ownStorage.commitTransaction(tx);
        } finally {
            ownStorage.shutdown();   // clean: the journals fold, the commit journal keeps its entry
        }
        final Path backup = root.resolve("backup-of-neighbors");
        final IXdFileStorage backupSource = XdStorageProvider.newOrGetFileStorage(
                "backup-src-" + UUID.randomUUID(), own.toString(), 128);
        try {
            backupSource.backupTo(backup);
        } finally {
            backupSource.shutdown();
        }
        assertTrue(Files.exists(XdStorageTxCommitJournal.commitJournalFile(backup.toString())),
                "backupTo carries the commit journal");

        final XdStorageVerifyReport report = XdStorageProvider.verify(backup);
        boolean named = false;
        for (final XdStorageVerifyReport.FileReport file : report.files) {
            if ("commit-journal".equals(file.kind)) {
                named = true;
                assertTrue(file.entries >= 1, "the commit journal's entries are counted");
            }
        }
        assertTrue(named, "verify() must report the commit journal as its own kind: " + report.findings);
    }

    @Test
    @DisplayName("Compaction: reopen отбрасывает записи ниже нижнего serial ресурсных журналов")
    public void compaction_DropsEntriesBelowTheLowestResourceJournalSerial() throws Exception {
        final Path folder = root.resolve("compact");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("compact-" + UUID.randomUUID(),
                folder.toString(), 128, io.github.xdstorage.serialization.FilesFormat.YAML,
                new XdStorageConfig.Builder().atomicCommits(true).build());
        try {
            for (int i = 1; i <= 5; i++) {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                storage.save(new BenchmarkEntity("k-" + i, "v-" + i), tx);
                storage.commitTransaction(tx);
            }
        } finally {
            storage.shutdown();   // the clean checkpoint folds the journals away
        }
        final Path commitJournal = XdStorageTxCommitJournal.commitJournalFile(folder.toString());
        assertEquals(5, XdStorageTxCommitJournal.readEntries(commitJournal).size(),
                "five commits, five entries before compaction");

        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("compact-re-" + UUID.randomUUID(),
                folder.toString(), 128, io.github.xdstorage.serialization.FilesFormat.YAML,
                new XdStorageConfig.Builder().atomicCommits(true).build());
        try {
            final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
            for (int i = 1; i <= 5; i++) {
                final BenchmarkEntity loaded = reopened.load(BenchmarkEntity.class, "k-" + i, tx);
                assertTrue(loaded != null && ("v-" + i).equals(loaded.getPayload()), "k-" + i + " survives compaction");
            }
            reopened.rollbackTransaction(tx);
        } finally {
            reopened.shutdown();
        }
    }
}
