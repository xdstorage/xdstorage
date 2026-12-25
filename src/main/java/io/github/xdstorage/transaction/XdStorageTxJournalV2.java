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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * TXJOURNAL (docs/tasks/2.3.0/19, TX-JOURNAL-DESIGN.md): the transaction journal
 * FORMAT v2 — the single append-only coordinator log
 * ({@code journal/tx-journal-v2.log}) carrying the transaction state machine:
 *
 * <pre>
 *   XDJ v2                       — the format header (the first line, ever)
 *   B &lt;serial&gt; &lt;txId&gt;            — BEGIN: the commit started; the tx is "committing"
 *   E &lt;txId&gt; &lt;resourceId&gt;        — ENTRY: the resource's phase-1 append landed
 *   F &lt;txId&gt;                     — EOF: every entry of the tx is written
 *   C &lt;serial&gt; &lt;txId&gt;            — COMMITTED: the durable commit point
 * </pre>
 *
 * <p>The COMMITTED is fsynced (durableWrites mode) right after the phase-1 journal
 * flush and BEFORE any base-file mutation of the transaction — the ordering rule
 * that makes the recovery REDO-only: a committed-but-interrupted transaction is
 * finished by the idempotent re-apply (the per-resource replay of its prepared
 * batches, gated by this journal's committed set), a pre-commit crash is the clean
 * discard (its prepared batches are skipped). NO undo records, NO before-images.</p>
 *
 * <p>The interleaved transactions share the one file; every record carries the tx
 * id, so the recovery classifies per transaction regardless of the interleaving.
 * The garbage tail (a torn final record) reads as the discard of that tail — the
 * recovery classifies from the VALID records only. The checkpoint folds the
 * records of the fully-committed-and-applied transactions away and NEVER crosses
 * a {@code committing} transaction (the fold bound = the last COMMITTED).</p>
 *
 * <p>THE FORMAT CONTRACT: the records are space-delimited — the tx ids and the
 * resource ids must not contain spaces (today: the UUID tx ids and the data paths
 * of the house layout — {@code data/<Class>/<Class>-<n>.yaml} — are space-free by
 * construction; a space in an id would break the record parsing).</p>
 *
 * <p>THE FSYNC INTENT: BEGIN and ENTRY appends are deliberately NOT fsynced — a
 * power loss mid-phase-1 loses their lines, the transaction classifies as BEGUN
 * or COMMITTING without COMMITTED, and the recovery discards it; the durable
 * tier is the commit point only.</p>
 */
public final class XdStorageTxJournalV2 {

    /** The journal's own header line (the version discriminator). */
    public static final String HEADER = "XDJ v2";

    /** The journal's file name (the verifier's engine-owned content list). */
    public static final String JOURNAL_NAME = "tx-journal-v2.log";

    /** The journal file's placement: next to the per-resource {@code journal/} dir.
     * @return the journal file
      * @param storageFolder the storage folder
     */
    public static Path journalFile(final String storageFolder) {
        return Paths.get(storageFolder == null ? "." : storageFolder, "journal", JOURNAL_NAME);
    }

    private XdStorageTxJournalV2() {
    }

    /** BEGIN: the commit entered phase 1; the tx is "committing".
     * @param transactionId the transaction ID
      * @param file the file
      * @throws java.io.IOException if the journal file write fails
      * @param commitSerial the commit serial
     */
    public static void begin(final Path file, final long commitSerial, final String transactionId)
            throws IOException {
        append(file, "B " + commitSerial + " " + transactionId);
    }

    /** ENTRY: the named resource's phase-1 append landed (the reference, not the image).
     * @param transactionId the transaction ID
      * @param resourceId the resource ID
      * @throws java.io.IOException if the journal file write fails
      * @param file the file
     */
    public static void entry(final Path file, final String transactionId, final Object resourceId)
            throws IOException {
        append(file, "E " + transactionId + " " + resourceId);
    }

    /**
     * EOF + COMMITTED: every entry is written; the durable commit point. Fsynced in
     * the durableWrites mode — the phase-2 base mutations may only follow this.
      * @param transactionId the transaction ID
      * @param file the journal file to append the EOF and the COMMITTED markers to
      * @param commitSerial the commit serial being finalized
      * @throws java.io.IOException if the journal file write fails
      * @param durable whether the COMMITTED marker must be fsynced
     */
    public static void eofAndCommit(final Path file, final long commitSerial, final String transactionId,
            final boolean durable) throws IOException {
        append(file, "F " + transactionId);
        append(file, "C " + commitSerial + " " + transactionId, durable);
    }

    private static void append(final Path file, final String line) throws IOException {
        append(file, line, false);
    }

    private static void append(final Path file, final String line, final boolean durable) throws IOException {
        final java.io.File parent = file.getParent().toFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot create the tx journal directory " + parent);
        }
        boolean fresh = !Files.exists(file);
        if (fresh) {
            Files.write(file, (HEADER + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE);
            fresh = false;
        }
        Files.write(file, (line + "\n").getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (durable) {
            try (FileChannel channel = FileChannel.open(file,
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                channel.force(true);
            }
        }
    }

    /** The transaction's recovered state. */
    public enum TxState {
        /** The durable commit point present: the replay finishes the apply (REDO). */
        COMMITTED,
        /** The entries/EOF present, no COMMITTED: the prepared batches are DISCARDED. */
        COMMITTING,
        /** Only the BEGIN present: nothing was appended — the clean discard. */
        BEGUN
    }

    /** One classified transaction. */
    public static final class TxRecord {
        /** The transaction ID.
         */
        public final String transactionId;
        /** The state.
         */
        public final TxState state;
        /** The commit serial.
         */
        public final long commitSerial;

        TxRecord(final String transactionId, final TxState state, final long commitSerial) {
            this.transactionId = transactionId;
            this.state = state;
            this.commitSerial = commitSerial;
        }
    }

    /** The classified read: per-transaction states + the committed set + the serials. */
    public static final class Snapshot {
        /** Creates the empty snapshot; {@code readStates} fills it. */
        public Snapshot() {
        }

        /** Transactions.
         */
        public final Map<String, TxRecord> transactions = new HashMap<>();
        /** Committed transaction ids.
         */
        public final Set<String> committedTransactionIds = new HashSet<>();
        /** The valid-record count (the garbage tail after the last valid record is not counted). */
        public int validRecords;
    }

    /**
     * Classifies the journal: COMMITTED for the txs with the durable C record;
     * COMMITTING for the txs with the entries/EOF but no C; BEGUN for the
     * BEGIN-only txs. The torn trailing record (no newline, a partial line) reads
     * as nothing — the classification uses the VALID prefix only.
      * @return the read states
      * @param file the file
      * @throws java.io.IOException if the journal file write fails
     */
    public static Snapshot readStates(final Path file) throws IOException {
        final Snapshot snapshot = new Snapshot();
        if (!Files.exists(file)) {
            return snapshot;
        }
        final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (final String raw : lines) {
            final String line = raw.trim();
            if (line.isEmpty() || line.equals(HEADER) || line.startsWith("#")) {
                continue;
            }
            final String[] parts = line.split(" ");
            try {
                if (parts[0].equals("B") && parts.length >= 3) {
                    snapshot.transactions.put(parts[2], new TxRecord(parts[2], TxState.BEGUN,
                            Long.parseLong(parts[1])));
                    ++snapshot.validRecords;
                } else if (parts[0].equals("E") && parts.length >= 3) {
                    final TxRecord current = snapshot.transactions.get(parts[1]);
                    if (current != null && current.state == TxState.BEGUN) {
                        snapshot.transactions.put(parts[1], new TxRecord(parts[1], TxState.COMMITTING,
                                current.commitSerial));
                    }
                    ++snapshot.validRecords;
                } else if (parts[0].equals("F") && parts.length >= 2) {
                    final TxRecord current = snapshot.transactions.get(parts[1]);
                    if (current != null && current.state == TxState.COMMITTING) {
                        snapshot.transactions.put(parts[1], new TxRecord(parts[1], TxState.COMMITTING,
                                current.commitSerial));
                    }
                    ++snapshot.validRecords;
                } else if (parts[0].equals("C") && parts.length >= 3) {
                    final long serial = Long.parseLong(parts[1]);
                    final TxRecord current = snapshot.transactions.get(parts[2]);
                    snapshot.transactions.put(parts[2], new TxRecord(parts[2], TxState.COMMITTED, serial));
                    snapshot.committedTransactionIds.add(parts[2]);
                    ++snapshot.validRecords;
                }
            } catch (final NumberFormatException tornTail) {
                break; // the torn tail: the valid prefix only
            }
        }
        return snapshot;
    }

    /**
     * THE CHECKPOINT FOLD (W-4c): drops the records of the transactions that are
     * COMMITTED and whose commit serial is below {@code lowestSerialStillNeeded}
     * (the applied-and-folded); a {@code committing} transaction's records ALWAYS
     * survive (the fold never crosses the last COMMITTED into an unfinished tx).
     * Runs at the open, single-threaded, before any transaction is admitted.
     *
     * @return the removed record count
      * @param lowestSerialStillNeeded the lowest serial still needed
      * @param file the file
      * @throws java.io.IOException if the journal file write fails
     */
    public static int foldPastCommitted(final Path file, final long lowestSerialStillNeeded)
            throws IOException {
        final Snapshot snapshot = readStates(file);
        final Set<String> folded = new HashSet<>();
        for (final TxRecord record : snapshot.transactions.values()) {
            if (record.state == TxState.COMMITTED && record.commitSerial < lowestSerialStillNeeded) {
                folded.add(record.transactionId);
            }
        }
        if (folded.isEmpty()) {
            return 0;
        }
        final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        final List<String> kept = new java.util.ArrayList<>();
        int removed = 0;
        for (final String raw : lines) {
            final String line = raw.trim();
            if (line.equals(HEADER) || line.isEmpty() || line.startsWith("#")) {
                kept.add(raw);
                continue;
            }
            final String[] parts = line.split(" ");
            // B and C carry <serial> <txId> (the tx id in parts[2]); E and F carry
            // <txId> first (parts[1])
            final String txId = (parts[0].equals("B") || parts[0].equals("C")) ? (parts.length >= 3
                    ? parts[2] : "") : (parts.length >= 2 ? parts[1] : "");
            if (folded.contains(txId)) {
                ++removed;
                continue;
            }
            kept.add(raw);
        }
        Files.write(file, (String.join("\n", kept) + "\n").getBytes(StandardCharsets.UTF_8));
        return removed;
    }
}
