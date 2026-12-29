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

package io.github.xdstorage.serialization.yaml;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * COMMITMARK (docs/tasks/2.2.0/50, docs/analysis/COMMIT_ATOMICITY_DESIGN.md option A): the
 * cross-resource commit journal — ONE durable point of no return per commit. A commit's
 * phase 1 appends every touched resource's batch as today; when the LAST append has
 * returned, ONE record is appended here — {@code <folder>/tx-commit.yaml} — and that
 * append is the commit point. Recovery reads this file once per open into the set of
 * committed transactions; a resource's replay applies a batch whose trailer names a
 * transaction only when that transaction is in the set (a prepared batch of a transaction
 * that never reached its marker is skipped and counted).
 *
 * <p>File format (append-only, one block per commit, the plain EOF sentinel closes it):
 * <pre>
 * - commit:
 *     serial: 17
 *     tx: '7d1c3a52-…'
 * # xdstorage-eof
 * </pre>
 * A torn tail (a block without its sentinel — a crash mid-append of the marker itself)
 * is discarded with a WARN on read: the transaction never reached its point of no
 * return. Compaction rewrites the file without every entry whose serial is below the
 * lowest serial still present in any resource journal of the folder (the task-06 batch
 * trailers make that a scan of comment lines); journals without trailers block
 * compaction (they report no serials — the caller keeps everything).
 *
 * <p>An older library ignores the file entirely — and, having no marker, replays
 * prepared batches as committed (today's behavior, no worse). Engine-internal — not
 * part of the public API.</p>
 */
public final class XdStorageTxCommitJournal {

    private static final Logger log = LoggerFactory.getLogger(XdStorageTxCommitJournal.class);

    /** The commit journal's file name at the storage folder root. */
    public static final String COMMIT_JOURNAL_FILE = "tx-commit.yaml";

    /** The record block's opener. */
    private static final String RECORD_OPEN = "- commit:";

    /** The plain EOF sentinel — the same one the resource journals close their batches with. */
    private static final String EOF_SENTINEL = XdStorageYamlTokenizer.EOF_SENTINEL_LINE;

    private XdStorageTxCommitJournal() {
    }

    /**
     * The commit journal ({@code tx-commit.yaml}) accessor and parser: the paths, the
     * committed-transaction ids, the compaction entries, the per-resource serial
     * trailers — everything the commit-marker and compaction machinery needs.
     *
     * @param storageFolder the storage folder root (any spelling)
     * @return the commit journal's path inside that folder
     */
    public static Path commitJournalFile(final String storageFolder) {
        return java.nio.file.Paths.get(storageFolder, COMMIT_JOURNAL_FILE);
    }

    /**
     * Creates the commit journal EMPTY — the marker-era marker (the storage open). The
     * empty file distinguishes "the marker-era storage, nothing committed yet" (the
     * prepared batches are skipped — the atomicity holds for the very first commit)
     * from "the pre-marker folder" (the absent file — the legacy replays apply
     * everything). Idempotent: an existing journal is left untouched.
     *
     * @param file the commit journal path
     * @throws IOException when the file cannot be created
     */
    public static void createEmpty(final Path file) throws IOException {
        if (Files.exists(file)) {
            return;
        }
        if (Files.notExists(file.getParent())) {
            Files.createDirectories(file.getParent());
        }
        Files.createFile(file);
        XdStorageYamlCommitJournal.appendStateOf(file)[0] = 0L;   // task 24: the created file is tracked
    }

    /**
     * Appends ONE commit record — the durable point of no return of the transaction. The
     * append (and the fsync under {@code durable}) completes BEFORE phase 2 runs and
     * before {@code commit()} returns.
     *
     * @param file       the commit journal path ({@link #commitJournalFile})
     * @param serial     the commit's serial (the R-45 commit order; must be &gt; 0)
     * @param transactionId the committing transaction's id (the identity the replays match
     *                   batch trailers against)
     * @param durable    {@code true} to fsync the append — the marker is the durability
     *                   point of the whole transaction when {@code durableWrites} is on
     * @throws IOException when the file cannot be appended to
     */
    public static void appendCommitMarker(final Path file, final long serial, final String transactionId,
                                          final boolean durable) throws IOException {
        final StringBuilder block = new StringBuilder();
        block.append(RECORD_OPEN).append('\n');
        block.append("    serial: ").append(serial).append('\n');
        block.append("    tx: '").append(transactionId).append("'\n");
        block.append(EOF_SENTINEL).append('\n');
        // task 24 (JOURNALAPPEND): the marker append rides the shared append-state cache —
        // mkdirs-once + prime-or-create once, then the no-create append (the externally
        // deleted marker file = the loud refusal, never a silent recreate)
        final byte[] bytes = block.toString().getBytes(StandardCharsets.UTF_8);
        try (java.nio.channels.FileChannel channel = XdStorageYamlCommitJournal.openAppend(file)) {
            channel.write(java.nio.ByteBuffer.wrap(bytes));
            if (durable) {
                // THE durability point of the whole transaction: the marker's fsync
                // completes before phase 2 runs and before commit() returns
                channel.force(true);
            }
        }
        XdStorageYamlCommitJournal.appendStateOf(file)[0] += bytes.length;
    }

    /**
     * Reads the commit journal into the set of committed transaction ids. A torn tail (a
     * final block without its sentinel — the marker's own append was interrupted) is
     * discarded with a WARN: the transaction it names never reached its point of no
     * return. A missing file yields an empty set (every journal written before the
     * marker, and folders written with the flag off).
     *
     * @param file the commit journal path
     * @return the committed transaction ids, in file order (a {@code LinkedHashSet} — the
     *         callers only need membership)
     * @throws java.io.IOException when the journal cannot be read
     */
    public static Set<String> readCommittedTransactionIds(final Path file) throws IOException {
        if (Files.notExists(file)) {
            return Collections.emptySet();
        }
        final Set<String> committed = new LinkedHashSet<>();
        String pendingTx = null;
        long pendingSerial = 0L;
        boolean pendingComplete = false;
        try (BufferedReader reader = io.github.xdstorage.utils.XdStorageTextDecode
                .openTextReader(file.toFile())) { // UTF8COLD 63
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (trimmed.equals(EOF_SENTINEL) || trimmed.equals("# " + XdStorageYamlTokenizer.EOF_SENTINEL_KEY)) {
                    if (pendingTx != null) {
                        committed.add(pendingTx);
                        pendingTx = null;
                        pendingSerial = 0L;
                    }
                    pendingComplete = true;
                    continue;
                }
                if (trimmed.equals(RECORD_OPEN)) {
                    pendingTx = null;
                    pendingSerial = 0L;
                    pendingComplete = false;
                    continue;
                }
                if (pendingTx == null && pendingSerial == 0L && !pendingComplete) {
                    // a block we have not opened — damage; the marker format has no other
                    // record kinds, treat the rest as a torn tail below
                }
                if (trimmed.startsWith("tx:")) {
                    pendingTx = unquote(trimmed.substring(3).trim());
                } else if (trimmed.startsWith("serial:")) {
                    try {
                        pendingSerial = Long.parseLong(trimmed.substring(7).trim());
                    } catch (final NumberFormatException ignored) {
                        pendingSerial = 0L;
                    }
                }
            }
        }
        if (pendingTx != null) {
            // a final block without its sentinel — the marker append was interrupted
            log.warn("commit journal {} ends in a TORN TAIL: transaction {} (serial {}) has no EOF sentinel — "
                    + "the marker append was interrupted; the transaction never reached its point of no return, "
                    + "its prepared batches will be skipped", file, pendingTx, pendingSerial);
        }
        return committed;
    }

    /** Strips the YAML single/double quoting around a scalar value. */
    private static String unquote(final String value) {
        if (value.length() >= 2) {
            final char first = value.charAt(0);
            final char last = value.charAt(value.length() - 1);
            if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    /** One entry of the commit journal as parsed for compaction. */
    public static final class CommitEntry {
        /** The entry's commit serial. */
        public final long serial;
        /** The committing transaction's id. */
        public final String transactionId;

        CommitEntry(final long serial, final String transactionId) {
            this.serial = serial;
            this.transactionId = transactionId;
        }
    }

    /**
     * Reads every complete entry of the commit journal (compaction's input).
     *
     * @param file the commit journal path
     * @return the complete entries in file order (a torn tail contributes nothing)
     * @throws java.io.IOException when the journal cannot be read
     */
    public static List<CommitEntry> readEntries(final Path file) throws IOException {
        if (Files.notExists(file)) {
            return Collections.emptyList();
        }
        final List<CommitEntry> entries = new ArrayList<>();
        String pendingTx = null;
        long pendingSerial = 0L;
        try (BufferedReader reader = io.github.xdstorage.utils.XdStorageTextDecode
                .openTextReader(file.toFile())) { // UTF8COLD 63
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (trimmed.equals(EOF_SENTINEL)) {
                    if (pendingTx != null) {
                        entries.add(new CommitEntry(pendingSerial, pendingTx));
                        pendingTx = null;
                        pendingSerial = 0L;
                    }
                    continue;
                }
                if (trimmed.equals(RECORD_OPEN)) {
                    pendingTx = null;
                    pendingSerial = 0L;
                    continue;
                }
                if (trimmed.startsWith("tx:")) {
                    pendingTx = unquote(trimmed.substring(3).trim());
                } else if (trimmed.startsWith("serial:")) {
                    try {
                        pendingSerial = Long.parseLong(trimmed.substring(7).trim());
                    } catch (final NumberFormatException ignored) {
                        pendingSerial = 0L;
                    }
                }
            }
        }
        return entries;
    }

    /**
     * Compacts the commit journal: rewrites it without every entry whose serial is below
     * {@code lowestSerialStillNeeded} — a transaction's entry is needed while some
     * resource journal of the folder still holds that transaction's batch, and the
     * task-06 batch trailers name every batch's serial, so the lowest serial found in
     * ANY resource journal is the retention boundary. A journal without trailers (every
     * journal written before 2.2.0) reports no serials — the caller passes
     * {@code 0}, and this rewrite keeps EVERYTHING (compaction postponed).
     *
     * @param file                      the commit journal path (created when missing)
     * @param lowestSerialStillNeeded   the lowest serial a resource journal still holds
     *                                  ({@code 0} = keep everything)
     * @return the number of entries the rewrite dropped
     * @throws IOException when the file cannot be rewritten
     */
    public static int compact(final Path file, final long lowestSerialStillNeeded) throws IOException {
        final List<CommitEntry> entries = readEntries(file);
        if (entries.isEmpty() || lowestSerialStillNeeded <= 0L) {
            return 0;
        }
        final List<CommitEntry> kept = new ArrayList<>();
        int dropped = 0;
        for (final CommitEntry entry : entries) {
            if (entry.serial >= lowestSerialStillNeeded) {
                kept.add(entry);
            } else {
                dropped++;
            }
        }
        if (dropped == 0) {
            return 0;
        }
        final StringBuilder body = new StringBuilder();
        for (final CommitEntry entry : kept) {
            body.append(RECORD_OPEN).append('\n');
            body.append("    serial: ").append(entry.serial).append('\n');
            body.append("    tx: '").append(entry.transactionId).append("'\n");
            body.append(EOF_SENTINEL).append('\n');
        }
        // the atomic replace: a crash mid-rewrite loses the compaction, not the data —
        // the old file held a superset of the new one's entries
        final Path temp = file.resolveSibling(file.getFileName() + ".compact.tmp");
        try (BufferedWriter writer = new BufferedWriter(new java.io.OutputStreamWriter(
                new java.io.FileOutputStream(temp.toFile()), StandardCharsets.UTF_8), 1 << 16)) {
            writer.write(body.toString());
        }
        java.nio.file.Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        XdStorageYamlCommitJournal.appendStateInvalidate(file);   // task 24: the rewritten file re-primes
        log.info("commit journal {} compacted: {} entr{} dropped (below the retention serial {}), {} kept",
                file, dropped, dropped == 1 ? "y" : "ies", lowestSerialStillNeeded, kept.size());
        return dropped;
    }

    /**
     * The lowest commit serial the given resource journal's batch trailers declare, or
     * {@code 0} when the journal carries no trailer (every journal written before 2.2.0 —
     * compaction must not cut entries a trailer-less journal might still need) or no
     * batch at all. A text-level pass over the sentinel lines — no record parsing.
     *
     * @param resourceJournalFile a resource's commit journal file
     * @return the lowest declared serial ({@code 0} = unknown / compaction postponed)
     * @throws java.io.IOException when the journal cannot be read
     */
    public static long lowestSerialOfResourceJournal(final Path resourceJournalFile) throws IOException {
        if (resourceJournalFile == null || Files.notExists(resourceJournalFile)) {
            return Long.MAX_VALUE;   // no journal = nothing retained; does not block compaction
        }
        long lowest = Long.MAX_VALUE;
        int trailers = 0;
        try (BufferedReader reader = io.github.xdstorage.utils.XdStorageTextDecode.openTextReader(
                resourceJournalFile.toFile())) { // UTF8COLD 63
            String line;
            String metaSerial = null;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                // THE META-SERIAL FIX (task 18): the writer stamps the serial in
                // the META line ("# xdstorage-meta serial=N tx=...") and the EOF
                // line = the bare sentinel WITHOUT the serial — the old parser
                // read ONLY the EOF form, never matched, returned MAX_VALUE = the
                // compaction treated every resource journal as retainer-less and
                // DROPPED ALL THE COMMIT MARKERS → the next replay skipped the
                // journaled records (the vanished-write class, the senior-java
                // soak finding 2026-12-29)
                if (trimmed.startsWith("# xdstorage-meta serial=")) {
                    final String restMeta = trimmed.substring("# xdstorage-meta".length()).trim();
                    if (restMeta.startsWith("serial=")) {
                        final String num = restMeta.substring(7);
                        final int sp = num.indexOf(' ');
                        metaSerial = (sp < 0 ? num : num.substring(0, sp)).trim();
                    }
                }
                if (!trimmed.startsWith(EOF_SENTINEL)) {
                    continue;
                }
                // the legacy trailer form: "# xdstorage-eof serial=N ..." — also accepted
                final String rest = trimmed.substring(EOF_SENTINEL.length()).trim();
                String serialToken = null;
                if (rest.startsWith("serial=")) {
                    final int end = rest.indexOf(' ');
                    serialToken = end < 0 ? rest.substring(7) : rest.substring(7, end);
                } else if (metaSerial != null) {
                    serialToken = metaSerial;
                }
                if (serialToken != null) {
                    try {
                        final long serial = Long.parseLong(serialToken.trim());
                        if (serial > 0L && serial < lowest) {
                            lowest = serial;
                        }
                        trailers++;
                    } catch (final NumberFormatException ignored) {
                        // a malformed trailer — treat the journal as trailer-less below
                    }
                }
            }
        }
        return trailers == 0 ? 0L : lowest;
    }
}
