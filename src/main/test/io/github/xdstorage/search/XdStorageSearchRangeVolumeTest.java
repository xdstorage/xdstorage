package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStorageEnumRange;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The volume/consistency coverage of the range family (ENUMRANGE 01 + MULTIREAD 28
 * combined): the enum range walk over a MULTI-NODE tree (200 records > t=64 → the
 * range crosses the node boundaries), the duplicate constants both counted, the
 * range served through the READ-ONLY MOUNT beside the live writer, and the
 * load-all cross-check invariant (the range = the load-all filtered by the span).
 */
@DisplayName("The search range at the volume: the multi-node walks, the duplicates, the mount, the cross-check")
public class XdStorageSearchRangeVolumeTest {

    public enum Stage { DRAFT, OPEN, WIP, DONE }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_stage", indexFieldNames = {"stage"})
    public static class StageNote {
        @XdStorageObjectId
        private Long id;
        private Stage stage;
        private String title;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public Stage getStage() { return stage; }
        public void setStage(final Stage stage) { this.stage = stage; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
    }

    @TempDir
    Path folder;

    private IXdFileStorage storage;

    /** 200 records cycling the four stages: 50 per stage, the tree splits into 3+ nodes. */
    private void fill(final int volume) throws Exception {
        storage = XdStorageProvider.newOrGetFileStorage("range-volume-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(120_000L);
        final Stage[] stages = Stage.values();
        for (int i = 0; i < volume; i++) {
            final StageNote note = new StageNote();
            note.setStage(stages[i % stages.length]);
            note.setTitle("note-" + i);
            storage.save(note, tx);
        }
        storage.commitTransaction(tx);
    }

    @AfterEach
    public void close() {
        if (storage != null) {
            storage.shutdown();
            storage = null;
        }
    }

    private static XdStorageSearchQuery byName(final Stage from, final Stage to) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.BETWEEN,
                XdStorageEnumRange.byName(from, to)), null);
    }

    private static XdStorageSearchQuery byOrdinal(final Stage from, final Stage to) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.BETWEEN,
                XdStorageEnumRange.byOrdinal(from, to)), null);
    }

    @Test
    @DisplayName("the enum range crosses the multi-node tree: byName and byOrdinal agree at the volume")
    public void theRangeWalksCrossTheNodeBoundaries() throws Exception {
        fill(200);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);

        final Collection<StageNote> byName = storage.load(StageNote.class, "by_stage",
                byName(Stage.DRAFT, Stage.WIP), tx);
        assertEquals(150, byName.size(), "DRAFT+OPEN+WIP = 150 of the 200 cycling records");

        final Collection<StageNote> byOrdinal = storage.load(StageNote.class, "by_stage",
                byOrdinal(Stage.DRAFT, Stage.WIP), tx);
        assertEquals(150, byOrdinal.size(), "both orders agree at the volume");

        // the exact per-stage counts through the degenerate ranges
        assertEquals(50, storage.load(StageNote.class, "by_stage",
                byName(Stage.DRAFT, Stage.DRAFT), tx).size(), "the degenerate DRAFT..DRAFT");
        assertEquals(50, storage.load(StageNote.class, "by_stage",
                byName(Stage.WIP, Stage.WIP), tx).size(), "the degenerate WIP..WIP");
        // THE NAME-ORDER EDUCATIONAL PIN: alphabetically DONE < DRAFT < OPEN < WIP —
        // the byName bounds FOLLOW THE NAME ORDER (DONE before DRAFT!), never the
        // declaration order — that is what byOrdinal exists for
        assertEquals(100, storage.load(StageNote.class, "by_stage",
                byName(Stage.DONE, Stage.DRAFT), tx).size(),
                "the byName(DONE, DRAFT) span = the alphabetical order, not the declaration order");
        assertTrue(storage.load(StageNote.class, "by_stage",
                byName(Stage.DRAFT, Stage.DRAFT), tx).stream()
                .allMatch(n -> n.getStage() == Stage.DRAFT), "the degenerate range = the exact stage");
        storage.rollbackTransaction(tx);
    }

    @Test
    @DisplayName("the duplicate constants both count inside the range")
    public void theDuplicatesBothCount() throws Exception {
        fill(0);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final Stage[] stages = Stage.values();
        for (int i = 0; i < 8; i++) {
            final StageNote note = new StageNote();
            note.setStage(stages[i % 2]); // the alternating DRAFT/OPEN
            note.setTitle("dup-" + i);
            storage.save(note, tx);
        }
        storage.commitTransaction(tx);

        final IXdStorageTransaction readTx = storage.beginTransaction(60_000L);
        final Collection<StageNote> range = storage.load(StageNote.class, "by_stage",
                byName(Stage.DRAFT, Stage.OPEN), readTx);
        assertEquals(8, range.size(), "every record sits inside DRAFT..OPEN — the duplicates counted");
        storage.rollbackTransaction(readTx);
    }

    @Test
    @DisplayName("the range served through the READ-ONLY MOUNT beside the live writer; the mount's mutations refuse")
    public void theMountServesTheRangeAndRefusesWrites() throws Exception {
        fill(200);
        // the writer keeps its seat; the mount opens WITHOUT it — the coexistence
        final IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage("range-mount-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true).build());
        try {
            final IXdStorageTransaction tx = mount.beginTransaction(60_000L);
            final Collection<StageNote> byName = mount.load(StageNote.class, "by_stage",
                    byName(Stage.DRAFT, Stage.WIP), tx);
            assertEquals(150, byName.size(), "the mount serves the multi-node range");

            // the mount's mutations refuse — the boundary regression pin
            final StageNote stranger = new StageNote();
            stranger.setStage(Stage.OPEN);
            stranger.setTitle("intruder");
            final Exception refused = assertThrows(Exception.class, () -> mount.save(stranger, tx));
            assertTrue(String.valueOf(refused).contains("read-only"),
                    "the refusal names the mount: " + refused);
            mount.rollbackTransaction(tx);
        } finally {
            mount.shutdown();
        }
    }

    @Test
    @DisplayName("the invariant: the range result = the load-all filtered by the same stage span")
    public void theRangeAgreesWithTheLoadAllCrossCheck() throws Exception {
        fill(200);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final Collection<StageNote> all = storage.load(StageNote.class, tx);
        final Collection<StageNote> ranged = storage.load(StageNote.class, "by_stage",
                byOrdinal(Stage.OPEN, Stage.DONE), tx);
        final long expected = all.stream().filter(n ->
                n.getStage() == Stage.OPEN || n.getStage() == Stage.WIP || n.getStage() == Stage.DONE).count();
        assertEquals(expected, ranged.size(), "the load-all cross-check agrees with the ordinal range");
        assertEquals(150, ranged.size(), "OPEN+WIP+DONE = 150 of the 200 cycling records");
        storage.rollbackTransaction(tx);
    }
}
