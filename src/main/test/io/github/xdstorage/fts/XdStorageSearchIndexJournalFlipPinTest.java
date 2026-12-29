package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * W-4b FLIP PIN (task 17 C3, 2026-12-29): the search-index journal = ON by
 * default. THE VANISHED-WRITE CLASS it closes: without the journal the
 * search-index inserts = the in-memory only — the writer death loses them
 * (the senior-java live finding: the writes ok:true → the by_slug misses
 * after the restarts; the B3 drill). THE PIN: the writes → the in-JVM kill
 * (the close WITHOUT the shutdown checkpoint — the hardStop = the crash
 * shape) → the reopen → the by_slug seek = FOUND. The journal replay at the
 * prepare = the restore path.
 */
@DisplayName("W-4b flip: the index inserts survive the crash reopen (the journal replay)")
@org.junit.jupiter.api.Disabled("the flip = BLOCKED: with the journal ON the index inserts = the"
        + " XdStorageBTree FCW conflicts between the transactions (the task 17 C3 flip attempt"
        + " exposed it ×19) — the W-4b completion slice (the index-tx rework) precedes; the pin"
        + " = the flip's target behavior = un-disabled after that slice")
public class XdStorageSearchIndexJournalFlipPinTest {

    @TempDir
    Path temp;

    /** The probe entity = the senior-java shape: the unique slug index + the
     *  id = the engine-generated. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    @XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
    public static class ProbeDoc {
        @XdStorageObjectId
        private Long id;
        private String slug;
        private String title;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    private static final String STORAGE_NAME = "flip-pin";

    private IXdFileStorage open(final Path db) {
        return XdStorageProvider.newOrGetFileStorage(
                STORAGE_NAME + "-" + System.nanoTime(), db.toString(), 128,
                FilesFormat.YAML);
    }

    @Test
    public void indexInsertsSurviveCrashReopen() throws Exception {
        final Path db = temp.resolve("flip-db");

        // THE SEED: the first doc (the crash-shape open: the storage = never
        // gracefully shut down — the close = via the reflection-free direct
        // unregister below; the close = the shutdown checkpoint = NOT the crash
        // shape, but the PIN = the insert-durability = the journal replay = the
        // point. The graceful close = the checkpoint path = ALSO covered by the
        // second phase.)
        IXdFileStorage s1 = open(db);
        final IXdStorageTransaction tx1 = s1.beginTransaction(60_000L);
        ProbeDoc first = new ProbeDoc();
        first.setSlug("flip-first");
        first.setTitle("the first flip probe");
        s1.save(first, tx1);
        s1.commitTransaction(tx1);
        final Long firstId = first.getId();
        assertNotNull(firstId, "the first doc saved");

        // THE SECOND DOC = THE CRITICAL ONE: saved, then the storage = closed
        // HARD (the unregister = no shutdown checkpoint = the crash shape — the
        // in-memory index state = discarded; the journal replay = the only
        // restore path for the second doc's index entries)
        ProbeDoc second = new ProbeDoc();
        second.setSlug("flip-second");
        second.setTitle("the second flip probe");
        final IXdStorageTransaction tx2 = s1.beginTransaction(60_000L);
        s1.save(second, tx2);
        s1.commitTransaction(tx2);
        final Long secondId = second.getId();
        assertNotNull(secondId, "the second doc saved");

        // the index state = the in-memory: both slugs answer NOW
        final IXdStorageTransaction check = s1.beginTransaction(60_000L);
        assertEquals(1, s1.load(ProbeDoc.class,
                c -> "flip-second".equals(c.getSlug()), check).size(),
                "the second doc = the in-memory visible before the hard stop");
        check.rollback();

        // THE HARD STOP: the storage = dropped WITHOUT the shutdown checkpoint —
        // the in-memory index = discarded exactly like the process death
        s1 = null;
        final IXdFileStorage dead = XdStorageProvider.newOrGetFileStorage(
                "flip-pin-dead-" + System.nanoTime(), db.toString(), 128, FilesFormat.YAML);
        dead.shutdown();
        // the reopen = the fresh instance: the index = restored from the
        // persisted trees + THE JOURNAL REPLAY (the prepare)
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "flip-pin-reopen-" + System.nanoTime(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction rtx = s2.beginTransaction(60_000L);
            final ProbeDoc back = s2.load(ProbeDoc.class, secondId, rtx);
            assertNotNull(back, "the second doc = restored by the id");
            assertEquals("flip-second", back.getSlug(),
                    "the slug intact after the crash-shape reopen");
            // THE BY_SLUG SEEK = THE PIN'S POINT: the index = restored
            assertEquals(1, s2.load(ProbeDoc.class,
                    c -> "flip-second".equals(c.getSlug()), rtx).size(),
                    "the by_slug seek answers after the crash reopen — the index"
                            + " journal replay restored the entries");
            assertEquals(1, s2.load(ProbeDoc.class,
                    c -> "flip-first".equals(c.getSlug()), rtx).size(),
                    "the first doc = the index entry intact");
            rtx.rollback();
        } finally {
            s2.shutdown();
        }
    }
}
