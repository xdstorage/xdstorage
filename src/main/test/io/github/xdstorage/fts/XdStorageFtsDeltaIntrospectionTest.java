package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.fts.index.XdStorageStringTermsDelta;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W1 introspection (task 2.4.0/11): the delta = a persisted record — the test
 * loads it directly and reports WHERE the replaced term lives after the
 * canonical update flow: the delta's roots, the delta's retractions, or only
 * the behavioral answer. This splits the W1 candidates (the tombstone honoring
 * vs the delta persist cycle vs the retraction miss) by the STATE truth, not
 * the behavioral guessing.
 */
@DisplayName("W1 introspection: the delta state after the update")
public class XdStorageFtsDeltaIntrospectionTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("the delta state truth after the fresh-object update")
    public void deltaStateAfterUpdate() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "w1-introspect-" + System.nanoTime(), temp.resolve("w1i").toString(),
                XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx1 = storage.beginTransaction();
            final XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote note =
                    new XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote("w1i-1", "журнал устаревший zzzw1old7411");
            storage.save(note);
            storage.commitTransaction(tx1);

            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote fresh =
                    new XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote("w1i-1", "чекпоинт свежий zzzw1new7412");
            storage.update(fresh);
            storage.commitTransaction(tx2);

            // THE STATE TRUTH: the delta record directly
            final IXdStorageTransaction probe = storage.beginTransaction();
            final XdStorageStringTermsDelta delta =
                    storage.load(XdStorageStringTermsDelta.class, XdStorageStringTermsDelta.FTS_DELTA_ID);
            if (delta == null) {
                System.out.println("W1-DELTA: the delta record = ABSENT (the fold consumed it?)");
            } else {
                System.out.println("W1-DELTA: the roots = " + delta.getRoots().keySet());
                System.out.println("W1-DELTA: the retracted = " + delta.getRetracted());
            }
            final int oldHits = storage.find(
                    XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote.class, null, "zzzw1old7411", 50, probe).size();
            final int newHits = storage.find(
                    XdStorageFtsSingleObjectUpdatePinTest.KbLikeNote.class, null, "zzzw1new7412", 50, probe).size();
            storage.rollbackTransaction(probe);
            System.out.println("W1-DELTA: the behavioral — the old term hits=" + oldHits
                    + ", the new term hits=" + newHits);
            // the canonical flow's honest expectation (the lifecycle contract)
            assertTrue(newHits >= 1, "the new term must be searchable");
        } finally {
            storage.shutdown();
        }
    }
}
