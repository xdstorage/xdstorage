package taskmgr.cli;

import org.junit.jupiter.api.Test;
import taskmgr.core.TaskManager;
import taskmgr.json.Json;
import taskmgr.json.JsonCodec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code inspect} on a real folder: the records against the structures built from them — the
 * status index, the project relation, the tag names. Silent when they agree; a finding, the
 * verdict CORRUPT and a recipe step when they do not. The shapes are made the way damage happens
 * — a record file edited while the storage is closed — never by a command.
 */
class CliInspectParityTest extends CliTestBase {

    private long fix;
    private long closed;
    private long half;

    /** Three tasks in a project and with a tag, so that every structure has something to hold. */
    private void fill() {
        createProject("Engine");
        fix = createTask("Fix", "-p", "Engine", "-t", "bug");
        closed = createTask("Closed", "-s", "done", "-t", "bug,docs");
        half = createTask("Half", "-s", "wip", "-t", "docs");
    }

    private long projectId() {
        return (Long) json("project", "list").list(null).get(0).get("id");
    }

    /** The ids a {@code list} answer holds. */
    private static List<Object> ids(final CliTestBase.Answer answer) {
        final List<Object> ids = new ArrayList<>();
        for (final Map<String, Object> task : answer.list(null)) {
            ids.add(task.get("id"));
        }
        return ids;
    }

    private static Map<String, Object> parity(final CliTestBase.Answer inspection) {
        return Json.castMap(inspection.data().get("parity"));
    }

    /**
     * Rewrites one token of a task's record while nothing has the folder open — what a hand edit
     * leaves behind: the record says one thing, the structures built from it another.
     */
    private void editRecord(final long id, final String field, final String was, final String now)
            throws IOException {
        final Path file;
        try (var files = Files.list(data().resolve("data").resolve("Task"))) {
            file = files.filter(name -> name.toString().endsWith(".yaml")).findFirst().orElseThrow();
        }
        final String stored = Files.readString(file);
        int object = -1;
        for (int at = stored.indexOf("name: 'id'"); at >= 0; at = stored.indexOf("name: 'id'", at + 1)) {
            final int value = stored.indexOf("value: '", at);
            if (stored.substring(value + 8, stored.indexOf('\'', value + 8)).equals(Long.toString(id))) {
                object = at;
                break;
            }
        }
        assertTrue(object >= 0, "no task #" + id + " in the record file");
        // the object's own span: from its marker to the next one's — a field may precede the id
        final int start = Math.max(0, stored.lastIndexOf("- object:", object));
        final int end = stored.indexOf("- object:", object) < 0 ? stored.length() : stored.indexOf("- object:", object);
        final int fieldAt = stored.indexOf("name: '" + field + "'", start);
        assertTrue(fieldAt >= 0 && fieldAt < end, "no field '" + field + "' on task #" + id);
        final int at = stored.indexOf(was, fieldAt);
        assertTrue(at >= 0 && at < end, "'" + was + "' not on task #" + id + " in:\n" + stored);
        Files.writeString(file, stored.substring(0, at) + now + stored.substring(at + was.length()));
    }

    @Test
    void aFolderWhoseStructuresAgreeWithTheRecordsIsSilent() {
        fill();
        createTask("Loose", "-s", "draft");

        assertEquals(0, run("inspect"), err());
        assertTrue(out().contains("Verdict: OK\n"), out());
        assertTrue(out().contains("Parity:  tasks 4 — the status index agrees; projects 1 — the relation agrees;"
                + " tags 2 — every name resolves.\n"), out());
        assertTrue(out().contains("Findings: none\n"), out());
        assertFalse(err().contains("warning"), err());

        final CliTestBase.Answer inspection = json("inspect");
        assertEquals(0, inspection.status());
        assertEquals("OK", inspection.data().get("verdict"));
        assertEquals(List.of(), inspection.data().get("findings"));
        assertEquals(Boolean.TRUE, parity(inspection).get("checked"));
        assertEquals(List.of(), parity(inspection).get("findings"));
        assertEquals(JsonCodec.object("records", 4L, "byStatus", JsonCodec.object(
                "DRAFT", JsonCodec.object("records", 1L, "index", 1L),
                "OPEN", JsonCodec.object("records", 1L, "index", 1L),
                "WIP", JsonCodec.object("records", 1L, "index", 1L),
                "DONE", JsonCodec.object("records", 1L, "index", 1L))), parity(inspection).get("tasks"), out());
        // one task sits in the project: the other two belong to none
        assertEquals(JsonCodec.object("records", 1L, "inCollections", 1L, "pointing", 1L),
                parity(inspection).get("projects"), out());
        assertEquals(JsonCodec.object("records", 2L, "attachments", 4L), parity(inspection).get("tags"), out());

        assertEquals(0, run("recipe"));
        assertEquals("The folder needs no recovery.\n", out());

        // and no answer through the index carries a warning
        assertFalse(json("list", "--status", "done").document().containsKey("warning"), out());
        assertFalse(json("dashboard").document().containsKey("warning"), out());
    }

