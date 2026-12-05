package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SEARCHCOV 71: THE POLICIES × LIFECYCLE coverage. The storage-policy matrix
 * (StoreAsClassObjects / StoreAsSingleObject) × (the index before the saves — the
 * designed flow; the update/delete without the ghosts) + the lifecycle cells: the
 * index on the empty class (the first record indexed — see 71's matrix class), the
 * reopen durability, the torn pair → the 62 rebuild serves the find, the rollback
 * without the dirt.
 *
 * <p>BUG-4's resolution (the phase-0 probe): the SingleObject search WORKS on the
 * current main — the find serves exactly the matching record (the probe served 1 of
 * 4). This class pins that contract durably (the reopen + the update/delete).</p>
 */
@DisplayName("SEARCHCOV 71: политики × жизненный цикл — ClassObjects/SingleObject, reopen, rollback")
public class XdStorageSearchPolicyLifecycleTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "class_idx", indexFieldNames = {"title"}, t = 16)
    public static class ClassObjectDoc {
        @XdStorageObjectId
        private Long id;
        private String title;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    @XdStorageObjectSearchIndex(indexName = "so_idx", indexFieldNames = {"title"}, t = 16)
    public static class SingleObjectDoc {
        @XdStorageObjectId
        private String id;
        private String title;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
    }

    @TempDir
    Path folder;

    private int findDocs(final IXdFileStorage storage, final Class<?> cl, final String index,
                         final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(cl, index,
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, value), null), tx).size();
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("ClassObjects: seed → find → update(title меняется) → find отражает, старое значение = 0")
    public void classObjects_UpdateWithoutGhosts() throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("pl-co-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ClassObjectDoc d = new ClassObjectDoc();
            d.setId(1L);
            d.setTitle("original");
            storage.save(d, tx);
            storage.commitTransaction(tx);

            assertEquals(1, findDocs(storage, ClassObjectDoc.class, "class_idx", "original"));

            final IXdStorageTransaction utx = storage.beginTransaction(60_000L);
            final ClassObjectDoc loaded = storage.load(ClassObjectDoc.class, 1L, utx);
            loaded.setTitle("renamed");
            storage.update(loaded, utx);
            storage.commitTransaction(utx);

            assertEquals(0, findDocs(storage, ClassObjectDoc.class, "class_idx", "original"),
                    "the old value = no ghost");
            assertEquals(1, findDocs(storage, ClassObjectDoc.class, "class_idx", "renamed"),
                    "the new value serves");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("SingleObject (BUG-4 контракт): seed → find → reopen → find долговечен; update/delete без призраков")
    public void singleObject_DurableFind_UpdateDelete() throws Exception {
        final Path db = folder.resolve("so");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("pl-so-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < 3; i++) {
                final SingleObjectDoc d = new SingleObjectDoc();
                d.setId("doc-" + i);
                d.setTitle("t" + i);
                storage.save(d, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // the reopen + the find + the update + the delete
        storage = XdStorageProvider.newOrGetFileStorage("pl-so2-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        try {
            assertEquals(1, findDocs(storage, SingleObjectDoc.class, "so_idx", "t1"),
                    "the reopen serves the built index");

            final IXdStorageTransaction utx = storage.beginTransaction(60_000L);
            final SingleObjectDoc doc = new SingleObjectDoc();
            doc.setId("doc-1");
            doc.setTitle("t1-renamed");
            storage.update(doc, utx);
            final SingleObjectDoc doomed = new SingleObjectDoc();
            doomed.setId("doc-2");
            doomed.setTitle("t2");
            storage.delete(doomed, utx);
            storage.commitTransaction(utx);

            assertEquals(0, findDocs(storage, SingleObjectDoc.class, "so_idx", "t1"),
                    "the renamed = no ghost under the old value");
            assertEquals(1, findDocs(storage, SingleObjectDoc.class, "so_idx", "t1-renamed"),
                    "the renamed serves");
            assertEquals(0, findDocs(storage, SingleObjectDoc.class, "so_idx", "t2"),
                    "the deleted = gone from the index");
            assertEquals(1, findDocs(storage, SingleObjectDoc.class, "so_idx", "t0"),
                    "the untouched record survives");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("torn search-пара → rebuild (62) обслуживает find в той же сессии")
    public void tornPair_TheRebuildServes_TheSameSession() throws Exception {
        final Path db = folder.resolve("torn");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("pl-torn-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < 5; i++) {
                final ClassObjectDoc d = new ClassObjectDoc();
                d.setId((long) (10 + i));
                d.setTitle("doc-" + i);
                storage.save(d, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // tear the search header
        final Path header = db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-ClassObjectDoc-class_idx.yaml");
        final byte[] all = Files.readAllBytes(header);
        Files.write(header, Files.readAllBytes(header).length > 8
                ? java.util.Arrays.copyOf(all, all.length / 3) : all);

        // the SAME session (a fresh open) — the find triggers the 62 rebuild
        storage = XdStorageProvider.newOrGetFileStorage("pl-torn2-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
        try {
            assertEquals(1, findDocs(storage, ClassObjectDoc.class, "class_idx", "doc-3"),
                    "the 62 rebuild serves the find after the torn pair");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("rollback: несохранённая запись не попадает в индекс (без грязи)")
    public void rollback_NoIndexDirt() throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("pl-rb-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ClassObjectDoc kept = new ClassObjectDoc();
            kept.setId(1L);
            kept.setTitle("kept");
            storage.save(kept, tx);
            final ClassObjectDoc dirty = new ClassObjectDoc();
            dirty.setId(2L);
            dirty.setTitle("dirty");
            storage.save(dirty, tx);
            storage.commitTransaction(tx);

            final IXdStorageTransaction rtx = storage.beginTransaction(60_000L);
            final ClassObjectDoc ghost = new ClassObjectDoc();
            ghost.setId(3L);
            ghost.setTitle("ghost");
            storage.save(ghost, rtx);
            storage.rollbackTransaction(rtx);

            assertEquals(0, findDocs(storage, ClassObjectDoc.class, "class_idx", "ghost"),
                    "the rolled-back record = no index dirt");
            assertEquals(1, findDocs(storage, ClassObjectDoc.class, "class_idx", "kept"),
                    "the committed record serves");
        } finally {
            storage.shutdown();
        }
    }
}
