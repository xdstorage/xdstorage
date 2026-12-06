package taskmgr.cli;

import org.junit.jupiter.api.Test;
import taskmgr.json.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code edit} as a bulk command: several ids take the same fields, or an array names a change
 * per task — one transaction either way, so a refused item leaves every task as it was.
 */
class CliBulkEditTest extends CliTestBase {

    private long first;
    private long second;
    private long third;

    private void fill() {
        first = createTask("a");
        second = createTask("b", "-t", "keep");
        third = createTask("c");
    }

    /** {@code id:title|status|priority|tags} for every task, by id. */
    private List<String> state() {
        final List<String> lines = new ArrayList<>();
        for (final Map<String, Object> task : json("list", "--sort", "id").list(null)) {
            final List<String> tags = new ArrayList<>();
            for (final Map<String, Object> tag : CliTestBase.objects(task.get("tags"))) {
                tags.add((String) tag.get("name"));
            }
            lines.add(task.get("id") + ":" + task.get("title") + "|" + task.get("status") + "|"
                    + task.get("priority") + "|" + String.join(",", tags));
        }
        return lines;
    }

    private Path file(final String json) throws IOException {
        final Path file = temp.resolve("batch.json");
        Files.writeString(file, json);
        return file;
    }

    private static List<Object> ids(final CliTestBase.Answer answer) {
        final List<Object> ids = new ArrayList<>();
        for (final Map<String, Object> task : answer.list("updated")) {
            ids.add(task.get("id"));
        }
        return ids;
    }

    @Test
    void severalIdsTakeTheSameFieldsInOneCommand() {
        fill();

        assertEquals(0, run("edit", Long.toString(first), Long.toString(second), "-P", "2", "--add-tag", "bulk"), err());
        assertEquals("Updated task #" + first + " \"a\"\nUpdated task #" + second + " \"b\"\n", out());
        assertEquals(List.of(first + ":a|OPEN|2|bulk", second + ":b|OPEN|2|keep,bulk", third + ":c|OPEN|3|"),
                state());

        final CliTestBase.Answer answer = json("edit", Long.toString(first), Long.toString(second),
                Long.toString(third), "-s", "done");
        assertEquals(0, answer.status(), out());
        assertEquals(List.of(first, second, third), ids(answer));
        assertEquals(List.of(first + ":a|DONE|2|bulk", second + ":b|DONE|2|keep,bulk", third + ":c|DONE|3|"),
                state());
    }

    @Test
    void oneIdStillAnswersTheTaskItself() {
        first = createTask("a");

        final CliTestBase.Answer answer = json("edit", Long.toString(first), "--title", "A");

        assertEquals(0, answer.status(), out());
        assertEquals("A", answer.data().get("title"));
        assertEquals(List.of("ok", "command", "data"), new ArrayList<>(answer.document().keySet()), out());
    }

    @Test
    void aJsonObjectGoesToEveryIdOnTheCommandLine() {
        fill();
        stdin = "{\"title\":\"T\",\"description\":\"from json\"}";

        final CliTestBase.Answer answer = json("edit", Long.toString(first), Long.toString(second), "--input", "-",
                "-P", "5");

        assertEquals(0, answer.status(), out());
        assertEquals(List.of(first, second), ids(answer));
        assertEquals(List.of(first + ":T|OPEN|5|", second + ":T|OPEN|5|keep", third + ":c|OPEN|3|"), state());
        assertEquals("from json", answer.list("updated").get(1).get("description"));
    }

    @Test
    void anIdGivenTwiceIsChangedOnce() {
        first = createTask("a");

        final CliTestBase.Answer answer = json("edit", Long.toString(first), Long.toString(first), "-P", "1");

        assertEquals(0, answer.status(), out());
        assertEquals(List.of(first), ids(answer));
        assertEquals(List.of(first + ":a|OPEN|1|"), state());
    }

    @Test
    void aRefusedIdLeavesTheOthersAsTheyWere() {
        fill();

        final CliTestBase.Answer missing = json("edit", Long.toString(first), "9999", Long.toString(third), "-P", "1");

        assertEquals(2, missing.status());
        assertEquals("NOT_FOUND", missing.error().get("code"));
        assertEquals("no task #9999", missing.error().get("message"));
        assertEquals(List.of(first + ":a|OPEN|3|", second + ":b|OPEN|3|keep", third + ":c|OPEN|3|"), state());

        assertEquals(1, run("edit", Long.toString(first), "x", "-P", "1"));
        assertEquals(1, run("edit", Long.toString(first), Long.toString(second), "-P", "9"));
        assertEquals(List.of(first + ":a|OPEN|3|", second + ":b|OPEN|3|keep", third + ":c|OPEN|3|"), state());
    }

    @Test
    void anEditThatChangesNothingIsAUsageError() {
        fill();

        assertEquals(1, run("edit"));
        assertTrue(err().contains("`edit` takes ID… — got 0"), err());

        final CliTestBase.Answer noField = json("edit", Long.toString(first), Long.toString(second));
        assertEquals(1, noField.status());
        assertEquals("USAGE", noField.error().get("code"));
        assertEquals("nothing to change — give at least one field", noField.error().get("message"));
    }

