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
import java.util.Collection;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 74 FTSCALE L1 (docs/tasks/2.3.0/74-fts-catalogue-scaling.md): the
 * indexed-prefix policy — {@code @XdStorageFullTextSearchField(maxChars=N)}
 * indexes only the first N characters (cut back to the last whitespace). The
 * real user's hand-rolled workaround (the 1500-char prefix on the note bodies)
 * became the product feature. THE HONESTY CONTRACT: the status names the
 * truncated fields; a hit resolved from a document whose full text exceeded the
 * prefix carries {@code indexedPartial=true} — the mid-body matches may be
 * missing, load the document. maxChars = 0 (the default) = the unlimited field:
 * the whole text indexed, no marker.
 */
@DisplayName("74 FTSCALE L1: the maxChars indexed prefix — the vocabulary boundary + the honest markers")
public class XdStorageFullTextMaxCharsPinTest {

    /** 74: the prefix cut lands INSIDE this constant's text — the words beyond it
     *  must not join the index, the words within must. */
    private static final int LIMIT = 200;

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Note {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField(maxChars = LIMIT)
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    /** The unlimited control: the same shape, no maxChars — the deep words match. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class FullNote {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    /** The prefix text: «голова» within the limit, «хвост» beyond it. */
    private static String body() {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            sb.append("голова ");
        }
        sb.append(" ");   // the whitespace the boundary cut falls back to
        for (int i = 0; i < 30; i++) {
            sb.append("наполнитель ");
        }
        sb.append("хвост");
        return sb.toString();
    }

    @Test
    @DisplayName("the within-prefix words match, the beyond-prefix do not; the honest markers")
    public void prefixTruncatesAndMarksHonesty() throws Exception {
        final Path folder = temp.resolve("maxchars");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "maxchars", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Note note = new Note();
            note.setBody(body());
            s.save(note, tx);
            final FullNote full = new FullNote();
            full.setBody(body());
            s.save(full, tx);
            s.commitTransaction(tx);

            // (a) the within-prefix word matches both classes
            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            assertEquals(1, s.find(Note.class, null, "голова", 10, false, qtx).size(),
                    "the within-prefix word matches");
            assertEquals(1, s.find(FullNote.class, null, "голова", 10, false, qtx).size(),
                    "the unlimited control matches");
            // (b) the beyond-prefix word: the truncated class answers NOTHING
            // (the honest partial vocabulary), the unlimited class finds it
            assertTrue(s.find(Note.class, null, "хвост", 10, false, qtx).isEmpty(),
                    "the beyond-prefix word stays unindexed");
            assertEquals(1, s.find(FullNote.class, null, "хвост", 10, false, qtx).size(),
                    "the unlimited field indexes the whole text");
            qtx.rollback();

            // (c) the hit from the truncated doc carries indexedPartial=true;
            // the unlimited doc's hit does not
            final IXdStorageTransaction ptx = s.beginTransaction(60_000L);
            final Collection<?> hits = s.find(Note.class, null, "голова", 10, false, ptx);
            assertEquals(1, hits.size());
            final XdStorageStringTermsHit hit = (XdStorageStringTermsHit) hits.iterator().next();
            assertTrue(hit.isIndexedPartial(),
                    "the doc whose text exceeded the prefix marks indexedPartial");
            final Collection<?> fullHits = s.find(FullNote.class, null, "голова", 10, false, ptx);
            final XdStorageStringTermsHit fullHit =
                    (XdStorageStringTermsHit) fullHits.iterator().next();
            assertFalse(fullHit.isIndexedPartial(),
                    "the unlimited doc never marks indexedPartial");
            ptx.rollback();
        } finally {
            s.shutdown();
        }

        // (d) the status names the truncated field + the limit; the control class
        // carries none
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "maxchars-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            final io.github.xdstorage.fts.XdStorageFullTextStatus status =
                    cold.fullTextStatus(Note.class);
            final Map<String, Integer> truncated = status.getTruncatedFields();
            assertEquals(1, truncated.size(), "the truncated field named");
            assertEquals(Integer.valueOf(LIMIT), truncated.get("body"),
                    "the limit value carried");
            assertTrue(cold.fullTextStatus(FullNote.class).getTruncatedFields().isEmpty(),
                    "the unlimited class carries no limits");
        } finally {
            cold.shutdown();
        }
    }

    @Test
    @DisplayName("the update re-index honors the symmetric limit; the delete retracts the prefix roots")
    public void updateAndDeleteSymmetric() throws Exception {
        final Path folder = temp.resolve("maxchars-sym");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "maxchars-sym", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Note note = new Note();
            note.setBody(body());
            s.save(note, tx);
            s.commitTransaction(tx);

            // the update to a SHORT body: the old prefix roots retract, the new
            // word indexes. THE CONSTRUCT-NEW SHAPE (the load-and-mutate of the
            // same-tx instance would mutate the engine's before-image too — the
            // FTS diff would see old==new; the app flow = the fresh instance
            // carrying the id)
            final IXdStorageTransaction utx = s.beginTransaction(60_000L);
            final Note changed = new Note();
            changed.setId(note.getId());
            changed.setBody("короткое слово");
            s.update(changed, utx);
            s.commitTransaction(utx);

            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            assertTrue(s.find(Note.class, null, "голова", 10, false, qtx).isEmpty(),
                    "the old prefix roots retracted on the update");
            assertEquals(1, s.find(Note.class, null, "короткое", 10, false, qtx).size(),
                    "the new body indexed");
            qtx.rollback();

            // the delete retracts the rest
            final IXdStorageTransaction dtx = s.beginTransaction(60_000L);
            final Note dead = new Note();
            dead.setId(note.getId());
            dead.setBody("короткое слово");
            s.delete(dead, dtx);
            s.commitTransaction(dtx);
            final IXdStorageTransaction ftx = s.beginTransaction(60_000L);
            assertTrue(s.find(Note.class, null, "короткое", 10, false, ftx).isEmpty(),
                    "the delete retracted the postings");
            ftx.rollback();
        } finally {
            s.shutdown();
        }
    }
}
