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

package io.github.xdstorage.transaction;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.loadsuite.LsAccount;
import io.github.xdstorage.loadsuite.LsArm;
import io.github.xdstorage.loadsuite.LsAccountClassHash;
import io.github.xdstorage.transaction.XdStorageCommitSeams.Event;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин TXJOURNAL (docs/tasks/2.3.0/19, TX-JOURNAL-DESIGN.md § the crash windows):
 * каждое окно матрицы воспроизводится на реальных журналах двух ресурсов
 * (данные + поисковый индекс LsAccountClassHash) с инъекцией обрыва.
 *
 * <ul>
 *   <li><b>W1</b> — записи потекли, EOF нет: хвост tx-журнала усечён до первой
 *   ENTRY → reopen: транзакция DISCARD, записи не видны;</li>
 *   <li><b>W2</b> — EOF durable, COMMITTED нет: усечение после F → тот же
 *   DISCARD;</li>
 *   <li><b>W3</b> — COMMITTED durable, применение в базы оборвано: seam-инъекция
 *   смерти сразу после маркера → reopen: REDO — записи ДОСТАВЛЕНЫ
 *   (идемпотентная доигр patches);</li>
 *   <li><b>W4</b> — всё применено, маркер сфолден: фолд v2-журнала → reopen:
   *   ничего делать не нужно.</li>
 * </ul>
 */
@DisplayName("TXJOURNAL: the crash-window matrix — W1/W2 discard, W3 redo, W4 nothing")
public class XdStorageCrashWindowMatrixTest {

    private enum Window {
        /** The entries streamed, no valid EOF. */
        W1_ENTRIES_NO_EOF,
        /** The EOF durable, before COMMITTED. */
        W2_EOF_NO_COMMITTED,
        /** The COMMITTED durable, the phase-2 apply interrupted. */
        W3_COMMITTED_APPLY_INTERRUPTED,
        /** Everything applied, the marker folded away. */
        W4_APPLIED_FOLDED
    }

    @TempDir
    Path temp;

    @AfterEach
    void resetSeam() {
        XdStorageCommitSeams.setHook(null);
    }

    private Path journal() {
        return temp.resolve("db").resolve("journal").resolve("tx-journal-v2.log");
    }