    @Test
    void anArrayChangesEachTaskItsOwnWay() throws IOException {
        fill();

        final Path batch = file("[{\"id\":" + first + ",\"title\":\"A!\",\"priority\":1},"
                + "{\"id\":\"" + second + "\",\"status\":\"done\",\"addTags\":[\"x\"]}]");
        final CliTestBase.Answer answer = json("edit", "--input", batch.toString());

        assertEquals(0, answer.status(), out());
        assertEquals(List.of(first, second), ids(answer));
        assertEquals(List.of(first + ":A!|OPEN|1|", second + ":b|DONE|3|keep,x", third + ":c|OPEN|3|"), state());
    }

    @Test
    void theOptionsCompleteEveryItemOfAnArray() {
        fill();
        stdin = "[{\"id\":" + first + ",\"priority\":1},{\"id\":" + second + "}]";

        final CliTestBase.Answer answer = json("edit", "--input", "-", "-P", "4", "-s", "wip", "--remove-tag", "keep");

        assertEquals(0, answer.status(), out());
        // what the command line says wins over the JSON
        assertEquals(List.of(first + ":a|WIP|4|", second + ":b|WIP|4|", third + ":c|OPEN|3|"), state());
    }

    @Test
    void aRefusedItemLeavesTheEarlierOnesAsTheyWere() throws IOException {
        fill();

        final Path batch = file("[{\"id\":" + first + ",\"title\":\"A!\",\"priority\":1},"
                + "{\"id\":" + second + ",\"project\":\"Nope\"}]");
        final CliTestBase.Answer answer = json("edit", "--input", batch.toString());

        assertEquals(2, answer.status());
        assertEquals("NOT_FOUND", answer.error().get("code"));
        assertEquals("no project 'Nope' — `project list` shows them, `project add <name>` creates one",
                answer.error().get("message"));
        assertEquals(List.of(first + ":a|OPEN|3|", second + ":b|OPEN|3|keep", third + ":c|OPEN|3|"), state());
    }

    @Test
    void anArrayThatIsNotRightChangesNothing() throws IOException {
        fill();

        final CliTestBase.Answer noId = json("edit", "--input", file("[{\"id\":" + first + ",\"title\":\"A!\"},"
                + "{\"title\":\"B!\"}]").toString());
        assertEquals(1, noId.status());
        assertEquals("USAGE", noId.error().get("code"));
        assertEquals("item 1 of the edit array has no id", noId.error().get("message"));

        final CliTestBase.Answer badId = json("edit", "--input", file("[{\"id\":\"later\",\"title\":\"A!\"}]")
                .toString());
        assertEquals(1, badId.status());
        assertEquals("item 0 of the edit array: id 'later' — expected a whole number as `list` prints it",
                badId.error().get("message"));

        final CliTestBase.Answer notAnObject = json("edit", "--input", file("[7]").toString());
        assertEquals("item 0 of the input array is a number, not an object", notAnObject.error().get("message"));

        final CliTestBase.Answer empty = json("edit", "--input", file("[]").toString());
        assertEquals(1, empty.status());
        assertEquals("the input array is empty", empty.error().get("message"));

        final CliTestBase.Answer blank = json("edit", "--input", file("[{\"id\":" + first + "}]").toString());
        assertEquals(1, blank.status());
        assertEquals("nothing to change — give at least one field", blank.error().get("message"));

        // an array of different changes hears which task has nothing to change
        final CliTestBase.Answer oneBlank = json("edit", "--input",
                file("[{\"id\":" + first + ",\"title\":\"A!\"},{\"id\":" + second + "}]").toString());
        assertEquals("nothing to change for task #" + second + " — give at least one field",
                oneBlank.error().get("message"));

        final CliTestBase.Answer both = json("edit", Long.toString(first), "--input",
                file("[{\"id\":" + first + ",\"title\":\"A!\"}]").toString());
        assertEquals(1, both.status());
        assertEquals("an edit array names its tasks by `id` in every item — no id on the command line",
                both.error().get("message"));

        assertEquals(List.of(first + ":a|OPEN|3|", second + ":b|OPEN|3|keep", third + ":c|OPEN|3|"), state());
    }

    @Test
    void theHelpAndTheSchemaSayIt() {
        assertEquals(0, run("help", "edit"));
        assertTrue(out().startsWith("Usage:\n  task-manager edit ID… [options]\n"), out());
        assertTrue(out().contains("--input FILE|-"), out());
        assertTrue(out().contains("an array"), out());
        assertTrue(out().contains("one transaction"), out());

        assertEquals(0, run("schema"));
        final Map<String, Object> contract = Json.castMap(Json.parse(out()));
        for (final Map<String, Object> command : CliTestBase.objects(contract.get("commands"))) {
            if ("edit".equals(command.get("name"))) {
                assertEquals("task-manager edit ID…", command.get("usage"));
                assertTrue(command.get("json").toString().contains("{\"updated\": [task, …]}"), out());
            }
        }
        assertTrue(contract.containsKey("editItem"), out());
    }
}
