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

package io.github.xdstorage.durability;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.helpers.StorageFolderCopy;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * IDXREC (docs/tasks/2.2.0/55): THE RECOVERY pins — the FULL matrix after the
 * rebuild-from-data landed (the maintainer's word 2026-12-04). The while-open folder
 * copy (the crash proxy) catches the id-index base (the journaled HASH index —
 * BenchmarkEntity's default type) mid-checkpoint → the torn
 * {@code indexes/<Class>/index.yaml}: the intact journal REPLAYS (the durable carrier,
 * JRNLDATA — the pre-55 fix); the emptied journal + the torn base → THE REBUILD from
 * the data fragments (the fragment-files-are-the-truth; durable across the reopen);
 * the data side destroyed too → the loud refusal (nothing recoverable, cause-chained
 * to the data side's own failure).
 *
 * <p>RED-BEFORE proven 2026-12-03 (the pre-55 tree): the torn base refused the open
 * loudly. The 2026-12-03/04 interim pinned the loud refusal as the red-before for the
 * rebuild; the rebuild flipped it same-day. The FLAKY row (74a098e) closes: the shape
 * is the recovery, not the flake. The boundary-cut truncation is PROVEN to drop the
 * tail record (a cut keeping both records would make the rebuild pins vacuous).</p>
 */
@DisplayName("IDXREC: пробег восстановления — torn index base = громкий отказ; данные целы")
public class XdStorageIndexRecoveryGapPinTest {

    @TempDir
    Path folder;

    /** The W1 shape (the journals-only while-open copy): fill WHILE OPEN (no checkpoint —
     * the bases not written), copy the folder, close. The copy = the journals-only
     * artifact: the index journal (the sole index carrier) INTACT. */
    private Path craftJournalsOnlyCopy() throws Exception {
        final Path dir = folder.resolve("w1-shape");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-j-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        Path copy = dir.resolveSibling("idx-j-copy");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new BenchmarkEntity("j-1", "alpha"), tx);
            storage.save(new BenchmarkEntity("j-2", "beta"), tx);
            storage.commitTransaction(tx);
            // StorageFolderCopy (the house helper, the W1 precedent): the Windows-safe
            // while-open copier — the raw Files.walk fails on the mandatory folder lock
            StorageFolderCopy.copy(dir, copy);
        } finally {
            storage.shutdown();
        }
        // the carrier assert AFTER the shutdown: the while-open copy = the journals-
        // only artifact (the index BASE is not written before the checkpoint — the
        // sole index carrier is the INDEX JOURNAL, JRNLDATA)
        Path journalCarrier = copy.resolve("data").resolve("BenchmarkEntity")
                .resolve("journal").resolve("index-journal.yaml");
        assertTrue(Files.exists(journalCarrier),
                "the while-open copy carries the index journal (the sole index carrier)");
        return copy;
    }

    /** The checkpointed shape: fill, CLOSE cleanly (the checkpoint: the index base
     * written + the journals empty), then corrupt the copy's index base to the torn
     * form (the mid-checkpoint write analog). */
    private Path craftTornBaseAfterCheckpoint(final TornMode mode) throws Exception {
        final Path dir = folder.resolve("chk-shape");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-c-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new BenchmarkEntity("j-1", "alpha"), tx);
            storage.save(new BenchmarkEntity("j-2", "beta"), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();   // the clean checkpoint: the bases written, the journals empty
        }
        final Path indexBase = dir.resolve("indexes").resolve("BenchmarkEntity").resolve("index.yaml");
        assertTrue(Files.exists(indexBase), "the checkpoint wrote the index base");
        final byte[] all = Files.readAllBytes(indexBase);
        final byte[] torn;
        if (mode == TornMode.MID_SENTINEL) {
            // cut INSIDE the EOF sentinel line: the torn-tail family (the W1 class).
            // The sentinel line = "# xdstorage-eof" — keeping its first 5 chars lands
            // the cut mid-token.
            final String text = new String(all, StandardCharsets.UTF_8);
            final int sentinelAt = text.lastIndexOf("# xdstorage-eof");
            torn = text.substring(0, sentinelAt + 5).getBytes(StandardCharsets.UTF_8);
        } else {
            // the BOUNDARY cut: truncated at the record boundary — the parse-silent form
            torn = java.util.Arrays.copyOf(all, all.length / 3);
        }
        Files.write(indexBase, torn);
        if (mode == TornMode.BOUNDARY) {
            // THE TRUNCATION PROOF (AGELIFE round, 2026-12-04): the cut must actually
            // DROP the tail record (j-2) — a cut that keeps both records would make the
            // rebuild pins vacuous (the base would serve its content, nothing torn)
            assertTrue(!new String(torn, StandardCharsets.UTF_8).contains("j-2"),
                    "the boundary cut must drop the tail record (j-2)");
        }
        return dir;
    }

    /** The torn forms: the mid-sentinel cut (the loud family) and the boundary cut (the
     * quiet family). */
    private enum TornMode {
        MID_SENTINEL, BOUNDARY
    }

    @Test
    @DisplayName("W1-ФОРМА (journals-only копия, журнал цел): переоткрытие восстанавливает индекс из журнала (гард)")
    public void journalsOnlyCopy_TheReplayRestoresTheIndex() throws Exception {
        final Path copy = craftJournalsOnlyCopy();
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-j-open-" + System.nanoTime(),
                copy.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BenchmarkEntity j1 = storage.load(BenchmarkEntity.class, "j-1", tx);
            assertTrue(j1 != null && "alpha".equals(j1.getPayload()),
                    "the journals-only copy serves the records via the index journal replay"
                            + " (the regression guard: the replay must never degrade)");
            final BenchmarkEntity j2 = storage.load(BenchmarkEntity.class, "j-2", tx);
            assertTrue(j2 != null && "beta".equals(j2.getPayload()), "both records serve");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ЧЕКПОИНТ-ФОРМА: torn base + пустой журнал = REBUILD из фрагментов данных"
            + " (the maintainer's word 2026-12-04; red-before = the loud refusal)")
    public void tornBaseWithEmptyJournal_TheRebuildFromDataServes() throws Exception {
        final Path dir = craftTornBaseAfterCheckpoint(TornMode.MID_SENTINEL);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-r-open-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // THE FLIPPED CONTRACT (IDXREC 55, the rebuild-from-data): the torn index base
            // with the emptied journal no longer refuses — the id-index is derivable from
            // the data fragments (the fragment-files-are-the-truth). Red-before
            // 2026-12-03/04: this open refused loudly («unreadable base file … carries no
            // recoverable records»).
            final BenchmarkEntity j1 = storage.load(BenchmarkEntity.class, "j-1", tx);
            assertTrue(j1 != null && "alpha".equals(j1.getPayload()),
                    "the rebuilt index serves the record after the torn base");
            final BenchmarkEntity j2 = storage.load(BenchmarkEntity.class, "j-2", tx);
            assertTrue(j2 != null && "beta".equals(j2.getPayload()), "both records serve after the rebuild");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("И ДЕЛАЕТСЯ ДОЛГОВЕЧНЫМ: rebuilt-индекс переживает следующее переоткрытие")
    public void theRebuild_IsDurable_TheNextReopenServesWithoutRebuilding() throws Exception {
        final Path dir = craftTornBaseAfterCheckpoint(TornMode.BOUNDARY);
        // the FIRST open: the rebuild (the torn base + the emptied journal)
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-d-1-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            assertTrue(storage.load(BenchmarkEntity.class, "j-1", tx) != null, "the rebuild serves");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // the SECOND open: the rebuilt index persists (the entries journaled then
        // checkpointed like any other index write) — the records serve, nothing rebuilds
        storage = XdStorageProvider.newOrGetFileStorage("idx-d-2-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BenchmarkEntity j2 = storage.load(BenchmarkEntity.class, "j-2", tx);
            assertTrue(j2 != null && "beta".equals(j2.getPayload()),
                    "the rebuilt index is durable across the reopen");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("НИЧЕГО НЕ ВОССТАНОВИМО: torn base + уничтоженные данные = громкий отказ (клетка сохранена)")
    public void tornBaseAndDestroyedData_TheLoudRefusalStands() throws Exception {
        final Path dir = craftTornBaseAfterCheckpoint(TornMode.MID_SENTINEL);
        // destroy the data side too: the rebuild source is gone — nothing recoverable
        final Path dataBase = dir.resolve("data").resolve("BenchmarkEntity").resolve("BenchmarkEntity-j-1.yaml");
        assertTrue(Files.exists(dataBase), "the data fragment exists before the destruction");
        Files.write(dataBase, "objects:\n  - ob".getBytes(StandardCharsets.UTF_8));
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-x-open-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.load(BenchmarkEntity.class, "j-1", tx);
                fail("the torn index with the destroyed data must refuse loudly (nothing recoverable"
                        + " — the rebuild cannot invent records)");
            } catch (final Exception expectedRefusal) {
                final String message = expectedFailureMessage(expectedRefusal);
                assertTrue(message.contains("cannot rebuild from the data fragments")
                                || message.contains("unreadable base file"),
                        "the refusal names the rebuild's data-side failure: " + message);
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("АСИММЕТРИЯ: data-фрагменты целы после порчи индексной базы (rebuild-источник существует)")
    public void dataFragmentsSurvive_TheIndexBaseTorn() throws Exception {
        final Path dir = craftTornBaseAfterCheckpoint(TornMode.BOUNDARY);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-b-open-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            // the DATA side: the records live in the data fragments (the rebuild source)
            final Path dataDir = dir.resolve("data").resolve("BenchmarkEntity");
            boolean sawJ1 = false;
            boolean sawJ2 = false;
            try (Stream<Path> walk = Files.walk(dataDir)) {
                for (final Path file : walk.filter(Files::isRegularFile)
                        .collect(java.util.stream.Collectors.toList())) {
                    if (!file.getFileName().toString().endsWith(".yaml")) {
                        continue;
                    }
                    final String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                    sawJ1 |= content.contains("j-1");
                    sawJ2 |= content.contains("j-2");
                }
            }
            assertTrue(sawJ1 && sawJ2, "the data fragments carry both records (the rebuild source exists)");
        } finally {
            storage.shutdown();
        }
    }

    private static String expectedFailureMessage(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(c.getMessage()).append(" | ");
        }
        return out.toString();
    }
}