    @Test
    void aRecordTheStatusIndexDoesNotAnswerIsAFinding() throws IOException {
        fill();

        // the record says DONE, the index still holds the task under WIP
        editRecord(half, "status", "value: 'WIP'", "value: 'DONE'");

        assertEquals(0, run("inspect"), err() + out());
        assertTrue(out().contains("Verdict: CORRUPT\n"), out());
        assertTrue(out().contains("Parity:  the structures built from the records do not agree with them"
                + " — 2 findings below\n"), out());
        assertTrue(out().contains("Findings (2):\n"), out());
        assertTrue(out().contains("  - Task.by_status [WIP]: the index answers 1 of 0 records; answers " + half
                + ", which are not WIP records\n"), out());
        assertTrue(out().contains("  - Task.by_status [DONE]: the index answers 1 of 2 records — not returned"
                + " by the search: " + half + "\n"), out());

        final CliTestBase.Answer inspection = json("inspect");
        assertEquals("CORRUPT", inspection.data().get("verdict"));
        final List<?> findings = (List<?>) inspection.data().get("findings");
        assertEquals(2, findings.size(), out());
        final List<Map<String, Object>> details = CliTestBase.objects(parity(inspection).get("findings"));
        assertEquals("Task.by_status [WIP]: the index answers 1 of 0 records; answers " + half
                + ", which are not WIP records", findings.get(0));
        assertEquals(JsonCodec.object("check", "Task.by_status", "status", "DONE", "records", 2L, "index", 1L,
                "counted", 1L, "notReturned", List.of(half), "notRecordsOfStatus", List.of(), "loadNoRecord", 0L,
                "message", "Task.by_status [DONE]: the index answers 1 of 2 records — not returned by the"
                + " search: " + half),
                details.get(1), out());

        assertEquals(0, run("recipe"));
        assertTrue(out().contains("Index rebuild — the search index Task.by_status does not answer every record"),
                out());
        assertTrue(out().contains("`add --input`"), out());
        assertEquals(1, out().lines().count(), out());
    }

    @Test
    void anAnswerThroughADisagreeingIndexComesFromTheRecordsAndSaysSo() throws IOException {
        fill();
        editRecord(half, "status", "value: 'WIP'", "value: 'DONE'");

        final CliTestBase.Answer done = json("list", "--status", "done");
        assertEquals(0, done.status(), out());
        assertEquals(List.of(closed, half), ids(done), "the records answer, not the index");
        assertEquals("the status index by_status and the records disagree on DONE: the index answers 1 where"
                + " the records hold 2 — this answer comes from the records. `inspect` names the gap, `recipe`"
                + " lists the remedy.", done.document().get("warning"), out());
        assertEquals(List.of("ok", "command", "data", "page", "warning"), new ArrayList<>(done.document().keySet()),
                out());

        final CliTestBase.Answer none = json("list", "--status", "wip");
        assertEquals(List.of(), ids(none));
        assertTrue(none.document().containsKey("warning"), out());

        final CliTestBase.Answer dashboard = json("dashboard");
        assertEquals(JsonCodec.object("DRAFT", 0L, "OPEN", 1L, "WIP", 0L, "DONE", 2L, "ACTIVE", 1L, "TOTAL", 3L),
                Json.castMap(dashboard.data().get("counts")), out());
        assertEquals("the status index by_status and the records disagree on the counts: WIP 1 of 0, DONE 1 of 2"
                + " — this answer comes from the records. `inspect` names the gap, `recipe` lists the remedy.",
                dashboard.document().get("warning"), out());

        assertEquals(0, run("list", "--status", "done"));
        assertTrue(out().contains("Tasks: 2\n"), out());
        assertFalse(out().contains("warning"), out());
        assertEquals("task-manager: warning: the status index by_status and the records disagree on DONE: the index"
                + " answers 1 where the records hold 2 — this answer comes from the records. `inspect` names"
                + " the gap, `recipe` lists the remedy.\n", err());

        // a filter that does not go through the index is the same list, without a word
        final CliTestBase.Answer byHand = json("list", "-P", "3");
        assertEquals(List.of(fix, closed, half), ids(byHand));
        assertNull(byHand.document().get("warning"), out());
    }

