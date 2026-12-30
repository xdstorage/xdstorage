package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE KB SURFACES COVERAGE: the same verbs served by the three agent/operator
 * surfaces, pinned over the KB model —
 * (A) XdMemoryOps (the read family behind memory_*),
 * (B) the shell's KB commands (XdShell — the operator's seat),
 * (C) the sidecar's KB routes (POST /document, /link, /acceptance + the deep
 * GET /document).
 */
@DisplayName("KB surfaces: the memory ops, the shell commands, the sidecar routes")
public class XdKbSurfacesFullTest {

    @TempDir
    Path folder;

    private Path db;

    @BeforeEach
    public void seed() throws Exception {
        db = folder.resolve("db");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "surf-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("surf-guide");
            doc.setType(DocumentType.GUIDE);
            doc.setTitle("surf-guide");
            doc.setDescription("the surface probe guide mentioning SURFACE-TOKEN");
            doc.setLabels(new ArrayList<>(Arrays.asList("surf", "guide", "facet-two")));
            final DocumentParagraphEntry p = new DocumentParagraphEntry();
            p.setTitle("body");
            p.setBody("the body carrying BODY-TOKEN");
            doc.setParagraphs(new ArrayList<>(Arrays.asList(p)));
            s.save(doc, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("surf-task");
            task.setTitle("surf-task");
            task.setTrain("2.3.0");
            task.setStatus(TaskStatus.OPEN);
            s.save(task, tx);
            // declare TaskLinkEntry for the links family (declare-on-first-save)
            final io.github.xdstorage.model.TaskLinkEntry seedEdge =
                    new io.github.xdstorage.model.TaskLinkEntry();
            seedEdge.setFromSlug("seed");
            seedEdge.setToSlug("surf-task");
            seedEdge.setAuthor("test");
            s.save(seedEdge, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    private IXdFileStorage open() {
        return XdStorageProvider.newOrGetFileStorage("surf-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
    }

    // ── A. XdMemoryOps — the read family ────────────────────────────────────────

    @Test
    public void memoryOpsServeTheKbModel() throws Exception {
        final IXdFileStorage s = open();
        try {
            // tagCounts: the labels histogram with the min filter
            @SuppressWarnings("unchecked")
            final Map<String, Object> tags = (Map<String, Object>) XdMemoryOps.tagCounts(
                    s, db.toString(), XdKbOps.DOCS, 2);
            assertEquals("DocumentEntry", tags.get("class"));
            @SuppressWarnings("unchecked")
            final java.util.Map<String, Number> tagMap = (java.util.Map<String, Number>) tags.get("labels");
            assertFalse(tagMap.containsKey("facet-two"), "the singleton dropped by min_count=2");

            // search by the tags → the document found
            @SuppressWarnings("unchecked")
            final Map<String, Object> tagged = (Map<String, Object>) XdMemoryOps.search(
                    s, db.toString(), XdKbOps.DOCS, "surf", null, null, 10);
            assertEquals(1, ((Number) tagged.get("count")).intValue(), "the tag search finds the seeded document");

            // search by the text over the description (the scalars)
            @SuppressWarnings("unchecked")
            final Map<String, Object> textSearch = (Map<String, Object>) XdMemoryOps.search(
                    s, db.toString(), XdKbOps.DOCS, null, "surface-token", "description", 10);
            assertEquals(1, ((Number) textSearch.get("count")).intValue(), "the scalar text search finds it");

            // tasks: by status + the train narrowing
            @SuppressWarnings("unchecked")
            final Map<String, Object> tasks = (Map<String, Object>) XdMemoryOps.tasks(
                    s, db.toString(), "OPEN", "2.3.0", null);
            assertEquals(1, ((Number) tasks.get("count")).intValue(), "the OPEN 2.3.0 task seeks");

            // links: the honest empty + the dir validation
            @SuppressWarnings("unchecked")
            final Map<String, Object> links = (Map<String, Object>) XdMemoryOps.links(
                    s, db.toString(), "surf-task", "to");
            assertEquals(1, ((Number) links.get("count")).intValue(),
                    "the seeded edge answers the backlink seek");
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> XdMemoryOps.links(s, db.toString(), "x", "sideways"),
                    "the wrong dir refuses");

            // recent + the range
            @SuppressWarnings("unchecked")
            final Map<String, Object> recent = (Map<String, Object>) XdMemoryOps.recent(
                    s, db.toString(), XdKbOps.DOCS, 5);
            assertEquals(1, ((Number) recent.get("count")).intValue(), "the recent lists the document");

            // 73 SEARCHFIX (the QWEN addendum #18): the multi-word text = the
            // WORD-LEVEL AND over the concatenated fields. The two words live in
            // DIFFERENT fields («surf-guide» = the slug, «surface-token» = the
            // description) — the legacy single-substring match answered 0 here.
            @SuppressWarnings("unchecked")
            final Map<String, Object> multi = (Map<String, Object>) XdMemoryOps.search(
                    s, db.toString(), XdKbOps.DOCS, null, "surface-token surf-guide", null, 10);
            assertEquals(1, ((Number) multi.get("count")).intValue(),
                    "the cross-field word-AND finds the document");
            assertEquals("and-of-words", multi.get("mode"), "the multi-word mode named");
            // the AND stays honest: a word that no field carries = the honest zero
            @SuppressWarnings("unchecked")
            final Map<String, Object> missing = (Map<String, Object>) XdMemoryOps.search(
                    s, db.toString(), XdKbOps.DOCS, null, "surface-token absent-word", null, 10);
            assertEquals(0, ((Number) missing.get("count")).intValue(),
                    "the AND narrowing holds on the missing word");
            // the single word keeps the substring shape
            @SuppressWarnings("unchecked")
            final Map<String, Object> single = (Map<String, Object>) XdMemoryOps.search(
                    s, db.toString(), XdKbOps.DOCS, null, "surface", null, 10);
            assertEquals(1, ((Number) single.get("count")).intValue(),
                    "the single word answers as before");
            assertEquals("substring", single.get("mode"), "the single-word mode named");

            // 80 KBFRICTION F2: THE CROSS-CLASS UNION — the omitted class = the
            // search over every FTS-declared class; «surf» matches the document
            // (the labels = the FTS field) AND the task (the title = the FTS
            // field); every card names its class
            @SuppressWarnings("unchecked")
            final Map<String, Object> union = (Map<String, Object>) XdAgentAccess
                    .fullTextSearch(s, db.toString(), null, null, "surf", 10, false);
            assertEquals("all", union.get("class"), "the union answer names class=all");
            @SuppressWarnings("unchecked")
            final java.util.List<Map<String, Object>> unionHits =
                    (java.util.List<Map<String, Object>>) union.get("hits");
            assertFalse(unionHits.isEmpty(), "the union finds the cross-class matches");
            final java.util.Set<String> classes = new java.util.HashSet<>();
            for (final Map<String, Object> h : unionHits) {
                assertTrue(h.containsKey("class"), "every card names its class");
                classes.add(String.valueOf(h.get("class")));
            }
            assertTrue(classes.contains("DocumentEntry"),
                    "the document class in the union: " + classes);
            assertTrue(classes.contains("TaskEntry"),
                    "the task class in the union: " + classes);
            @SuppressWarnings("unchecked")
            final java.util.List<String> searched =
                    (java.util.List<String>) union.get("searched");
            assertFalse(searched.isEmpty(), "the searched classes named");

            // THE NARROWING: the per-class path unchanged (the same query, one class)
            @SuppressWarnings("unchecked")
            final Map<String, Object> narrow = (Map<String, Object>) XdAgentAccess
                    .fullTextSearch(s, db.toString(), "TaskEntry", null, "surf", 10, false);
            @SuppressWarnings("unchecked")
            final java.util.List<Map<String, Object>> narrowHits =
                    (java.util.List<Map<String, Object>>) narrow.get("hits");
            assertFalse(narrowHits.isEmpty(), "the narrowed search finds the task");
            for (final Map<String, Object> h : narrowHits) {
                assertEquals("TaskEntry", h.get("class"),
                        "the narrowed cards stay in the class");
            }
        } finally {
            s.shutdown();
        }
    }

    // ── B. The shell's KB commands ──────────────────────────────────────────────

    @Test
    public void shellKbCommandsServeReadsWritesAndGate() {
        // (1) the LOCKED shell: the KB writes refuse, the reads serve
        final XdShell.Session locked = new XdShell.Session(false);
        locked.process("open " + db);
        assertTrue(locked.process("note x \"d\" \"b\"").get(0).contains("--write"),
                "the locked note refuses with the way out");
        assertTrue(locked.process("doc surf-guide").get(0).contains("surf-guide"),
                "the locked doc reads");
        locked.close();   // THE ONE-SEAT-PER-JVM: the engine refuses the second open
                          // of the folder while this JVM holds it — close before the write

        // (2) the WRITE shell: the full KB cycle through the commands
        final XdShell.Session w = new XdShell.Session(true);
        w.process("open " + db);
        w.process("note shell-note \"the shell write\" \"the shell body text\" shell,kb");
        final java.util.List<String> doc = w.process("doc shell-note");
        assertTrue(doc.stream().anyMatch(l -> l.contains("the shell body text")),
                "the deep read renders the body: " + doc);
        w.process("append shell-note СДЕЛАНО: the shell append");
        assertTrue(w.process("doc shell-note").stream()
                .anyMatch(l -> l.contains("the shell append")), "the append lands");
        w.process("link shell-note surf-task TASK IMPLEMENTS");
        final java.util.List<String> labels = w.process("labels 1");
        assertTrue(labels.get(0).contains("shell"), "the labels map lists the new facet: " + labels);
        w.process("accept surf-task the first criterion");
        final java.util.List<String> toggled = w.process("accept surf-task 0 done");
        assertTrue(toggled.stream().anyMatch(l -> l.contains("[x]")), "the toggle renders: " + toggled);
    }

    // ── C. The sidecar's KB routes ──────────────────────────────────────────────

    private XdSidecar.Serving serving;

    @AfterEach
    public void stopSidecar() {
        if (serving != null) {
            serving.server.stop(0);
            try {
                serving.storage.shutdown();
            } catch (final Throwable ignored) {
            }
            serving = null;
        }
    }

    private String httpGet(final String path) throws Exception {
        final HttpURLConnection c = (HttpURLConnection) new URL(
                "http://127.0.0.1:" + serving.server.getAddress().getPort() + path).openConnection();
        final BufferedReader reader = new BufferedReader(new InputStreamReader(
                c.getInputStream(), StandardCharsets.UTF_8));
        final StringBuilder sb = new StringBuilder();
        for (String line; (line = reader.readLine()) != null; ) {
            sb.append(line);
        }
        reader.close();
        return sb.toString();
    }

    private String httpPost(final String path, final String body) throws Exception {
        final HttpURLConnection c = (HttpURLConnection) new URL(
                "http://127.0.0.1:" + serving.server.getAddress().getPort() + path).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (final OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        final BufferedReader reader = new BufferedReader(new InputStreamReader(
                c.getInputStream(), StandardCharsets.UTF_8));
        final StringBuilder sb = new StringBuilder();
        for (String line; (line = reader.readLine()) != null; ) {
            sb.append(line);
        }
        reader.close();
        return sb.toString();
    }

    @Test
    public void sidecarKbRoutesServe() throws Exception {
        serving = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");

        // GET /document — the deep read
        final String deep = httpGet("/document?slug=surf-guide");
        assertTrue(deep.contains("SURFACE-TOKEN"), "the description rides");
        assertTrue(deep.contains("BODY-TOKEN"), "the paragraphs hydrate on the deep read");

        // POST /document — the create
        final String created = httpPost("/document", "{\"slug\":\"route-note\","
                + "\"description\":\"the route create\",\"body\":\"the route body\"}");
        assertTrue(created.contains("\"ok\":true"), "the route create lands: " + created);

        // POST /link — the edge
        final String linked = httpPost("/link", "{\"from\":\"route-note\","
                + "\"to\":\"surf-task\",\"to_kind\":\"TASK\",\"kind\":\"IMPLEMENTS\"}");
        assertTrue(linked.contains("\"ok\":true"), "the route edge lands: " + linked);

        // POST /acceptance — the checklist
        final String accepted = httpPost("/acceptance",
                "{\"op\":\"add\",\"slug\":\"surf-task\",\"criteria\":\"the route criterion\"}");
        assertTrue(accepted.contains("the route criterion"), "the checklist echoes: " + accepted);

        // the gated refusal without --write
        final XdSidecar.Serving readOnly = XdSidecar.start(db.toString(), 0, false, "127.0.0.1");
        try {
            final HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:"
                    + readOnly.server.getAddress().getPort() + "/link").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            try (final OutputStream os = c.getOutputStream()) {
                os.write("{\"from\":\"a\",\"to\":\"b\"}".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals(403, c.getResponseCode(), "the read-only seat refuses the write route");
        } finally {
            readOnly.server.stop(0);
            try {
                readOnly.storage.shutdown();
            } catch (final Throwable ignored) {
            }
        }
    }
}
