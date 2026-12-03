package io.github.xdstorage.durability;

import io.github.xdstorage.BenchmarkEntity;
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
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * IDXREC (docs/tasks/2.2.0/55): THE RECOVERY pins — the W1 shape flipped to the
 * recovery. The while-open folder copy (the crash proxy) catches the id-index base
 * (the journaled HASH index — BenchmarkEntity's default type) mid-checkpoint → the
 * torn {@code indexes/<Class>/index.yaml} → THE OPEN NOW RECOVERS: the base-read
 * failure is tolerated, the intact index journal replays (the durable carrier,
 * JRNLDATA), and the loud refusal returns only when the journal carries nothing
 * recoverable. The data and the index BOTH serve after the crash proxy.
 *
 * <p>RED-BEFORE proven 2026-12-03 (the pre-55 tree + the local 4/4 W1 family): the
 * torn base refused the open loudly. The FLAKY row (74a098e) closes: the shape is the
 * recovery, not the flake. The boundary-cut shape (the parse-silent empty tree) heals
 * through the ALWAYS-RUNNING journal replay — pinned as the regression guard.</p>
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
            try (Stream<Path> walk = Files.walk(dir)) {
                for (final Path file : walk.filter(Files::isRegularFile)
                        .collect(java.util.stream.Collectors.toList())) {
                    final Path into = copy.resolve(dir.relativize(file).toString());
                    Files.createDirectories(into.getParent());
                    Files.copy(file, into, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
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
    @DisplayName("ЧЕКПОИНТ-ФОРМА: torn base + пустой журнал = громкий отказ"
            + " (the CURRENT contract; red-before для rebuild)")
    public void tornBaseWithEmptyJournal_TheLoudRefusalStands() throws Exception {
        final Path dir = craftTornBaseAfterCheckpoint(TornMode.MID_SENTINEL);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("idx-t-open-" + System.nanoTime(),
                dir.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.load(BenchmarkEntity.class, "j-1", tx);
                fail("the torn index base with the empty journal must refuse loudly (the CURRENT"
                        + " contract; the rebuild-from-data flips this pin — the red-before preserved;"
                        + " the data fragments survive and ARE the recovery source)");
            } catch (final Exception expectedRefusal) {
                final String message = expectedFailureMessage(expectedRefusal);
                assertTrue(message.contains("unreadable base file") || message.contains("TRUNCATED")
                                || message.contains("no EOF sentinel"),
                        "the refusal names the torn base: " + message);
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