    @Test
    void aNameNoTagHasIsAFinding() throws IOException {
        fix = createTask("Fix", "-t", "bug");
        editRecord(fix, "tagNames", "value: 'bug'", "value: 'bgg'");

        assertEquals(0, run("inspect"), err());
        assertTrue(out().contains("Verdict: CORRUPT\n"), out());
        assertTrue(out().contains("  - Task.tagNames: the name 'bgg' is on 1 task but no tag has it: " + fix + "\n"),
                out());

        assertEquals(0, run("recipe"));
        assertTrue(out().contains("`tag add NAME` creates the tag"), out());
    }

    @Test
    void aTaskPointingAtAProjectThatIsNotThereIsAFinding() throws IOException {
        createProject("Engine");
        final long project = projectId();
        fix = createTask("Fix", "-p", "Engine");
        editRecord(fix, "parent", "objectId: '" + project + "'", "objectId: '99'");

        assertEquals(0, run("inspect"), err() + out());
        assertTrue(out().contains("Verdict: CORRUPT\n"), out());
        assertTrue(out().contains("  - Project.tasks [Engine (#" + project + ")]: the collection and the tasks'"
                + " parent disagree — in the collection only: " + fix + "\n"), out());
        assertTrue(out().contains("  - 1 task points at a project that does not exist: " + fix + "\n"), out());

        final CliTestBase.Answer inspection = json("inspect");
        assertTrue(inspection.document().containsKey("data"), err() + out());
        assertEquals(0, inspection.status(), err() + out());
        assertEquals(2, ((List<?>) inspection.data().get("findings")).size(), out());
    }

    @Test
    void aFolderHeldElsewhereIsInspectedAndTheParityIsSaidToBeSkipped() {
        fix = createTask("Fix");
        final String reason = "the folder is open elsewhere — another process, or this one; close it and run"
                + " inspect again. The file-level report stands";
        try (TaskManager held = TaskManager.open(data())) {
            assertEquals(0, run("inspect"), err());
            assertTrue(out().contains("Parity:  not checked — " + reason + "\n"), out());
            assertFalse(out().contains("the status index agrees"), out());

            final CliTestBase.Answer inspection = json("inspect");
            assertEquals(0, inspection.status());
            assertEquals(JsonCodec.object("checked", Boolean.FALSE, "reason", reason, "findings", List.of()),
                    parity(inspection), out());
            // the recipe still answers, from the engine's own findings
            assertEquals(0, run("recipe"));
        }
        // released: the same folder is compared, and is whole
        assertEquals(0, run("inspect"), err());
        assertTrue(out().contains("Parity:  tasks 1 — the status index agrees; projects 0 — the relation agrees;"
                + " tags 0 — every name resolves.\n"), out());
    }

    @Test
    void aFolderTheEngineReportsDamagedIsNotOpenedForTheParity() throws IOException {
        fix = createTask("Fix");
        // a stray file is a warning to the engine, not damage: the records are still compared
        Files.writeString(data().resolve("stray.txt"), "not engine content");
        assertEquals(0, run("inspect"), err());
        assertTrue(out().contains("Verdict: WARNINGS\n"), out());
        assertEquals(Boolean.TRUE, parity(json("inspect")).get("checked"));

        // a record file without its end marker is damage
        final Path file = taskFile();
        Files.writeString(file, Files.readString(file).replaceAll("(?s)# xdstorage-eof\\s*$", ""));
        assertEquals(0, run("inspect"), err());
        assertTrue(out().contains("Verdict: CORRUPT\n"), out());
        assertTrue(out().contains("Parity:  not checked — the engine reports the folder damaged — see the findings;"
                + " nothing is opened over a damaged folder\n"), out());
        assertEquals(JsonCodec.object("checked", Boolean.FALSE, "reason", "the engine reports the folder damaged"
                + " — see the findings; nothing is opened over a damaged folder", "findings", List.of()),
                parity(json("inspect")), out());
    }

