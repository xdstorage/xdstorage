package io.github.xdstorage.reliability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.SlugEntity;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * W-4b FLIP PIN (task 17 C3, the real crash shape): the child = saves the
 * slug-indexed entities (the search-index inserts = journaled per the W-4b
 * layer) and is SIGKILLed (no shutdown checkpoint) — the reopen = the search
 * trees restored BY THE JOURNAL REPLAY (the prepare) → the by_slug seeks
 * answer. THE VANISHED-WRITE CLASS it closes: the senior-java live finding —
 * the writes ok:true → the by_slug seeks miss after the restarts (the index
 * state = the in-memory only, the journal = off). The flip (the journal ON)
 * = the fix; this pin = the proof on the REAL crash shape.
 */
@DisplayName("W-4b flip: the search-index inserts survive the SIGKILL reopen (the by_slug seeks answer)")
public class XdStorageSearchIndexCrashPinTest {

    @TempDir
    Path root;

    @Test
    public void searchIndexEntriesSurviveCrashReopen() throws Exception {
        final Path folder = root.resolve("search-index-crash");
        // THE CRASH: the child = the saves + the SIGKILL (the no-checkpoint shape)
        XdStorageCrashedStorages.crashAfterCommits(root, folder + "|" + XdStorageCrashCommitter.SEARCH_INDEX);

        // THE REOPEN: the fresh JVM-less open — the search trees = restored by
        // the prepare's journal replay (the W-4b layer)
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "search-crash-reopen-" + System.nanoTime(), folder.toString(), 128);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final SlugEntity first = storage.load(SlugEntity.class, "slug-1", tx);
            assertNotNull(first, "the first slug doc restored");
            assertEquals("flip-first", first.getSlug(), "the slug intact");

            // THE PIN'S POINT: the by_slug seeks = the index entries = restored
            final java.util.Collection<SlugEntity> bySlug1 = storage.load(SlugEntity.class,
                    c -> "flip-first".equals(c.getSlug()), tx);
            assertEquals(1, bySlug1.size(), "the by_slug seek answers: flip-first");
            assertEquals("slug-1", bySlug1.iterator().next().getId(), "the right document");

            final java.util.Collection<SlugEntity> bySlug2 = storage.load(SlugEntity.class,
                    c -> "flip-second".equals(c.getSlug()), tx);
            assertEquals(1, bySlug2.size(), "the second by_slug seek answers");
            assertEquals("slug-2", bySlug2.iterator().next().getId(), "the right document");

            tx.rollback();
        } finally {
            storage.shutdown();
        }
    }
}
