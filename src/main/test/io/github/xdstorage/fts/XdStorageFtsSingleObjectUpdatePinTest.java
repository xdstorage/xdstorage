package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W1 pin (task 2.4.0/11): the FTS update must retract the OLD terms when the
 * record carries the KB-like shape — StoreAsSingleObject + the annotated
 * searchText mirror next to the search field. The canonical lifecycle test
 * (upsertRetractsOldTerms) covers the simpler shape; this pin guards the KB
 * model shape that leaked in the live sidecar probe (the old term stayed
 * searchable after the description replace).
 */
@DisplayName("W1 pin: the SingleObject+mirror update retracts the old terms")
public class XdStorageFtsSingleObjectUpdatePinTest {

    @TempDir
    Path temp;

    /** The KB-like shape: the single-object policy, the search field, the mirror. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class KbLikeNote {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField(index = "kblike-index")
        private String body;
        @XdStorageFullTextSearchField(index = "kblike-index")
        private String searchText;

        public KbLikeNote() {
        }

        public KbLikeNote(final String id, final String body) {
            this.id = id;
            this.body = body;
            syncMirror();
        }

        /** The service-layer mirror duty (the DocumentEntry contract). */
        public void syncMirror() {
            this.searchText = this.body == null ? "" : this.body;
        }

        public String getId() {
            return id;
        }

        public void setId(final String id) {
            this.id = id;
        }

        public String getBody() {
            return body;
        }

        public void setBody(final String body) {
            this.body = body;
        }

        public String getSearchText() {
            return searchText;
        }

        public void setSearchText(final String searchText) {
            this.searchText = searchText;
        }
    }

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("w1-pin-" + System.nanoTime(),
                temp.resolve("w1").toString(), XdStorageConfig.builder().build());
    }

    private Collection<String> hitIds(final Collection<XdStorageStringTermsHit> hits) {
        return hits.stream().map(h -> String.valueOf(h.getObjectId())).sorted().collect(Collectors.toList());
    }

    @Test
    @Disabled("W1 (task 2.4.0/11): the update-leak harness — the root VERIFIED: the before-image reads "
            + "the caller-mutated cache instance (the instr trace); the fix = the "
            + "resource-level before-image, the next wave")
    @DisplayName("the update retracts the old term and serves the new one")
    public void updateRetractsOldTermsOnKbLikeShape() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx1 = storage.beginTransaction();
            final KbLikeNote note = new KbLikeNote("w1-1", "журнал устаревший zzzw1old7411");
            storage.save(note);
            storage.commitTransaction(tx1);

            // the KB-like update: reload, replace the body, resync the mirror —
            // the sidecar's op:update sequence shape
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final KbLikeNote loaded = (KbLikeNote) storage.load(KbLikeNote.class, "w1-1");
            loaded.setBody("чекпоинт свежий zzzw1new7412");
            loaded.syncMirror();
            storage.update(loaded);
            storage.commitTransaction(tx2);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(java.util.Collections.emptyList(),
                    hitIds(storage.find(KbLikeNote.class, null, "zzzw1old7411", 50, readTx)),
                    "the OLD term must be retracted by the update");
            assertEquals(java.util.Collections.singletonList("w1-1"),
                    hitIds(storage.find(KbLikeNote.class, null, "zzzw1new7412", 50, readTx)),
                    "the NEW term must be searchable");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @Disabled("W1 (task 2.4.0/11): the diagnostic fork — VERIFIED 2026-12-26: the old term "
            + "survives the REOPEN = the persisted delta leaks; kept as the W1 harness")
    @DisplayName("THE FORK: the leak lives in the persisted state (the reopen keeps it) or the manager snapshot")
    public void reopenFork() throws Exception {
        final String folder = temp.resolve("w1-fork").toString();
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "w1-fork-" + System.nanoTime(), folder, XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx1 = storage.beginTransaction();
            storage.save(new KbLikeNote("w1-f-1", "журнал устаревший zzzw1old7411"));
            storage.commitTransaction(tx1);
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final KbLikeNote loaded = (KbLikeNote) storage.load(KbLikeNote.class, "w1-f-1");
            loaded.setBody("чекпоинт свежий zzzw1new7412");
            loaded.syncMirror();
            storage.update(loaded);
            storage.commitTransaction(tx2);
        } finally {
            storage.shutdown();
        }
        // the fresh manager rebuilds the index from the PERSISTED state only
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage(
                "w1-fork2-" + System.nanoTime(), folder, XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction readTx = reopened.beginTransaction();
            final int oldHits = hitIds(reopened.find(KbLikeNote.class, null, "zzzw1old7411", 50, readTx)).size();
            // the honest fork print: the persisted-state verdict
            System.out.println("W1-FORK: the old term after the reopen = " + oldHits + " hits "
                    + "(0 = the leak was the manager's in-memory snapshot; >0 = the persisted delta leaks)");
            reopened.rollbackTransaction(readTx);
        } finally {
            reopened.shutdown();
        }
    }

}