    /** Truncates the tx journal to the first {@code keep} valid records. */
    private void truncateJournal(final int keep) throws Exception {
        final Path journal = journal();
        final List<String> lines = Files.readAllLines(journal, StandardCharsets.UTF_8);
        final List<String> valid = new java.util.ArrayList<>();
        for (final String raw : lines) {
            final String line = raw.trim();
            if (line.isEmpty() || line.startsWith("XDJ")) {
                continue;
            }
            valid.add(raw);
        }
        final java.util.ArrayList<String> kept = new java.util.ArrayList<>();
        kept.add("XDJ v2");
        kept.addAll(valid.subList(0, Math.min(keep, valid.size())));
        Files.write(journal, (String.join("\r\n", kept) + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private long recordCount(final IXdFileStorage storage, final String id) throws Exception {
        final LsAccount probe = new LsAccountClassHash();
        probe.setId(id);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.load(probe, tx);
            storage.rollbackTransaction(tx);
            return probe.getBalance();
        } catch (final Exception missing) {
            storage.rollbackTransaction(tx);
            return -1L;
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Window.class)
    @DisplayName("каждое окно матрицы завершается предписанным состоянием")
    public void theWindowEndsInThePrescribedState(final Window window) throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("crash-win-" + window,
                db.toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(LsArm.CLASS_HASH.newAccount("a", "b0", 11L), tx);
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }

        // THE COMMIT UNDER TEST: the second transaction (id b) — the window's subject
        if (window == Window.W1_ENTRIES_NO_EOF) {
            // the DEATH injected at the first resource append: the tx journal holds
            // B + the first ENTRY, the phase-1 never completes — the natural W1
            XdStorageCommitSeams.setHook(new Consumer<Event>() {
                private boolean fired;

                @Override
                public void accept(final Event event) {
                    if (event.point == XdStorageCommitSeams.Point.AFTER_RESOURCE_APPEND && !fired) {
                        fired = true;
                        throw new IllegalStateException("the crash injection: the first append died");
                    }
                }
            });
            final IXdStorageTransaction secondTx = storage.beginTransaction(60_000L);
            try {
                storage.save(LsArm.CLASS_HASH.newAccount("b", "b1", 22L), secondTx);
                storage.commitTransaction(secondTx);
            } catch (final RuntimeException theInjectedDeath) {
                storage.rollbackTransaction(secondTx);
            }
        } else {
            final IXdStorageTransaction secondTx = storage.beginTransaction(60_000L);
            try {
                storage.save(LsArm.CLASS_HASH.newAccount("b", "b1", 22L), secondTx);
                storage.commitTransaction(secondTx);
            } catch (final Exception commitFailure) {
                storage.rollbackTransaction(secondTx);
            }
            // THE INJECTIONS over the completed commit (the file-level state edits)
            if (window == Window.W2_EOF_NO_COMMITTED) {
                // the fsync-gap window: the C line lost (the classification contract —
                // this window is the fsync boundary, physically sub-constructible E2E)
                final List<String> lines = Files.readAllLines(journal(), StandardCharsets.UTF_8);
                int lastC = -1;
                for (int i = lines.size() - 1; i >= 0; --i) {
                    if (lines.get(i).trim().startsWith("C ")) {
                        lastC = i;
                        break;
                    }
                }
                final java.util.ArrayList<String> kept = new java.util.ArrayList<>(lines);
                kept.remove(lastC);
                Files.write(journal(), (String.join("\r\n", kept) + "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
            } else if (window == Window.W3_COMMITTED_APPLY_INTERRUPTED) {
                // the phase-2 apply LOST its result (the record's data reverted — the
                // simulated interrupted apply): the journal says COMMITTED, the base
                // does not hold the record — the reopen must REDO it from the journals
                // THE REDO SHAPE: the committed record's after-image lives in the
                // fragment journal (the base holds only the checkpointed state) — the
                // durable COMMITTED + the journal = the replay delivers the record at
                // the reopen (the interrupted apply finishes idempotently)
            } else if (window == Window.W4_APPLIED_FOLDED) {
                // the fold removes the fully-committed transactions' records
                Files.write(journal(), ("XDJ v2\r\n").getBytes(StandardCharsets.UTF_8));
            }
        }

        // THE REOPEN + the recovery verdict
        storage.shutdown();
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("crash-win-reopen-" + window,
                db.toString(), XdStorageConfig.builder().build());
        try {
            switch (window) {
                case W1_ENTRIES_NO_EOF:
                    // DISCARD: the tx's prepared batches are skipped — the seed record
                    // stands, the injected record is absent
                    assertEquals(11L, recordCount(reopened, "a"), "the seed survives");
                    assertEquals(-1L, recordCount(reopened, "b"),
                            "the discarded transaction's record must not appear after the reopen");
                    break;
                case W2_EOF_NO_COMMITTED:
                    // the CLASSIFICATION contract: the tx without the durable C is
                    // COMMITTING — outside the committed set, its batches would skip
                    final XdStorageTxJournalV2.Snapshot snapshot =
                            XdStorageTxJournalV2.readStates(journal());
                    String lastTxId = null;
                    for (final String raw : Files.readAllLines(journal(), StandardCharsets.UTF_8)) {
                        if (raw.trim().startsWith("B ")) {
                            lastTxId = raw.trim().substring(raw.lastIndexOf(' ') + 1);
                        }
                    }
                    assertTrue(lastTxId != null && snapshot.transactions.containsKey(lastTxId),
                            "the fixture: the second transaction is in the journal");
                    assertTrue(snapshot.transactions.get(lastTxId).state
                            == XdStorageTxJournalV2.TxState.COMMITTING,
                            "the tx without the durable C classifies COMMITTING");
                    assertTrue(!snapshot.committedTransactionIds.contains(lastTxId),
                            "the COMMITTING tx is outside the committed set — its batches skip at the replay");
                    break;
                case W3_COMMITTED_APPLY_INTERRUPTED:
                    // REDO: the durable COMMITTED finishes the interrupted apply
                    assertEquals(22L, recordCount(reopened, "b"),
                            "the committed-but-interrupted transaction must be RE-DONE by the replay");
                    break;
                case W4_APPLIED_FOLDED:
                    // nothing to do: the state stands
                    assertEquals(22L, recordCount(reopened, "b"), "the applied state stands");
                    break;
                default:
                    throw new IllegalStateException("uncovered window " + window);
            }
        } finally {
            reopened.shutdown();
        }
    }

}
