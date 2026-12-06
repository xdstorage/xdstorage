package taskmgr.cli;

import org.junit.jupiter.api.Test;
import taskmgr.json.Json;
import taskmgr.json.JsonCodec;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code reopen} — the way back from {@code done}; and a tag rename onto a name that exists: the hint, and {@code --merge}. */
class CliReopenMergeTest extends CliTestBase {

    private long tagNamed(final String name) {
        for (final Map<String, Object> tag : json("tag", "list").list(null)) {
            if (name.equals(tag.get("name"))) {
                return (Long) tag.get("id");
            }
        }
        throw new AssertionError("no tag " + name);
    }

    private List<String> tagNames() {
        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> tag : json("tag", "list").list(null)) {
            names.add((String) tag.get("name"));
        }
        return names;
    }

    private static List<String> tagsOf(final Map<String, Object> task) {
        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> tag : CliTestBase.objects(task.get("tags"))) {
            names.add((String) tag.get("name"));
        }
        return names;
    }

    @Test
    void reopenIsTheWayBackFromDone() {
        final long a = createTask("a");
        final long b = createTask("b", "-s", "wip");
        assertEquals(0, run("done", Long.toString(a), Long.toString(b)), err());

        assertEquals(0, run("reopen", Long.toString(a), Long.toString(b)), err());
        assertEquals("Reopened task #" + a + " \"a\"\nReopened task #" + b + " \"b\"\n", out());
        assertEquals("OPEN", json("show", Long.toString(a)).list(null).get(0).get("status"));
        assertEquals("OPEN", json("show", Long.toString(b)).list(null).get(0).get("status"));

        final CliTestBase.Answer answer = json("reopen", Long.toString(a));
        assertEquals("reopen", answer.document().get("command"));
        assertEquals(List.of(a), CliTestBase.objects(answer.data().get("updated")).stream().map(task -> task.get("id")).toList());

        // one transaction: a missing id changes nothing
        assertEquals(0, run("done", Long.toString(b)), err());
        assertEquals(2, run("reopen", Long.toString(b), "9999"));
        assertEquals("DONE", json("show", Long.toString(b)).list(null).get(0).get("status"));

        assertEquals(1, run("reopen"));
        assertEquals(1, run("reopen", "x"));
        assertEquals(0, run("help", "reopen"));
        assertTrue(out().startsWith("Usage:\n  task-manager reopen ID…\n"), out());
    }

    @Test
    void aRenameOntoAnExistingNameSaysHowToMerge() {
        createTask("A", "-t", "engin");
        createTask("B", "-t", "engine,engin");
        final long typo = tagNamed("engin");
        final long proper = tagNamed("engine");

        final CliTestBase.Answer refused = json("tag", "rename", "engin", "engine");

        assertEquals(3, refused.status());
        assertEquals("CONFLICT", refused.error().get("code"));
        assertEquals("a tag named 'engine' exists already (#" + proper + ") — to move the tasks onto it:"
                + " `tag rename engin engine --merge`", refused.error().get("message"));
        assertEquals(List.of("engin", "engine"), tagNames(), "nothing moved");
    }

    @Test
    void aMergeMovesEveryTaskOntoTheOtherTagOnce() {
        createTask("A", "-t", "engin");
        createTask("B", "-t", "engine,engin");
        createTask("C", "-t", "engin,x,engine");
        createTask("D");
        final long typo = tagNamed("engin");
        final long proper = tagNamed("engine");

        assertEquals(0, run("tag", "rename", "engin", "engine", "--merge"), err());
        assertEquals("Merged tag #" + typo + " \"engin\" into #" + proper + " \"engine\" — moved 3 task(s)\n", out());
        assertEquals(List.of("engine", "x"), tagNames(), "the old tag is gone");
        final List<Map<String, Object>> tasks = json("list", "--sort", "id").list(null);
        assertEquals(List.of("engine"), tagsOf(tasks.get(0)));
        assertEquals(List.of("engine"), tagsOf(tasks.get(1)), "a task that carried both carries one");
        assertEquals(List.of("engine", "x"), tagsOf(tasks.get(2)));
        assertEquals(List.of(), tagsOf(tasks.get(3)));
        assertEquals(3L, json("tag", "list").list(null).get(0).get("tasks"));
    }

    @Test
    void aMergeAnswersInJson() {
        createTask("A", "-t", "x");
        createTask("B", "-t", "y,x");
        final long x = tagNamed("x");
        final long y = tagNamed("y");

        final CliTestBase.Answer answer = json("tag", "rename", "x", "y", "--merge");

        assertEquals(0, answer.status(), out());
        assertEquals("tag rename", answer.document().get("command"));
        assertEquals(x, answer.data().get("merged"));
        assertEquals(2L, answer.data().get("moved"));
        assertEquals(JsonCodec.object("id", y, "name", "y", "color", null, "tasks", 2L), answer.data().get("into"), out());
    }

    @Test
    void aMergeNeedsAnotherTagAndNoColor() {
        createTask("A", "-t", "x");

        assertEquals(2, run("tag", "rename", "x", "nope", "--merge"));
        assertEquals("task-manager: no tag named 'nope' to merge into — `tag rename OLD NEW` without --merge renames"
                + "\n", err());
        assertEquals(2, run("tag", "rename", "x", "x", "--merge"));
        assertEquals(1, run("tag", "rename", "x", "y", "--merge", "--color", "#112233"));
        assertTrue(err().contains("give either --color or --merge, not both"), err());

        assertEquals(List.of("x"), tagNames());
        assertEquals(List.of("x"), tagsOf(json("show", Long.toString(firstTask())).list(null).get(0)), "the task kept it");
    }

    private long firstTask() {
        return (Long) json("list", "--sort", "id").list(null).get(0).get("id");
    }
}
