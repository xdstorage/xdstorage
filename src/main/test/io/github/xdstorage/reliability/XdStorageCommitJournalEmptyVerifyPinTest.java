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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * COMMITMARK/AGELIFE-57 FINDING #2 (docs/tasks/2.2.0/57): verify reported COMMIT JOURNAL
 * TORN on a healthy REOPENED folder. THE MECHANICS: the clean shutdown folds the
 * per-resource journals away; the next open's commit-journal compaction finds nothing
 * retaining a serial and rewrites {@code tx-commit.yaml} to the DESIGNED EMPTY form
 * (the {@code createEmpty} shape — "the marker-era storage, nothing retained"; the
 * recovery reads it as no markers, and nothing is prepared — the batches folded with
 * the resource journals). The verifier's sentinel check treated the contentless journal
 * as a torn tail. Red-before proven 2026-12-04 (the AGELIFE script tripped the shape
 * end-to-end; the CONTRACT pin never saw it because it verifies WITHOUT a reopen).
 *
 * <p>THE CONTRACT AFTER: an EMPTY (contentless) commit journal = the retained-nothing
 * state, OK. A journal with ANY content whose last block lacks the EOF sentinel = torn
 * (the interrupted-marker semantics stand).</p>
 */
@DisplayName("COMMITMARK/57: пустой tx-commit.yaml = удержано-ничего, не torn")
public class XdStorageCommitJournalEmptyVerifyPinTest {

    @TempDir
    Path folder;

    private Path fillAndClose(final String tag) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cj-w-" + tag + "-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new BenchmarkEntity("cj-1", "alpha"), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    private static boolean hasTornFinding(final XdStorageVerifyReport report) {
        for (final String finding : report.findings) {
            if (finding.contains("COMMIT JOURNAL TORN")) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("переоткрытая папка: компакция опустошила журнал — verify ЧИСТ (the fix)")
    public void reopenedFolder_TheCompactedEmptyJournal_VerifiesClean() throws Exception {
        final Path db = fillAndClose("reopen");
        final Path journal = db.resolve("tx-commit.yaml");
        assertTrue(Files.exists(journal), "the marker-era folder carries the commit journal");
        assertTrue(Files.size(journal) > 0L, "the write session appended the marker");
        // THE REOPEN + A READ: the commit journal is read (and compacted) at the first
        // resource USE — the compaction drops every marker (the clean shutdown folded
        // the resource journals — nothing retains a serial) and rewrites the file
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("cj-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            assertTrue(storage.load(BenchmarkEntity.class, "cj-1", tx) != null,
                    "the reopened folder serves its record");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        assertEquals(0L, Files.size(journal),
                "the open-time compaction empties the journal (the designed createEmpty shape"
                        + " — the compaction contract is KEPT, not changed)");
        // THE FIXED CONTRACT: the empty journal = the retained-nothing state, not torn
        final XdStorageVerifyReport report = XdStorageProvider.verify(db.toFile());
        assertTrue(!hasTornFinding(report),
                "the empty commit journal is the designed retained-nothing state: " + report.findings);
        assertEquals(XdStorageVerifyReport.Verdict.OK, report.verdict,
                "the healthy reopened folder verifies OK: " + report.findings);
    }

    @Test
    @DisplayName("формы: 0 байт и пробельный = OK; непустой без сентинела = torn (контракт сохранён)")
    public void journalForms_EmptyAccepted_TornTailStillReported() throws Exception {
        final Path db = fillAndClose("forms");
        final Path journal = db.resolve("tx-commit.yaml");

        // the compaction's 0-byte form
        Files.write(journal, new byte[0]);
        XdStorageVerifyReport report = XdStorageProvider.verify(db.toFile());
        assertTrue(!hasTornFinding(report), "the 0-byte journal is not torn: " + report.findings);

        // the blank form (the whitespace-only content)
        Files.write(journal, "   \n\n".getBytes(StandardCharsets.UTF_8));
        report = XdStorageProvider.verify(db.toFile());
        assertTrue(!hasTornFinding(report), "the blank journal is not torn: " + report.findings);

        // THE CONTRACT KEPT: a NON-empty journal whose last block lacks the sentinel = torn
        Files.write(journal, "- commit:\n    serial: 2\n    tx: 'unterminated'\n".getBytes(StandardCharsets.UTF_8));
        report = XdStorageProvider.verify(db.toFile());
        assertTrue(hasTornFinding(report),
                "a non-empty journal without the sentinel stays torn (the interrupted-marker"
                        + " semantics stand): " + report.findings);
    }
}
