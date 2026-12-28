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
import java.util.concurrent.ConcurrentHashMap;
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
    @DisplayName("the status count counts the documents the updates tombstoned (the live 2026-12-28 finding)")
    public void statusCountSurvivesTombstones() throws Exception {
        final Path folder = temp.resolve("count");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "cnt-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(300_000L);
            final Note n = new Note();
            n.setBody("сова уникальный текст про кластеры");
            s.save(n, tx);
            s.commitTransaction(tx);
            assertEquals(1, s.fullTextStatus(Note.class).getDocumentCount(),
                    "the fresh doc counts");

            // THE NO-OP-SHAPED UPDATE (the fts-rebuild's exact shape): the same
            // text — every old stem tombstones AND re-embeds the same composite
            // key; the delta's own posting must keep counting (the tombstones
            // strike the base side only — the search's leafView contract)
            final IXdStorageTransaction wtx = s.beginTransaction(300_000L);
            final Note same = new Note();
            same.setId(n.getId());
            same.setBody("сова уникальный текст про кластеры");
            s.update(same, wtx);
            s.commitTransaction(wtx);
            assertEquals(1, s.fullTextStatus(Note.class).getDocumentCount(),
                    "the re-embedded doc still counts — the tombstones must not"
                            + " shadow the delta's own postings");

            // THE CHANGED TEXT: the old word exits, the new word answers, the
            // doc still counts exactly once
            final IXdStorageTransaction w2 = s.beginTransaction(300_000L);
            final Note changed = new Note();
            changed.setId(n.getId());
            changed.setBody("тихий вечер без совы");
            s.update(changed, w2);
            s.commitTransaction(w2);
            assertEquals(1, s.fullTextStatus(Note.class).getDocumentCount(),
                    "the changed doc still counts once");

            // THE SEARCH STAYS HONEST: the count fix must not loosen the
            // retraction semantics
            final IXdStorageTransaction qtx = s.beginTransaction(300_000L);
            assertEquals(0, s.find(Note.class, null, "кластеры", 10, false, qtx).size(),
                    "the retracted word stays out of the search");
            assertEquals(1, s.find(Note.class, null, "вечер", 10, false, qtx).size(),
                    "the fresh word answers");
            qtx.rollback();
        } finally {
            s.shutdown();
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

    @Test
    @DisplayName("the diseased tombstone shapes heal: the reader fallback + the open sanitize")

    public void reloadedTombstonesStaySets() throws Exception {
        final Path folder = temp.resolve("tombset");

        // THE DELTA WITH THE DISEASED SHAPES ON DISK (the Qwen append_body CCE of
        // 2026-12-23): (1) the pre-fix writer recorded the runtime tombstone class —
        // ConcurrentHashMap$KeySetView, non-instantiable, the reader's fallback landed
        // a LinkedList; (2) a pre-fix SESSION then PERSISTED that fallback verbatim —
        // real LinkedLists on disk (instantiable: no fallback fires, the reader
        // faithfully loads the disease). Every Set-typed consumer checkcasts.
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "tset-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(300_000L);
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta delta =
                    new io.github.xdstorage.fts.index.XdStorageStringTermsDelta();
            delta.setId(io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID);
            delta.getRetracted().put("кластер", ConcurrentHashMap.newKeySet());
            delta.getRetracted().get("кластер").add("io.github.xdstorage.fts.XdStorageDeltaSegmentPinTest$Note#1");
            // the persisted-LinkedList disease: the List value goes in through the
            // raw map (the generic type says Set — the disease never type-checked)
            @SuppressWarnings({"rawtypes", "unchecked"})
            final java.util.Map<String, java.util.Set<String>> rawRetracted = delta.getRetracted();
            ((java.util.Map) rawRetracted).put("морковк", new java.util.LinkedList<>(
                    java.util.Arrays.asList(
                            "io.github.xdstorage.fts.XdStorageDeltaSegmentPinTest$Note#2")));
            s.save(delta, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // THE RAW-LEVEL TRUTH: the shape-correct reader fallback heals the
        // KeySetView shape; the persisted LinkedList loads FAITHFULLY (the
        // instantiable class = the disease survives the raw read) — the heal for
        // it lives at the manager's load-at-open, not in the reader.
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "tset-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction rtx = s2.beginTransaction(300_000L);
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta raw = s2.load(
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID, rtx);
            rtx.rollback();
            assertTrue(raw.getRetracted().get("кластер") instanceof java.util.Set,
                    "the KeySetView-recorded tombstone loads as a Set (the reader fallback)");
            assertTrue(!(raw.getRetracted().get("морковк") instanceof java.util.Set),
                    "the persisted LinkedList loads faithfully — the manager sanitizes it");
            // the raw delta instance is the manager's source: the sanitize converts
            // the List shape before any Set-typed consumer checkcasts
            assertEquals(1, raw.normalizeRetractedShapes(),
                    "the sanitizer converts exactly the List-shaped value");
            assertTrue(raw.getRetracted().get("морковк") instanceof java.util.Set,
                    "after the sanitize both shapes are Sets");
        } finally {
            s2.shutdown();
        }

        // THE MANAGER-LEVEL HEAL (the Qwen repro end-to-end): the diseased delta in
        // the folder + the update flow — the manager's load-at-open sanitizes BEFORE
        // the first retract, so the update stays green.
        final IXdFileStorage s3 = XdStorageProvider.newOrGetFileStorage(
                "tset-3", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s3.beginTransaction(300_000L);
            final Note n = new Note();
            n.setBody("кластеры и морковка");
            s3.save(n, tx);
            s3.commitTransaction(tx);
        } finally {
            s3.shutdown();
        }
        final IXdFileStorage s4 = XdStorageProvider.newOrGetFileStorage(
                "tset-4", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction wtx = s4.beginTransaction(300_000L);
            final Note changed = new Note();
            changed.setId(1L);
            changed.setBody("тихий вечер");
            s4.update(changed, wtx);
            s4.commitTransaction(wtx);
            final IXdStorageTransaction qtx = s4.beginTransaction(300_000L);
            assertEquals(0, s4.find(Note.class, null, "кластеры", 10, false, qtx).size(),
                    "the retracted word stops answering (no ClassCastException)");
            assertEquals(1, s4.find(Note.class, null, "вечер", 10, false, qtx).size(),
                    "the new word answers");
            qtx.rollback();
        } finally {
            s4.shutdown();
        }
    }

    @Test
    @DisplayName("the update-update across a cold reopen: the Qwen append_body repro stays green")
    public void updateTwiceAcrossReopen() throws Exception {
        final Path folder = temp.resolve("twice");

        // session 1: the doc + the fold filler (the doc's postings land in the base)
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "tw-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(300_000L);
            final Note n = new Note();
            n.setBody("кластеры и морковка");
            s.save(n, tx);
            final Note filler = new Note();
            filler.setBody("другой текст про помидоры");
            s.save(filler, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // session 2: update #1 — «кластеры» exits, tombstones land in the delta
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "tw-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction wtx = s2.beginTransaction(300_000L);
            final Note changed = new Note();
            changed.setId(1L);
            changed.setBody("тихий вечер");
            s2.update(changed, wtx);
            s2.commitTransaction(wtx);
        } finally {
            s2.shutdown();
        }

        // session 3 (THE QWEN CRASH WINDOW): update #2 with a word set overlapping
        // the tombstoned stem — the manager retracts through the reloaded delta
        final IXdFileStorage s3 = XdStorageProvider.newOrGetFileStorage(
                "tw-3", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction wtx = s3.beginTransaction(300_000L);
            final Note changed = new Note();
            changed.setId(1L);
            changed.setBody("вечер и снова кластеры");
            s3.update(changed, wtx);
            s3.commitTransaction(wtx);

            final IXdStorageTransaction qtx = s3.beginTransaction(300_000L);
            assertEquals(1, s3.find(Note.class, null, "кластеры", 10, false, qtx).size(),
                    "the re-added word answers from the delta after the reopen");
            assertEquals(0, s3.find(Note.class, null, "морковка", 10, false, qtx).size(),
                    "the tombstoned word stays retracted across the sessions");
            qtx.rollback();
        } finally {
            s3.shutdown();
        }
    }
}
