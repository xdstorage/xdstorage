package taskmgr.cli;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import taskmgr.GoldenFolders;
import taskmgr.json.Json;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A record the search index does not reach — a zombie (docs/tasks/2.3.0/07): visible through the
 * id index, refused by every write. The folder is the golden one, an enum index written before
 * the engine's fix (see {@code tme9-golden-README.md}); the engine in use has the fix, and still
 * misreads the old layout — so these refusals are the engine's own words, not an injected shape.
 * <p>
 * The application's answer to one: the refusal is recognized, the write is tried once more on a
 * reopened storage, and what the user gets names the record, the index and the way out — never
 * the engine's bare sentence, never silence.
 */
class CliZombieTest extends CliTestBase {

    private static final long FIRST_DONE = 1L;
    private static final long ZOMBIE = 209L;
    private static final long OTHER_ZOMBIE = 220L;
    private static final long REACHABLE = 302L;

    private Path golden;

    @BeforeEach
    void unpackTheGoldenFolder() throws IOException {
        golden = temp.resolve("golden");
        GoldenFolders.copy("tme9-golden", golden);
    }

    @Test
    void theFolderIsTheFiledShape() {
        final CliTestBase.Answer inspection = jsonWith(golden, "inspect");
        assertEquals("CORRUPT", inspection.data().get("verdict"), out());
        final List<?> findings = (List<?>) inspection.data().get("findings");
        assertEquals("Task.by_status [OPEN]: the index answers 3 of 5 records — unreachable through the index:"
                + " 209, 220", findings.get(0), out());
        assertEquals(147, titles(jsonWith(golden, "list")).size(), "the records are all there");
    }

    @Test
    void aZombieRefusesTheWriteLoudlyWithTheWayOut() {
        assertEquals(4, runWith(golden, "edit", Long.toString(ZOMBIE), "-P", "2"));
        assertEquals("task-manager: task #209 cannot be written: the search index Task-by_status does not reach it"
                + " — the index is incomplete. Nothing was changed; the write was tried once more on a reopened"
                + " storage. Run `task-manager recipe`: it lists the index rebuild. (object of Task-by_status"
                + " with id 209 does not exists)\n", err());
        assertEquals("", out());
    }

    @Test
    void theEnvelopeNamesTheIndexTheRecordsAndTheRetry() {
        final CliTestBase.Answer answer = jsonWith(golden, "edit", Long.toString(ZOMBIE), "-P", "2");

        assertEquals(4, answer.status(), out());
        assertEquals("INDEX_GAP", answer.error().get("code"));
        assertEquals("Task-by_status", answer.error().get("index"));
        assertEquals(List.of(ZOMBIE), answer.error().get("unreachable"));
        assertEquals(Boolean.TRUE, answer.error().get("retried"));
        assertTrue(answer.error().get("message").toString().contains("Run `task-manager recipe`"), out());
        assertEquals(List.of("ok", "command", "error"), new ArrayList<>(answer.document().keySet()), out());
    }

    @Test
    void everyKindOfWriteIsRefusedTheSameWay() {
        for (final String[] command : new String[][] {
                {"done", "209"}, {"rm", "209", "--yes"}, {"done", "1"}, {"rm", "1", "--yes"},
                {"edit", "1", "--title", "x"}, {"edit", "220", "--add-tag", "t"}}) {
            final CliTestBase.Answer answer = jsonWith(golden, command);
            assertEquals(4, answer.status(), String.join(" ", command) + ": " + out());
            assertEquals("INDEX_GAP", answer.error().get("code"), String.join(" ", command) + ": " + out());
            assertEquals(List.of(Long.valueOf(command[1])), answer.error().get("unreachable"),
                    String.join(" ", command));
        }
    }

    @Test
    void aBulkNamesEveryZombieOfItAndChangesTheOthersNothing() {
        // the first id is a record the index reaches: its write of the refused transaction must not stay
        final CliTestBase.Answer both = jsonWith(golden, "edit", Long.toString(REACHABLE), "209", "220", "-P", "1");
        assertEquals(4, both.status(), out());
        assertEquals("INDEX_GAP", both.error().get("code"), out());
        // the engine words this refusal differently (the second record of a transaction): still the family
        assertEquals("Task-by_status", both.error().get("index"), out());
        assertEquals(List.of(ZOMBIE, OTHER_ZOMBIE), both.error().get("unreachable"), out());
        assertTrue(both.error().get("message").toString().contains("2 tasks (209, 220) cannot be written"), out());
        assertTrue(both.error().get("message").toString().contains("search index couldn't be updated"), out());

        assertEquals(3L, jsonWith(golden, "show", Long.toString(REACHABLE)).list(null).get(0).get("priority"));
        assertEquals("OPEN", jsonWith(golden, "show", Long.toString(ZOMBIE)).list(null).get(0).get("status"));

        final CliTestBase.Answer one = jsonWith(golden, "done", Long.toString(REACHABLE),
                Long.toString(OTHER_ZOMBIE));
        assertEquals(List.of(OTHER_ZOMBIE), one.error().get("unreachable"), out());
        assertEquals("OPEN", jsonWith(golden, "show", Long.toString(REACHABLE)).list(null).get(0).get("status"),
                "the reachable task of a refused bulk is untouched too");
    }

    @Test
    void anArrayNamesTheItemTheEngineRefusedAndChangesNothing() {
        stdin = "[{\"id\":209,\"title\":\"x\"},{\"id\":1,\"title\":\"y\"}]";

        final CliTestBase.Answer answer = jsonWith(golden, "edit", "--input", "-");

        assertEquals(4, answer.status(), out());
        assertEquals("INDEX_GAP", answer.error().get("code"), out());
        assertEquals(List.of(ZOMBIE, FIRST_DONE), answer.error().get("unreachable"), out());
        assertEquals("t0", jsonWith(golden, "show", "1").list(null).get(0).get("title"));
    }

    @Test
    void aRecordTheIndexReachesIsWrittenAsUsual() {
        assertEquals(0, runWith(golden, "edit", Long.toString(REACHABLE), "-s", "wip"), err());
        assertEquals("WIP", jsonWith(golden, "show", Long.toString(REACHABLE)).list(null).get(0).get("status"));
        assertEquals(0, runWith(golden, "done", Long.toString(REACHABLE)), err());
    }

    @Test
    void theRecipeListsTheRebuildAndTheSchemaNamesTheCode() {
        assertEquals(0, runWith(golden, "recipe"));
        assertTrue(out().contains("Index rebuild"), out());

        assertEquals(0, run("schema"));
        final Map<String, Object> contract = Json.castMap(Json.parse(out()));
        final List<String> codes = new ArrayList<>();
        for (final Map<String, Object> code : CliTestBase.objects(contract.get("errorCodes"))) {
            codes.add(code.get("code") + "=" + code.get("exitStatus"));
        }
        assertEquals(List.of("USAGE=1", "VALIDATION=1", "NOT_FOUND=2", "CONFLICT=3", "IN_USE=3", "STORAGE=4",
                "INDEX_GAP=4"), codes, out());

        assertEquals(0, run("--help"));
        assertTrue(out().contains("4  the storage failed, or a record is unreachable through its search index"), out());
    }
}
