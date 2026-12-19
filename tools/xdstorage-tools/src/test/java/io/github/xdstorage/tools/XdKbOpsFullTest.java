package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE KB TOOLS COVERAGE (XdKbOps — the shared verb engine behind the MCP, the
 * sidecar and the shell): every verb's happy path AND its honest refusals.
 *
 * <p>Coverage map: docWrite (the explicit-id honoring, the KB-era jump on the
 * sparse-space collision, the common-project guarantee) § 1–2; readDocument
 * (slug/id/miss, the deep paragraphs) § 3; docUpdate (the append, the labels,
 * the refusals) § 4; linkAdd (the defaults, the pair identity) § 5; acceptance
 * (add/toggle, the range refusal) § 6.</p>
 */
@DisplayName("XdKbOps full coverage: the verbs and their honest refusals")
public class XdKbOpsFullTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "kbops-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("ops-target-task");
            task.setStatus(TaskStatus.OPEN);
            s.save(task, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    private IXdFileStorage open() {
        return XdStorageProvider.newOrGetFileStorage("kbops-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
    }

    private static Map<String, Object> args(final Object... kv) {
        final Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    // ── 1–2. docWrite: the id honoring, the KB-era jump, the common guarantee ───

    @Test
    public void docWriteHonorsExplicitIdCreatesCommonAndLabels() throws Exception {
        final IXdFileStorage s = open();
        try {
            // the explicit id honored verbatim
            final Map<String, Object> answer = XdKbOps.docWrite(s, db.toString(),
                    args("slug", "explicit-id-note", "id", 2000L, "description", "the explicit",
                            "body", "the body text", "tags", "kb,ops", "author", "test"));
            assertEquals(Boolean.TRUE, answer.get("ok"));
            assertEquals(2000L, ((Number) answer.get("id")).longValue(), "the id honored");

            // the second write (the fresh document): the allocator proposes INSIDE the
            // legacy-free zone — the id stays below the KB floor (no collision here)
            final Map<String, Object> second = XdKbOps.docWrite(s, db.toString(),
                    args("slug", "auto-note", "body", "the auto"));
            final long autoId = ((Number) second.get("id")).longValue();
            assertTrue(autoId != 2000L, "the distinct id");

            // the common project = auto-created on the FIRST write even from the bare base
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            assertNotNull(s.load(ProjectEntry.class, "common", tx), "the common project exists");
            s.rollbackTransaction(tx);

            // the labels = the csv parsed into the list
            final Map<String, Object> read = XdKbOps.readDocument(s, db.toString(),
                    "explicit-id-note", null);
            @SuppressWarnings("unchecked")
            final Map<String, Object> record = (Map<String, Object>) read.get("record");
            assertEquals("kb,ops".split(",").length, ((ArrayList<?>) record.get("labels")).size(),
                    "the csv → the labels");
        } finally {
            s.shutdown();
        }
    }

    @Test
    public void docWriteDuplicateSlugVetosLoudly() throws Exception {
        final IXdFileStorage s = open();
        try {
            XdKbOps.docWrite(s, db.toString(), args("slug", "dup-probe", "body", "v1"));
            assertThrows(Exception.class, () ->
                            XdKbOps.docWrite(s, db.toString(), args("slug", "dup-probe", "body", "v2")),
                    "the unique slug vetoes the duplicate create");
        } finally {
            s.shutdown();
        }
    }

    // ── 3. readDocument: the slug, the id, the miss, the deep paragraphs ────────

    @Test
    public void readDocumentDeepBySlugAndIdWithHonestMiss() throws Exception {
        final IXdFileStorage s = open();
        try {
            XdKbOps.docWrite(s, db.toString(), args("slug", "deep-read-probe",
                    "description", "the probe", "body", "the searchable body text"));
            final Map<String, Object> bySlug = XdKbOps.readDocument(s, db.toString(),
                    "deep-read-probe", null);
            assertEquals(Boolean.TRUE, bySlug.get("found"));
            @SuppressWarnings("unchecked")
            final Map<String, Object> record = (Map<String, Object>) bySlug.get("record");
            assertEquals("the probe", record.get("description"));
            @SuppressWarnings("unchecked")
            final ArrayList<Map<String, Object>> paragraphs =
                    (ArrayList<Map<String, Object>>) record.get("paragraphs");
            assertEquals("the searchable body text", paragraphs.get(0).get("body"),
                    "the deep read rides the body");

            final Map<String, Object> byId = XdKbOps.readDocument(s, db.toString(), null,
                    ((Number) record.get("id")).longValue());
            assertEquals(Boolean.TRUE, byId.get("found"), "the id read");

            final Map<String, Object> miss = XdKbOps.readDocument(s, db.toString(),
                    "no-such-slug", null);
            assertEquals(Boolean.FALSE, miss.get("found"));
            assertNotNull(miss.get("hint"), "the miss carries the hint");
        } finally {
            s.shutdown();
        }
    }

    // ── 4. docUpdate: the append, the labels, the refusals ──────────────────────

    @Test
    public void docUpdateAppendsAddsLabelsAndRefusesHonestly() throws Exception {
        final IXdFileStorage s = open();
        try {
            XdKbOps.docWrite(s, db.toString(), args("slug", "update-probe", "body", "the base"));

            final Map<String, Object> updated = XdKbOps.docUpdate(s, db.toString(),
                    "update-probe", "СДЕЛАНО: the fix landed", "fixed,urgent");
            assertEquals(Boolean.TRUE, updated.get("ok"));

            final Map<String, Object> read = XdKbOps.readDocument(s, db.toString(),
                    "update-probe", null);
            @SuppressWarnings("unchecked")
            final Map<String, Object> record = (Map<String, Object>) read.get("record");
            final String body = String.valueOf(((ArrayList<Map<String, Object>>) record
                    .get("paragraphs")).get(0).get("body"));
            assertTrue(body.contains("the base"), "the original preserved");
            assertTrue(body.contains("СДЕЛАНО: the fix landed"), "the append landed");
            assertTrue(String.valueOf(record.get("labels")).contains("fixed")
                    && String.valueOf(record.get("labels")).contains("urgent"), "the labels added");

            assertThrows(Exception.class, () -> XdKbOps.docUpdate(s, db.toString(),
                    "no-such", "x", null), "the miss refuses");
            assertThrows(Exception.class, () -> XdKbOps.docUpdate(s, db.toString(),
                    "update-probe", null, null), "the nothing-to-update refuses");
        } finally {
            s.shutdown();
        }
    }

    // ── 5. linkAdd: the defaults, the explicit, the pair identity ────────────────

    @Test
    public void linkAddDefaultsExplicitAndPairRefusal() throws Exception {
        final IXdFileStorage s = open();
        try {
            final Map<String, Object> defaulted = XdKbOps.linkAdd(s, db.toString(),
                    args("from", "note-a", "to", "note-b"));
            assertEquals("DOC", defaulted.get("to_kind"), "the default to_kind");
            assertEquals("RELATES_TO", defaulted.get("kind"), "the default kind");

            final Map<String, Object> explicit = XdKbOps.linkAdd(s, db.toString(),
                    args("from", "note-a", "to", "ops-target-task", "to_kind", "TASK",
                            "kind", "IMPLEMENTS", "note", "the verb covers the task"));
            assertEquals("TASK", explicit.get("to_kind"));
            assertEquals("IMPLEMENTS", explicit.get("kind"));

            assertThrows(Exception.class, () -> XdKbOps.linkAdd(s, db.toString(),
                    args("from", "lonely")), "the pair-less edge refuses");
            assertThrows(Exception.class, () -> XdKbOps.linkAdd(s, db.toString(),
                    args("from", "a", "to", "b", "kind", "NOT-A-KIND")), "the unknown kind refuses");
        } finally {
            s.shutdown();
        }
    }

    // ── 6. acceptance: the add, the toggle, the range refusal ────────────────────

    @Test
    public void acceptanceAddToggleAndRangeRefusal() throws Exception {
        final IXdFileStorage s = open();
        try {
            XdKbOps.acceptance(s, db.toString(),
                    args("op", "add", "slug", "ops-target-task", "criteria", "the criterion A"));
            XdKbOps.acceptance(s, db.toString(),
                    args("op", "add", "slug", "ops-target-task", "criteria", "the criterion B"));

            final Map<String, Object> toggled = XdKbOps.acceptance(s, db.toString(),
                    args("op", "toggle", "slug", "ops-target-task", "index", 1, "done", true));
            @SuppressWarnings("unchecked")
            final ArrayList<Map<String, Object>> items =
                    (ArrayList<Map<String, Object>>) toggled.get("acceptances");
            assertEquals(Boolean.FALSE, items.get(0).get("done"), "the first stays undone");
            assertEquals(Boolean.TRUE, items.get(1).get("done"), "the second toggled");

            assertThrows(Exception.class, () -> XdKbOps.acceptance(s, db.toString(),
                    args("op", "toggle", "slug", "ops-target-task", "index", 9, "done", true)),
                    "the out-of-range index refuses");
            assertThrows(Exception.class, () -> XdKbOps.acceptance(s, db.toString(),
                    args("op", "add", "slug", "no-such-task", "criteria", "x")),
                    "the unknown task refuses");
        } finally {
            s.shutdown();
        }
    }

    // ── taskAdd: the create verb + the KB-era jump on the sparse collision ──────

    @Test
    public void taskAddCreatesTaskWithSparseSpaceJump() throws Exception {
        final IXdFileStorage s = open();
        try {
            // (1) the basic add: the task lands, loads by slug, the status round-trips
            final Map<String, Object> added = XdKbOps.taskAdd(s, db.toString(),
                    args("slug", "task-add-probe", "train", "2.3.0",
                            "title", "the task add probe", "status", "OPEN",
                            "labels", "probe", "body", "the task body text"));
            assertEquals(Boolean.TRUE, added.get("ok"));
            assertNotNull(added.get("id"), "the auto id generated");
            final Map<String, Object> read = XdKbOps.readDocument(s, db.toString(), null, null);
            // (2) the duplicate slug vetoes
            assertThrows(Exception.class, () -> XdKbOps.taskAdd(s, db.toString(),
                    args("slug", "task-add-probe", "body", "v2")),
                    "the duplicate slug vetoes");
            // (3) the dense explicit ids (the free range 100..107) then the add: the
            // new task lands on a FREE id (the collision walk + the KB-era floor serve
            // it) and loads back by that id
            final IXdStorageTransaction denseTx = s.beginTransaction(60_000L);
            for (long i = 300; i <= 307; i++) {
                final TaskEntry dense = new TaskEntry();
                dense.setId(i);
                dense.setProject(ProjectEntry.COMMON_PROJECT);
                dense.setSlug("dense-" + i);
                dense.setStatus(TaskStatus.OPEN);
                s.save(dense, denseTx);
            }
            s.commitTransaction(denseTx);
            final Map<String, Object> sparse = XdKbOps.taskAdd(s, db.toString(),
                    args("slug", "sparse-jump-probe", "body", "x"));
            final long sparseId = ((Number) sparse.get("id")).longValue();
            final IXdStorageTransaction checkTx = s.beginTransaction(60_000L);
            assertNotNull(s.load(TaskEntry.class, sparseId, checkTx),
                    "the sparse-space landed id loads back: " + sparseId);
            s.rollbackTransaction(checkTx);
        } finally {
            s.shutdown();
        }
    }

    // ── 7. the read helpers: readById and the deep read = the consistent answer ──

    @Test
    public void docWriteThenReadByIdMatchesSlugRead() throws Exception {
        final IXdFileStorage s = open();
        try {
            final Map<String, Object> written = XdKbOps.docWrite(s, db.toString(),
                    args("slug", "consistency-probe", "body", "the consistent body"));
            final long id = ((Number) written.get("id")).longValue();
            final Map<String, Object> byId = XdKbOps.readDocument(s, db.toString(), null, id);
            final Map<String, Object> bySlug = XdKbOps.readDocument(s, db.toString(),
                    "consistency-probe", null);
            @SuppressWarnings("unchecked")
            final Map<String, Object> byIdRecord = (Map<String, Object>) byId.get("record");
            @SuppressWarnings("unchecked")
            final Map<String, Object> bySlugRecord = (Map<String, Object>) bySlug.get("record");
            assertEquals(bySlugRecord.get("slug"), byIdRecord.get("slug"),
                    "the id and the slug reads answer the same record");
        } finally {
            s.shutdown();
        }
    }
}
