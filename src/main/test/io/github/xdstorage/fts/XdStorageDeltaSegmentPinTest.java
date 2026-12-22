package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.util.Map;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 74 FTSCALE L2: the delta segment pin. The per-record write lands in the small
 * delta (the base catalogue untouched); the retraction of the base postings =
 * the tombstones; the fold merges the delta into the base at the threshold; the
 * crash-window duplicates dedup by the composite key.
 */
@DisplayName("74-L2 delta: the small write, the tombstones, the fold, the dedup, the reopen")
public class XdStorageDeltaSegmentPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Note {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @Test
    @DisplayName("the write lands in the delta; the base stays byte-clean until the fold")
    public void deltaWriteAndFold() throws Exception {
        final int originalThreshold = XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS;
        XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS = 3;   // the tight fold for the pin
        try {
            final Path folder = temp.resolve("delta");
            final IXdStorageTransaction tx;
            final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                    "delta-1", folder.toString(), 128, FilesFormat.YAML);
            try {
                tx = s.beginTransaction(300_000L);
                for (int i = 0; i < 2; i++) {
                    final Note n = new Note();
                    n.setBody("заметка номер " + i + " про кластеры");
                    s.save(n, tx);
                }
                s.commitTransaction(tx);

                // THE DELTA HAS IT, THE BASE DOES NOT: the fresh write lives in the
                // delta segment — the search finds it through the merged view
                final IXdStorageTransaction qtx = s.beginTransaction(300_000L);
                assertEquals(2, s.find(Note.class, null, "кластеры", 10, false, qtx).size(),
                        "the delta postings answer through the merged view");
                qtx.rollback();

                // THE RAW PROOF: the persisted base catalogue = no кластеры root yet
                final IXdStorageTransaction ptx = s.beginTransaction(300_000L);
                final XdStorageStringTermsCatalogue base = s.load(
                        XdStorageStringTermsCatalogue.class,
                        XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID, ptx);
                assertTrue(base.getRoot("кластер") == null
                                || base.getRoot("кластер").getDocuments().isEmpty(),
                        "the base catalogue stays clean — the write went to the delta");
                final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = s.load(
                        io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                        io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID, ptx);
                assertEquals(2, delta.getDocumentCount(), "the delta counts its documents");
                assertTrue(delta.getRoot("кластер") != null
                        && delta.getRoot("кластер").getDocuments().size() == 2,
                        "the delta holds the fresh postings");
                ptx.rollback();
            } finally {
                s.shutdown();
            }

            // THE FOLD: the third write crosses the threshold — the base absorbs
            // the delta, the delta clears, the search stays correct
            final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                    "delta-2", folder.toString(), 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction wtx = s2.beginTransaction(300_000L);
                final Note n = new Note();
                n.setBody("третья заметка про кластеры");
                s2.save(n, wtx);
                s2.commitTransaction(wtx);

                final IXdStorageTransaction ptx = s2.beginTransaction(300_000L);
                final XdStorageStringTermsCatalogue base = s2.load(
                        XdStorageStringTermsCatalogue.class,
                        XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID, ptx);
                assertTrue(base.getRoot("кластер") != null
                                && base.getRoot("кластер").getDocuments().size() >= 3,
                        "the fold merged the delta into the base");
                final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = s2.load(
                        io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                        io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID, ptx);
                assertEquals(0, delta.getDocumentCount(), "the delta cleared at the fold");
                assertTrue(delta.getRoots().isEmpty(), "the delta holds no postings after the fold");
                ptx.rollback();

                final IXdStorageTransaction qtx = s2.beginTransaction(300_000L);
                assertEquals(3, s2.find(Note.class, null, "кластеры", 10, false, qtx).size(),
                        "the search stays correct after the fold");
                qtx.rollback();
            } finally {
                s2.shutdown();
            }
        } finally {
            XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS = originalThreshold;
        }
    }

    @Test
    @DisplayName("the update tombstones the base posting: the old word stops answering")
    public void tombstoneRetractsBasePosting() throws Exception {
        final int originalThreshold = XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS;
        XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS = 2;
        try {
            final Path folder = temp.resolve("tombstone");
            final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                    "tomb-1", folder.toString(), 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction tx = s.beginTransaction(300_000L);
                final Note n = new Note();
                n.setBody("реклама кластеров и морковки");
                s.save(n, tx);
                s.commitTransaction(tx);
            } finally {
                s.shutdown();
            }

            // THE FOLD: the second doc pushes the first into the base
            final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                    "tomb-2", folder.toString(), 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction tx = s2.beginTransaction(300_000L);
                final Note filler = new Note();
                filler.setBody("другой текст про помидоры");
                s2.save(filler, tx);
                s2.commitTransaction(tx);
            } finally {
                s2.shutdown();
            }

            // THE UPDATE: the first doc's текст changes — «реклама» must stop answering
            final IXdFileStorage s3 = XdStorageProvider.newOrGetFileStorage(
                    "tomb-3", folder.toString(), 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction rtx = s3.beginTransaction(300_000L);
                final Note first = s3.load(Note.class,
                        c -> c.getBody() != null && c.getBody().contains("реклама"), rtx)
                        .iterator().next();
                rtx.rollback();
                final Long targetId = first.getId();

                final IXdStorageTransaction wtx = s3.beginTransaction(300_000L);
                final Note changed = new Note();
                changed.setId(targetId);
                changed.setBody("тихий вечер без рекламы");
                s3.update(changed, wtx);
                s3.commitTransaction(wtx);

                // THE POST-UPDATE SEARCH: «реклама» = the doc's own line still mentions
                // it, but a DIFFERENT query word that disappeared («кластеров») must
                // stop answering this doc
                final IXdStorageTransaction qtx = s3.beginTransaction(300_000L);
                assertEquals(0, s3.find(Note.class, null, "кластеров", 10, false, qtx).size(),
                        "the tombstoned base posting stops answering");
                assertEquals(1, s3.find(Note.class, null, "вечер", 10, false, qtx).size(),
                        "the new word answers from the delta");
                qtx.rollback();
            } finally {
                s3.shutdown();
            }
        } finally {
            XdStorageFullTextSearchManager.DELTA_FOLD_DOCUMENTS = originalThreshold;
        }
    }

    @Test
    @DisplayName("the crash-window duplicates dedup: the doc in base and delta = one hit")
    public void crashWindowDedup() throws Exception {
        final Path folder = temp.resolve("dedup");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "cd-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(300_000L);
            final Note n = new Note();
            n.setBody("уникальный текст про сову");
            s.save(n, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // THE CRASH-WINDOW SIMULATION: the same document's posting present in BOTH
        // the base and the delta (the fold landed, the delta clear did not). The
        // search must answer ONE hit, not two.
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "cd-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s2.beginTransaction(300_000L);
            final XdStorageStringTermsCatalogue base = s2.load(
                    XdStorageStringTermsCatalogue.class,
                    XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID, tx);
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta = s2.load(
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID, tx);
            final XdStorageStringTermsLeaf baseLeaf = base.getOrCreateRoot("сов");
            final XdStorageStringTermsLeaf deltaLeaf = delta.getOrCreateRoot("сов");
            // the SAME composite key lands on both sides (the torn fold)
            for (final Map.Entry<String, String> posting
                    : new java.util.LinkedHashMap<>(baseLeaf.getDocuments()).entrySet()) {
                if (posting.getValue().contains("Note")) {
                    deltaLeaf.getDocuments().put(posting.getKey(), posting.getValue());
                }
            }
            s2.update(delta, tx);
            s2.commitTransaction(tx);

            final IXdStorageTransaction qtx = s2.beginTransaction(300_000L);
            assertEquals(1, s2.find(Note.class, null, "сову", 10, false, qtx).size(),
                    "the duplicated posting answers ONE hit (the collector dedups)");
            qtx.rollback();
        } finally {
            s2.shutdown();
        }
    }
}
