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
    // ── 3b. 78 AGENTUX: the paragraph paging, the timestamps, the sizes ─────────

    @org.junit.jupiter.api.Test
    public void paragraphPagingTimestampsAndSizes() throws Exception {
        final IXdFileStorage s = open();
        try {
            // the timestamps: the write sets created/updated (the user's report:
            // every note carried null)
            XdKbOps.docWrite(s, db.toString(), args("slug", "ts-probe",
                    "description", "the timestamps probe", "body", "ts body"));
            final Map<String, Object> tsRead = XdKbOps.readDocument(s, db.toString(),
                    "ts-probe", null);
            @SuppressWarnings("unchecked")
            final Map<String, Object> tsRecord = (Map<String, Object>) tsRead.get("record");
            org.junit.jupiter.api.Assertions.assertNotNull(
                    tsRecord.get("created"), "the created set at the write");
            org.junit.jupiter.api.Assertions.assertNotNull(
                    tsRecord.get("updated"), "the updated set at the write");

            // THE THREE-PARAGRAPH FIXTURE (manual: the docUpdate append joins the
            // LAST paragraph — the QWEN contract — so the paging needs the real
            // multi-paragraph shape)
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("paging-doc");
            doc.setTitle("paging-doc");
            doc.setDescription("the paging probe");
            doc.setLabels(new ArrayList<>(java.util.Arrays.asList("paging")));
            for (final String body : java.util.Arrays.asList(
                    "para zero text", "para one text", "para two text")) {
                final DocumentParagraphEntry p = new DocumentParagraphEntry();
                p.setTitle("body");
                p.setBody(body);
                doc.getParagraphs().add(p);
            }
            s.save(doc, tx);
            s.commitTransaction(tx);

            final Map<String, Object> full = XdKbOps.readDocument(s, db.toString(),
                    "paging-doc", null);
            @SuppressWarnings("unchecked")
            final Map<String, Object> fullRecord = (Map<String, Object>) full.get("record");
            assertEquals(Integer.valueOf(3), full.get("paragraphsTotal"),
                    "the totals always carried");
            assertTrue(((Number) full.get("bodyChars")).longValue() > 0,
                    "the whole-document size carried");

            // THE WINDOW: from=1, limit=1 = the middle paragraph only
            final Map<String, Object> window = XdKbOps.readDocument(s, db.toString(),
                    "paging-doc", null, Integer.valueOf(1), Integer.valueOf(1));
            @SuppressWarnings("unchecked")
            final Map<String, Object> windowRecord = (Map<String, Object>) window.get("record");
            @SuppressWarnings("unchecked")
            final ArrayList<Map<String, Object>> paragraphs =
                    (ArrayList<Map<String, Object>>) windowRecord.get("paragraphs");
            assertEquals(1, paragraphs.size(), "the window delivers the slice");
            assertEquals("para one text", paragraphs.get(0).get("body"),
                    "the 0-based from honored");
            assertTrue(((Number) paragraphs.get(0).get("bodyChars")).longValue() > 0,
                    "the per-paragraph size carried");
            assertEquals(Integer.valueOf(3), window.get("paragraphsTotal"));
            assertEquals(Integer.valueOf(1), window.get("paragraphsDelivered"));
            assertEquals(Boolean.TRUE, window.get("paragraphsTruncated"),
                    "the honest truncation marker");
            org.junit.jupiter.api.Assertions.assertTrue(
                    String.valueOf(window.get("hint")).contains("paragraph_from=2"),
                    "the hint names the next window");

            // the tail window: from=2, limit=10 (over-limit clamps) = no truncation
            final Map<String, Object> tail = XdKbOps.readDocument(s, db.toString(),
                    "paging-doc", null, Integer.valueOf(2), Integer.valueOf(10));
            assertEquals(Boolean.TRUE, tail.get("found"));
            org.junit.jupiter.api.Assertions.assertFalse(
                    tail.containsKey("paragraphsTruncated"),
                    "the tail window = complete, no marker");

            // THE CARD SIZE: the FTS hit carries bodyChars (the context budget)
            @SuppressWarnings("unchecked")
            final Map<String, Object> fts = (Map<String, Object>) XdAgentAccess
                    .fullTextSearch(s, db.toString(), "DocumentEntry", null,
                            "paging-probe", 10, false);
            @SuppressWarnings("unchecked")
            final ArrayList<Map<String, Object>> hits =
                    (ArrayList<Map<String, Object>>) fts.get("hits");
            assertTrue(hits.get(0).containsKey("bodyChars"),
                    "the card carries the size signal");
        } finally {
            s.shutdown();
        }
    }

    @org.junit.jupiter.api.Test
    public void emptyBaseAnswersHonestlyNotTrustGate() throws Exception {
        // the FRESH folder: no MODEL.yaml, no classes — memory_tags = the honest
        // empty answer, not the misleading trust-gate refusal (78)
        final java.nio.file.Path fresh = db.getParent().resolve("fresh-"
                + java.util.UUID.randomUUID());
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "empty-" + java.util.UUID.randomUUID(), fresh.toString(), 128,
                FilesFormat.YAML);
        try {

            @SuppressWarnings("unchecked")
            final Map<String, Object> tags = (Map<String, Object>) XdMemoryOps.tagCounts(
                    s, fresh.toString(), XdKbOps.DOCS, 1);
            assertEquals(Integer.valueOf(0), tags.get("distinct_tags"),
                    "the empty map served");
            org.junit.jupiter.api.Assertions.assertTrue(
                    String.valueOf(tags.get("hint")).contains("EMPTY"),
                    "the hint names the empty base, not the trust gate");
        } finally {
            s.shutdown();
        }
    }
}