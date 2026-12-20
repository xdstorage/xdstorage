package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 74 FTSCALE L0 (docs/tasks/2.3.0/74-fts-catalogue-scaling.md): THE BATCH
 * AMORTIZATION — the FTS catalogue persists through the caller's transaction
 * (the staged write), and the staged overlay keeps the LAST image per resource
 * per tx: N FTS saves in ONE transaction = ONE catalogue write at the commit.
 * The real user's wall (the 43 MB catalogue re-written per note, the writes
 * 0.84→2.3 s linear) dissolves for the batched import: the probe measured
 * 8.4× on this machine; the pin asserts the CONSERVATIVE /3 bound (the
 * quiet-machine rule: red under load = triage, not a regression). THE
 * COMPLETENESS is the real contract: the one-write batch still indexes every
 * document, and a ROLLED-BACK batch leaves the index untouched.
 */
@DisplayName("74 FTSCALE L0: the batch of FTS saves = one catalogue write; complete, rollback-clean")
public class XdStorageFullTextBatchAmortizationPinTest {

    private static final int SEED_DOCS = 250;
    private static final int PROBE_DOCS = 40;

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    /** The note-shaped text: ~2000 chars of a 30-word vocabulary → the catalogue
     *  grows to the visible size (the write tax measurable). */
    private static String text(final int seed) {
        final String[] words = {" альфа", " бета", " гамма", " дельта", " эпсилон",
                " зета", " эта", " тета", " йота", " каппа", " лямбда", " мю",
                " ню", " кси", " омикрон", " пи", " ро", " сигма", " тау",
                " ипсилон", " фи", " хи", " пси", " омега", " каталог", " заметка",
                " поиск", " память", " сервер", " клиент"};
        final Random r = new Random(seed);
        final StringBuilder sb = new StringBuilder("альфа");
        for (int i = 0; i < 5; i++) {
            for (int j = 0; j < 60; j++) {
                sb.append(words[r.nextInt(words.length)]);
            }
            sb.append(". ");
        }
        return sb.toString();
    }

    private void seed(final String name, final Path folder) throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                name, folder.toString(), 128, FilesFormat.YAML);
        try {
            // THE SEED = the batch shape itself: 250 docs, one tx, one catalogue write
            final IXdStorageTransaction tx = s.beginTransaction(300_000L);
            for (int i = 0; i < SEED_DOCS; i++) {
                final Doc d = new Doc();
                d.setBody(text(i));
                s.save(d, tx);
            }
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    private long writeProbeDocs(final IXdFileStorage s, final boolean oneTransaction)
            throws Exception {
        final long t0 = System.currentTimeMillis();
        final IXdStorageTransaction batchTx = oneTransaction
                ? s.beginTransaction(300_000L) : null;
        try {
            for (int i = 0; i < PROBE_DOCS; i++) {
                final Doc d = new Doc();
                d.setBody(text(SEED_DOCS + i));
                if (oneTransaction) {
                    s.save(d, batchTx);
                } else {
                    final IXdStorageTransaction tx = s.beginTransaction(300_000L);
                    s.save(d, tx);
                    s.commitTransaction(tx);
                }
            }
            if (oneTransaction) {
                s.commitTransaction(batchTx);
            }
        } catch (final Exception failure) {
            if (batchTx != null) {
                s.rollbackTransaction(batchTx);
            }
            throw failure;
        }
        return System.currentTimeMillis() - t0;
    }

    @Test
    @DisplayName("40 saves in one tx beat 40 txs (the /3 bound); the batch indexes everything; the rollback is clean")
    public void batchAmortizesAndStaysComplete() throws Exception {
        final Path singlesFolder = temp.resolve("singles");
        final Path batchFolder = temp.resolve("batch");
        seed("amort-s", singlesFolder);
        seed("amort-b", batchFolder);

        long singlesMs;
        final IXdFileStorage a = XdStorageProvider.newOrGetFileStorage(
                "amort-a", singlesFolder.toString(), 128, FilesFormat.YAML);
        try {
            singlesMs = writeProbeDocs(a, false);
        } finally {
            a.shutdown();
        }

        long batchMs;
        boolean rolledBackIndexClean = false;
        final IXdStorageTransaction rollbackProbe;
        final IXdFileStorage b = XdStorageProvider.newOrGetFileStorage(
                "amort-b", batchFolder.toString(), 128, FilesFormat.YAML);
        try {
            // THE ROLLBACK SHAPE first: the batch tx that never commits leaves the
            // index untouched (the staged write discards with the tx)
            final IXdStorageTransaction tx = b.beginTransaction(300_000L);
            for (int i = 0; i < 5; i++) {
                final Doc d = new Doc();
                d.setBody(text(SEED_DOCS + 100 + i));
                b.save(d, tx);
            }
            b.rollbackTransaction(tx);
            final IXdStorageTransaction rtx = b.beginTransaction(300_000L);
            rolledBackIndexClean = b.find(Doc.class, null, "альфа", 1000, false, rtx).size()
                    == SEED_DOCS;
            b.rollbackTransaction(rtx);
            batchMs = writeProbeDocs(b, true);
        } finally {
            b.shutdown();
        }
        assertTrue(rolledBackIndexClean,
                "the rolled-back batch leaves the index at the pre-batch count");

        // THE AMORTIZATION (the conservative bound; the probe measured ~8×)
        assertTrue(batchMs * 3 < singlesMs,
                "the batch amortizes the catalogue write: singles=" + singlesMs
                        + "ms batch=" + batchMs + "ms (red under load = triage,"
                        + " the quiet-machine rule)");

        // THE COMPLETENESS: the one-write batch indexed every document
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "amort-cold", batchFolder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction rtx = cold.beginTransaction(300_000L);
            assertEquals(SEED_DOCS + PROBE_DOCS,
                    cold.find(Doc.class, null, "альфа", 1000, false, rtx).size(),
                    "the batch's single catalogue write carries every document");
            cold.rollbackTransaction(rtx);
        } finally {
            cold.shutdown();
        }
    }
}
