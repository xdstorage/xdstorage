package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskStatus;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE REST CONTRACT (the coverage audit 2026-12-28: eleven of the twenty sidecar
 * routes had no HTTP-level pin — the whole task family, the FTS family, the
 * read family and /vector answered untested): every route pinned over the real
 * HTTP in-JVM, the honest-error family (the 400s name the guidance), and the
 * CAS-guard write flow (the e9b04e4c live proof) as a permanent HTTP pin.
 *
 * The covered-elsewhere routes (not re-pinned here): /health /model /inspect
 * /export /read /search /write basics (XdSidecarTest), /document /link
 * /acceptance (XdKbSurfacesFullTest), /write idempotency + the batch (the
 * sideload pins), /write guard units (XdAgentAccessCasGuardPinTest).
 */
@DisplayName("REST contract: the eleven unpinned routes + the honest errors + the HTTP guard")
public class XdSidecarRestContractTest {

    @TempDir
    Path folder;

    private Path db;
    private XdSidecar.Serving serving;
    private int port;
    private long taskId;

    @BeforeEach
    public void start() throws Exception {
        db = folder.resolve("db");
        // THE SEED RITUAL (the CAS-guard pin lesson): the referenced rows FIRST
        // (the project before the referencing records), the seeder = a SEPARATE
        // instance shut down before the sidecar opens its own storage
        final IXdFileStorage seeder = XdStorageProvider.newOrGetFileStorage(
                "rest-contract-seed-" + UUID.randomUUID(), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = seeder.beginTransaction(60_000L);
            seeder.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("rest-guide");
            doc.setType(DocumentType.GUIDE);
            doc.setTitle("rest-guide");
            doc.setDescription("the REST contract probe guide mentioning PROBEWORD");
            doc.setLabels(new ArrayList<>(Arrays.asList("rest", "guide")));
            doc.setCreated(java.time.LocalDateTime.now());
            doc.setUpdated(doc.getCreated());
            final DocumentParagraphEntry p = new DocumentParagraphEntry();
            p.setTitle("body");
            p.setBody("the body carrying BODY-TOKEN");
            doc.setParagraphs(new ArrayList<>(Arrays.asList(p)));
            // THE FTS MIRROR: the searchable text lives in searchText (the engine
            // indexes the @XdStorageFullTextSearchField field only)
            doc.setSearchText("the REST contract probe guide mentioning PROBEWORD"
                    + " the body carrying BODY-TOKEN");
            seeder.save(doc, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("rest-task");
            task.setTrain("2.4.0");
            task.setTitle("The REST contract task");
            task.setStatus(TaskStatus.OPEN);
            task.setLabels(new ArrayList<>(Arrays.asList("unclaimed")));
            seeder.save(task, tx);
            seeder.commitTransaction(tx);
            taskId = task.getId();
        } finally {
            seeder.shutdown();
        }
        serving = XdSidecar.start(db.toString(), 0, true, "127.0.0.1");
        port = serving.server.getAddress().getPort();
        assertTrue(port > 0, "the ephemeral port bound");
        assertTrue(taskId > 0L, "the seed id present");
    }

    @AfterEach
    public void stop() {
        if (serving != null) {
            serving.server.stop(0);
            serving.storage.shutdown();
        }
    }

    @Test
    @DisplayName("/metrics: the counters move, the write latency accounted, the journals listed (task 17 B1)")
    public void metricsExposeCountersAndJournals() throws Exception {
        // warm the counters with the reads, then read the metrics twice around
        // one more hit — the total must move up; the journal sizes = present
        // (the fold-lag proxy: the growing journal = the writes awaiting the fold)
        get("/health");
        get("/fts-status?class=DocumentEntry");
        final String before = get("/metrics");
        get("/health");
        final String after = get("/metrics");
        final long totalBefore = Long.parseLong(before.substring(before.indexOf("\"total\":") + 8,
                before.indexOf(',', before.indexOf("\"total\":"))).trim());
        final long totalAfter = Long.parseLong(after.substring(after.indexOf("\"total\":") + 8,
                after.indexOf(',', after.indexOf("\"total\":"))).trim());
        assertTrue(totalAfter > totalBefore,
                "the request counter moves: " + totalBefore + " → " + totalAfter);
        assertTrue(after.contains("\"journalBytes\""), "the journal sizes present");
        assertTrue(after.contains("\"write\":{\"count\""), "the write latency block present");
        assertTrue(after.contains("\"avgMs\""), "the write avg ms present");
        assertTrue(after.contains("\"uptimeMs\""), "the uptime present");
        // the errors counter exists (0 or more — the honest zero)
        assertTrue(after.contains("\"errors\":"), "the errors counter present");
    }

    private String get(final String pathAndQuery) throws Exception {
        final HttpURLConnection conn = (HttpURLConnection)
                new URL("http://127.0.0.1:" + port + pathAndQuery).openConnection();
        conn.setRequestMethod("GET");
        final int status = conn.getResponseCode();
        final StringBuilder answer = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                status < 400 ? conn.getInputStream() : conn.getErrorStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                answer.append(line);
            }
        }
        return status + "|" + answer;
    }

    private String post(final String path, final String body) throws Exception {
        final HttpURLConnection conn = (HttpURLConnection)
                new URL("http://127.0.0.1:" + port + path).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        final int status = conn.getResponseCode();
        final StringBuilder answer = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                status < 400 ? conn.getInputStream() : conn.getErrorStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                answer.append(line);
            }
        }
        return status + "|" + answer;
    }

    @Test
    @DisplayName("the read family: /fts-status /fts /query /range /recent /labels /list answer the agent shapes")
    public void readFamilyAnswers() throws Exception {
        // /fts-status: the FTS state probe (check before the search)
        final String ftsStatus = get("/fts-status?class=DocumentEntry");
        assertTrue(ftsStatus.startsWith("200|"), "/fts-status answers 200: " + ftsStatus);
        assertTrue(ftsStatus.contains("\"state\":\"BUILT\""),
                "the seeded searchText = the BUILT FTS: " + ftsStatus);

        // /fts: the ranked full-text (the wave's surface — the hit = the knowledge card)
        final String fts = get("/fts?q=probeword");
        assertTrue(fts.startsWith("200|"), "/fts answers 200: " + fts);
        assertTrue(fts.contains("rest-guide"), "the seeded document hits: " + fts);

        // /query: the indexed EQUALS
        final String query = get("/query?class=TaskEntry&index=by_slug&op=EQUALS&value=rest-task");
        assertTrue(query.startsWith("200|"), "/query answers 200: " + query);
        assertTrue(query.contains("rest-task") && query.contains("\"count\":1"),
                "the EQUALS finds the seeded task: " + query);

        // /range: the id window read
        final String range = get("/range?class=DocumentEntry&from_id=1&to_id=100");
        assertTrue(range.startsWith("200|"), "/range answers 200: " + range);
        assertTrue(range.contains("rest-guide"), "the window carries the seeded doc: " + range);

        // /recent: the README-demo shape (count)
        final String recent = get("/recent?class=DocumentEntry&n=5");
        assertTrue(recent.startsWith("200|"), "/recent answers 200: " + recent);
        assertTrue(recent.contains("\"count\":"), "/recent carries the count: " + recent);

        // /labels: the orientation map (the labels histogram)
        final String labels = get("/labels?class=DocumentEntry&min_count=1");
        assertTrue(labels.startsWith("200|"), "/labels answers 200: " + labels);
        assertTrue(labels.contains("rest"), "the seeded label present: " + labels);

        // /list: the small-class listing
        final String list = get("/list?class=ProjectEntry");
        assertTrue(list.startsWith("200|"), "/list answers 200: " + list);
        assertTrue(list.contains("common"), "the common project listed: " + list);
    }

    @Test
    @DisplayName("the write family: /doc-update /task-add /task-update land, the deep read carries the append")
    public void writeFamilyLands() throws Exception {
        // /doc-update: the append to the last paragraph (memory_update's seat twin)
        final String docUpdate = post("/doc-update",
                "{\"slug\":\"rest-guide\",\"append_body\":\" APPENDED-REST-TAIL\"}");
        assertTrue(docUpdate.startsWith("200|"), "/doc-update answers 200: " + docUpdate);
        final String deepRead = get("/document?slug=rest-guide");
        assertTrue(deepRead.contains("APPENDED-REST-TAIL"),
                "the append landed in the body: " + deepRead);

        // /task-add: the task create (the own id allocation)
        final String taskAdd = post("/task-add",
                "{\"slug\":\"rest-added-task\",\"title\":\"The REST-added task\","
                        + "\"train\":\"2.4.0\",\"status\":\"OPEN\",\"author\":\"rest-contract\"}");
        assertTrue(taskAdd.startsWith("200|") && taskAdd.contains("\"ok\":true"),
                "/task-add acknowledges: " + taskAdd);

        // /task-update: the status flip by slug
        final String taskUpdate = post("/task-update",
                "{\"slug\":\"rest-task\",\"status\":\"WIP\",\"statusNote\":\"flipped by the REST contract\"}");
        assertTrue(taskUpdate.startsWith("200|") && taskUpdate.contains("\"ok\":true"),
                "/task-update acknowledges: " + taskUpdate);
        final String verify = get("/query?class=TaskEntry&index=by_slug&op=EQUALS&value=rest-task");
        assertTrue(verify.contains("WIP"), "the flip persisted: " + verify);
    }

    @Test
    @DisplayName("THE CAS-GUARD at the HTTP level: A claims ok, B with the same guard = the honest refusal")
    public void guardFlowRefusesSecondClaim() throws Exception {
        // A claims: OPEN -> WIP under the guard {status: OPEN}
        final String a = post("/write",
                "{\"op\":\"update\",\"class\":\"TaskEntry\",\"id\":" + taskId + ","
                        + "\"fields\":{\"status\":\"WIP\"},\"guard\":{\"status\":\"OPEN\"}}");
        assertTrue(a.startsWith("200|") && a.contains("\"ok\":true"),
                "A's claim passes: " + a);
        // B claims with the SAME (now stale) guard: the honest refusal naming the current
        final String b = post("/write",
                "{\"op\":\"update\",\"class\":\"TaskEntry\",\"id\":" + taskId + ","
                        + "\"fields\":{\"status\":\"DONE\"},\"guard\":{\"status\":\"OPEN\"}}");
        assertTrue(b.contains("\"ok\":false") && b.contains("\"guard-mismatch\":\"status\"")
                        && b.contains("\"current\":\"WIP\""),
                "B's stale claim = the honest refusal: " + b);
    }

    @Test
    @DisplayName("the honest errors: the missing-parameter 400s name the guidance, /vector names the missing pieces")
    public void honestErrorsNameGuidance() throws Exception {
        assertTrue(get("/fts").startsWith("400|") && get("/fts").contains("needs q"),
                "/fts without q = the 400 naming the guidance");
        assertTrue(get("/fts-status").startsWith("400|") && get("/fts-status").contains("needs class"),
                "/fts-status without class = the 400 naming the guidance");
        assertTrue(get("/labels").startsWith("400|") && get("/labels").contains("'class' parameter"),
                "/labels without class = the 400 naming the guidance");
        assertTrue(get("/list").startsWith("400|") && get("/list").contains("needs class"),
                "/list without class = the 400 naming the guidance");
        assertTrue(get("/range?class=DocumentEntry").startsWith("400|")
                        && get("/range?class=DocumentEntry").contains("from_id"),
                "/range without the window = the 400 naming the guidance");
        assertTrue(get("/recent").startsWith("400|") && get("/recent").contains("needs class"),
                "/recent without class = the 400 naming the guidance");
        final String vectorMissing = post("/vector", "{\"class\":\"DocumentEntry\"}");
        assertTrue(vectorMissing.startsWith("400|") && vectorMissing.contains("needs class + vector"),
                "/vector without the vector = the 400 naming the guidance: " + vectorMissing);
        // the vector on a class with no vector index = the honest NAMED refusal
        // riding the answer (the engine never computes the embeddings; the app's
        // model owns them) — and NEVER the dead-route tx error the route shipped
        final String vectorNoIndex = post("/vector",
                "{\"class\":\"DocumentEntry\",\"vector\":[0.1,0.2],\"k\":3}");
        assertTrue(vectorNoIndex.startsWith("200|") && vectorNoIndex.contains("\"count\":0")
                        && vectorNoIndex.contains("\"hits\":[]")
                        && !vectorNoIndex.contains("must be executed in transaction"),
                "the non-vector class = the honest zero (never the dead-route tx error): " + vectorNoIndex);
    }
}