    @Test
    void aClassWhoseRecordsAreGoneIsAFinding() throws IOException {
        fix = createTask("Fix");
        // the files of the class disappear; the id index still lists the task, and the engine's
        // file-level report calls the folder OK
        deleteTree(data().resolve("data").resolve("Task"));

        assertEquals(0, run("inspect"), err() + out());
        // TME10-12 E12 (docs/tasks/2.3.0/08): the ENGINE's inspection finding rides first —
        // the counters' parity (records 0 < indexEntries 1) is a finding of the inspection
        // itself now, before the application's own parity rows
        assertTrue(out().contains("  - RECORDS GONE: data/Task holds 0 record(s) while the indexes hold 1"
                + " entries"), out());
        assertTrue(out().contains("  - Task: the files hold no record while the id index holds 1 entry — the"
                + " records of the class are gone; restore the folder from a copy\n"), out());
        // the status index still answers the entry — and it loads no record
        assertTrue(out().contains("  - Task.by_status [OPEN]: the index answers 1 of 0 records — 1 of them loads"
                + " no record\n"), out());
        // the loud-fail wiring (E12-b): the every-status parity read REFUSES loudly instead
        // of the silent null-skips — the application reports it as an unreadable index
        assertTrue(out().contains("the index could not be read"), out());
        assertTrue(out().contains("points at a record that does not exist"), out());
        assertTrue(out().contains("Verdict: CORRUPT\n"), out());

        final CliTestBase.Answer inspection = json("inspect");
        final List<Map<String, Object>> details = CliTestBase.objects(parity(inspection).get("findings"));
        assertEquals(3, details.size(), out());
        assertEquals("records", details.get(0).get("check"));
        assertEquals("Task", details.get(0).get("class"));
        assertEquals("Task.by_status", details.get(1).get("check"));
        assertEquals("OPEN", details.get(1).get("status"));
        assertEquals(1L, details.get(1).get("loadNoRecord"), out());
        assertEquals("Task.by_status", details.get(2).get("check"));
        assertEquals("every status together", details.get(2).get("status"),
                "the every-status read refuses loudly (E12-b wiring) — the parity reports the error");
        assertEquals(List.of(), ids(json("list")), "the storage answers with what is left: nothing");

        assertEquals(0, run("recipe"));
        assertTrue(out().contains("Restore the folder from a copy"), out());
    }

    private static void deleteTree(final Path root) throws IOException {
        try (var walk = Files.walk(root)) {
            for (final Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private Path taskFile() throws IOException {
        try (var files = Files.list(data().resolve("data").resolve("Task"))) {
            return files.filter(name -> name.toString().endsWith(".yaml")).findFirst().orElseThrow();
        }
    }

    @Test
    void aMissingFolderIsInspectedNotCreatedNotOpened() {
        final Path nowhere = temp.resolve("nowhere");

        final CliTestBase.Answer inspection = jsonWith(nowhere, "inspect");

        assertEquals(0, inspection.status());
        assertEquals("CORRUPT", inspection.data().get("verdict"));
        assertEquals(Boolean.FALSE, parity(inspection).get("checked"));
        assertTrue(Files.notExists(nowhere));
    }

    @Test
    void theHelpAndTheSchemaSayWhatInspectDoes() {
        assertEquals(0, run("help", "inspect"));
        assertTrue(out().contains("parity"), out());
        assertEquals(0, run("help", "recipe"));
        assertTrue(out().contains("parity"), out());

        assertEquals(0, run("schema"));
        final Map<String, Object> contract = Json.castMap(Json.parse(out()));
        for (final Map<String, Object> command : CliTestBase.objects(contract.get("commands"))) {
            if ("inspect".equals(command.get("name")) || "recipe".equals(command.get("name"))) {
                assertEquals(Boolean.TRUE, command.get("holdsDataFolder"), String.valueOf(command));
            }
        }
        assertTrue(contract.get("inspection").toString().contains("parity"), out());
        assertTrue(contract.get("envelope").toString().contains("warning"), out());
    }
}
