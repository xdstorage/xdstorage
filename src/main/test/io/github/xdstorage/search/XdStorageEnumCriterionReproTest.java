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

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SEARCHFIX 70, PHASE-0 repro: BUG-3 — an ENUM criterion on a search-indexed enum
 * field never matches (the write side stores the CONSTANT NAME via .name(); the
 * read side's compareMixedKeys falls back to comparing the enum's toString() —
 * «TaskStatus.TODO» vs «TODO» — which never matches). EXPECTED: LIVE.
 *
 * <p>The probe asserts the OBSERVED behavior both ways: the enum-object criterion
 * (the pre-fix user shape) and the .name()-string criterion (the workaround). If
 * the string shape already matches while the enum shape does not, BUG-3 = LIVE
 * and the fix = the enum→name() normalization on the read side.</p>
 */
@DisplayName("PHASE-0 repro BUG-3: enum-критерий vs .name()-строка на enum-поле")
public class XdStorageEnumCriterionReproTest {

    public enum TaskStatus { TODO, IN_PROGRESS, DONE }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "task_by_status", indexFieldNames = {"status"}, t = 64)
    public static class Task {
        @XdStorageObjectId
        private Long id;
        private String title;
        private TaskStatus status;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
        public TaskStatus getStatus() { return status; }
        public void setStatus(final TaskStatus status) { this.status = status; }
    }

    @TempDir
    Path folder;

    private void seed(final int count) throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("enum-seed-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < count; i++) {
                final Task t = new Task();
                t.setId((long) (1000 + i));
                t.setTitle("task-" + i);
                t.setStatus(i % 2 == 0 ? TaskStatus.TODO : TaskStatus.DONE);
                storage.save(t, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("repro: EQUALS enum-объектом vs EQUALS .name()-строкой на enum-поле")
    public void enumCriterionRepro_BothShapes() throws Exception {
        seed(4);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("enum-repro-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        try {
            // the ENUM-object criterion (the user's pre-workaround shape)
            int viaEnum = -1;
            String enumOutcome;
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                final java.util.Collection<Task> found = storage.load(Task.class, "task_by_status",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO), null), tx);
                viaEnum = found.size();
                tx.rollback();
                enumOutcome = "served " + viaEnum;
            } catch (final Exception e) {
                enumOutcome = "REFUSED: " + e;
            }
            System.out.println("[SR70-BUG3] enum-object criterion: " + enumOutcome);

            // the .name()-string criterion (the documented workaround shape)
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final java.util.Collection<Task> viaName = storage.load(Task.class, "task_by_status",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "TODO"), null), tx);
            final int nameCount = viaName.size();
            tx.rollback();
            System.out.println("[SR70-BUG3] .name()-string criterion: served " + nameCount);

            System.out.println("[SR70-BUG3] VERDICT: enum=" + viaEnum + " name=" + nameCount
                    + " => " + (viaEnum == nameCount ? "FIXED/WORKS" : "LIVE (the enum shape misses)"));
            assertEquals(2, nameCount, "the .name() shape serves the 2 TODO records");
            assertEquals(2, viaEnum, "the enum shape must match the same records (the fix target)");
        } finally {
            storage.shutdown();
        }
    }
}
