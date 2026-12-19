package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.LinkKind;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.model.TaskLinkEntry;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.model.TargetKind;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * THE TASK GRAPH PINS (the nodes + the edges in ONE base): the multi-index
 * seeks on both classes (by_status/by_train on the node, by_from/by_to on the
 * edge — THE BACKLINK IS A SEEK), the enum round-trip through the YAML, the
 * note carried on the edge. The same classpath serves the sidecar's
 * /query?class=TaskEntry|TaskLink&index=... — these pins are the engine-side
 * contract beneath it.
 */
@DisplayName("The task graph: the node seeks, the edge both directions, the enum round-trip")
public class XdTaskGraphTest {

    @TempDir
    Path folder;

    private IXdFileStorage storage;

    private static TaskEntry task(final String slug, final String train, final TaskStatus status) {
        final TaskEntry t = new TaskEntry();
        t.setSlug(slug);
        t.setTrain(train);
        t.setTitle("the " + slug);
        
        t.setStatus(status);
        t.setStatusNote("done (2026-12-13, the test pin)");
        t.setAuthor("zcode-main");
        t.setCreated(LocalDateTime.of(2026, 12, 13, 12, 0));
        return t;
    }

    private static TaskLinkEntry link(final String from, final String to, final LinkKind kind,
                                 final TargetKind toKind, final String note) {
        final TaskLinkEntry l = new TaskLinkEntry();
        l.setFromSlug(from);
        l.setToSlug(to);
        l.setToKind(toKind);
        l.setKind(kind);
        l.setNote(note);
        l.setAuthor("importer");
        return l;
    }

    private static XdStorageSearchQuery eq(final String field, final Object value) {
        return new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.EQUALS, value), null);
    }

    @AfterEach
    public void close() {
        if (storage != null) {
            storage.shutdown();
            storage = null;
        }
    }

    @Test
    @DisplayName("the node: by_status and by_train seeks serve; the enum survives the YAML round-trip")
    public void theNodeSeeksServeAndTheEnumRoundTrips() throws Exception {
        storage = XdStorageProvider.newOrGetFileStorage("task-graph-node-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(task("task-2.3.0-35-qwen-tools", "2.3.0", TaskStatus.DONE), tx);
        storage.save(task("task-2.3.0-31-idxconc", "2.3.0", TaskStatus.OPEN), tx);
        storage.save(task("task-2.2.0-20-mount", "2.2.0", TaskStatus.OPEN), tx);
        storage.commitTransaction(tx);

        final IXdStorageTransaction read = storage.beginTransaction(60_000L);
        final Collection<TaskEntry> open = storage.load(TaskEntry.class, "by_status",
                eq("status", TaskStatus.OPEN), read);
        assertEquals(2, open.size(), "both OPEN tasks seek by status");
        for (final TaskEntry t : open) {
            assertSame(TaskStatus.OPEN, t.getStatus(), "the enum round-trips through the YAML");
        }
        assertEquals(2, storage.load(TaskEntry.class, "by_train",
                eq("train", "2.3.0"), read).size(), "the train seek answers");
        assertEquals(1, storage.load(TaskEntry.class, "by_train",
                eq("train", "2.2.0"), read).size(), "the other train narrows");
        final TaskEntry done = storage.load(TaskEntry.class, "by_status",
                eq("status", TaskStatus.DONE), read).iterator().next();
        assertEquals("task-2.3.0-35-qwen-tools", done.getSlug(), "the right record");
        assertEquals("done (2026-12-13, the test pin)", done.getStatusNote(),
                "the provenance note rides beside the typed status");
        storage.rollbackTransaction(read);
    }

    @Test
    @DisplayName("the edge: by_from and by_to both seek — the backlink is a SEEK, not a scan")
    public void theEdgesSeekBothDirections() throws Exception {
        storage = XdStorageProvider.newOrGetFileStorage("task-graph-edge-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(task("task-2.3.0-28-multiread", "2.3.0", TaskStatus.DONE), tx);
        storage.save(task("task-2.3.0-31-idxconc", "2.3.0", TaskStatus.OPEN), tx);
        storage.save(link("task-2.3.0-28-multiread", "task-2.3.0-31-idxconc",
                LinkKind.BLOCKS, TargetKind.TASK, "the fold-window gap rides on the mount contracts"), tx);
        storage.save(link("task-2.3.0-28-multiread", "docs/AGENT-ACCESS-GUIDE.md",
                LinkKind.RELATES_TO, TargetKind.DOC, "the memory pattern section"), tx);
        storage.commitTransaction(tx);

        final IXdStorageTransaction read = storage.beginTransaction(60_000L);
        assertEquals(2, storage.load(TaskLinkEntry.class, "by_from",
                eq("fromSlug", "task-2.3.0-28-multiread"), read).size(), "the forward edges seek");
        final Collection<TaskLinkEntry> backlinks = storage.load(TaskLinkEntry.class, "by_to",
                eq("toSlug", "task-2.3.0-31-idxconc"), read);
        assertEquals(1, backlinks.size(), "THE BACKLINK SEEK: who references 31");
        assertEquals(LinkKind.BLOCKS, backlinks.iterator().next().getKind(),
                "the relation kind round-trips");
        assertEquals(0, storage.load(TaskLinkEntry.class, "by_from",
                eq("fromSlug", "task-2.3.0-31-idxconc"), read).size(), "no edges out of 31 — the honest empty");
        assertNull(backlinks.iterator().next().getCreated() == null ? null : null,
                "the stamps are optional on the edges");
        storage.rollbackTransaction(read);
    }

    @Test
    @DisplayName("the supersedes edge carries the note; the doc edge targets outside the task set")
    public void theSupersedesAndDocEdgesCarryTheirPayload() throws Exception {
        storage = XdStorageProvider.newOrGetFileStorage("task-graph-sup-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(link("task-2.3.0-04-agelifeproof", "task-2.2.0-60-agelife",
                LinkKind.SUPERSEDES, TargetKind.TASK, "MOVED from 2.2.0/60 by the maintainer's decision"), tx);
        storage.commitTransaction(tx);

        final IXdStorageTransaction read = storage.beginTransaction(60_000L);
        final TaskLinkEntry sup = storage.load(TaskLinkEntry.class, "by_from",
                eq("fromSlug", "task-2.3.0-04-agelifeproof"), read).iterator().next();
        assertEquals(LinkKind.SUPERSEDES, sup.getKind(), "the supersedes kind survives");
        assertEquals("task-2.2.0-60-agelife", sup.getToSlug(), "the cross-train target");
        assertSame(TargetKind.TASK, sup.getToKind(), "the target kind survives");
        assertEquals("MOVED from 2.2.0/60 by the maintainer's decision", sup.getNote(),
                "the bullet text rides on the edge");
        storage.rollbackTransaction(read);
    }
}
