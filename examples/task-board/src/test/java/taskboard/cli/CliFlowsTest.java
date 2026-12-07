package taskboard.cli;

import org.junit.jupiter.api.Test;
import taskboard.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The flows of a tracker used command by command. Every {@link #run} opens the storage and
 * closes it — what a process per command does — and that is the point: the engine 2.2.0 fails
 * some transactions by the state the previous commands left (docs/tasks/2.3.0/05, the findings),
 * so each flow here goes through the states that failed: a tag that did not exist, a project
 * created after the tasks, a tag attached by an edit.
 */
class CliFlowsTest extends CliTestBase {

    /** {@code title[project:tag,tag]} for every task, by id. */
    private List<String> state() {
        final List<String> lines = new ArrayList<>();
        for (final Map<String, Object> task : json("list", "--sort", "id").list(null)) {
            final Object project = task.get("project");
            lines.add(task.get("title") + "[" + (project == null ? "-" : Json.castMap(project).get("name")) + ":"
                    + String.join(",", names(task)) + "]");
        }
        return lines;
    }

    private static List<String> names(final Map<String, Object> task) {
        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> tag : CliTestBase.objects(task.get("tags"))) {
            names.add((String) tag.get("name"));
        }
        return names;
    }

    private List<String> tagNames() {
        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> tag : json("tag", "list").list(null)) {
            names.add((String) tag.get("name"));
        }
        return names;
    }

    private long idOf(final String title) {
        for (final Map<String, Object> task : json("list").list(null)) {
            if (title.equals(task.get("title"))) {
                return (Long) task.get("id");
            }
        }
        throw new AssertionError("no task '" + title + "'");
    }

    private void input(final String json) {
        stdin = json;
    }

    @Test
    void aTaggedTaskJoinsAProjectAfterAnUntaggedOne() {
        assertEquals(0, run("project", "add", "P"), err());
        assertEquals(0, run("add", "A", "-p", "P"), err());

        assertEquals(0, run("add", "B", "-p", "P", "-t", "x"), err());

        assertEquals(List.of("A[P:]", "B[P:x]"), state());
    }

    @Test
    void aTaskJoinsAProjectCreatedAfterTheTasks() {
        assertEquals(0, run("add", "A", "-t", "x"), err());
        assertEquals(0, run("project", "add", "P"), err());

        assertEquals(0, run("add", "B", "-p", "P", "-t", "y"), err());

        assertEquals(List.of("A[-:x]", "B[P:y]"), state());
    }

    @Test
    void theFirstTaskOfAProjectCarriesNewTags() {
        assertEquals(0, run("project", "add", "P"), err());

        assertEquals(0, run("add", "A", "-p", "P", "-t", "x,y"), err());
        assertEquals(0, run("add", "B", "-p", "P", "-t", "y,z"), err());

        assertEquals(List.of("A[P:x,y]", "B[P:y,z]"), state());
        assertEquals(List.of("x", "y", "z"), tagNames());
    }

    @Test
    void aTagCreatedByItsOwnCommandIsAttachedToNewTasks() {
        assertEquals(0, run("tag", "add", "t"), err());

        assertEquals(0, run("add", "A", "-t", "t"), err());
        assertEquals(0, run("add", "B", "-t", "t,u"), err());
        assertEquals(List.of("A[-:t]", "B[-:t,u]"), state());

        assertEquals(0, run("add", "C"), err());
        assertEquals(0, run("edit", Long.toString(idOf("C")), "--add-tag", "t,v"));
        assertEquals(List.of("A[-:t]", "B[-:t,u]", "C[-:t,v]"), state());
    }

    @Test
    void aTagIsAttachedByAnEditInsideAProject() {
        assertEquals(0, run("project", "add", "P"), err());
        assertEquals(0, run("tag", "add", "t"), err());
        assertEquals(0, run("add", "A", "-p", "P"), err());

        assertEquals(0, run("edit", Long.toString(idOf("A")), "--add-tag", "t,u"));

        assertEquals(List.of("A[P:t,u]"), state());
    }

    @Test
    void aTaskMovesAndGetsANewTagInOneEdit() {
        assertEquals(0, run("add", "A", "-t", "x"), err());
        assertEquals(0, run("project", "add", "P"), err());

        assertEquals(0, run("edit", Long.toString(idOf("A")), "--project", "P", "--add-tag", "new"));

        assertEquals(List.of("A[P:x,new]"), state());
    }

    @Test
    void aRenamedTagStaysOnItsTasks() {
        assertEquals(0, run("add", "A", "-t", "x,y"), err());
        assertEquals(0, run("add", "B", "-t", "x"), err());

        assertEquals(0, run("tag", "rename", "x", "z"), err());
        assertEquals(List.of("A[-:z,y]", "B[-:z]"), state());

        // a name another tag holds is refused, and nothing moves
        assertEquals(3, run("tag", "rename", "y", "z"), err());
        assertEquals(List.of("A[-:z,y]", "B[-:z]"), state());
        assertEquals(List.of("y", "z"), tagNames());
    }

    @Test
    void aDeletedTagLeavesItsTasks() {
        assertEquals(0, run("add", "A", "-t", "x"), err());
        assertEquals(0, run("add", "B", "-t", "x,y"), err());

        final CliTestBase.Answer answer = json("tag", "rm", "x", "--yes");

        assertEquals(0, answer.status());
        assertEquals(2L, answer.data().get("detachedFrom"));
        assertEquals(List.of("A[-:]", "B[-:y]"), state());
        assertEquals(List.of("y"), tagNames());
    }

    @Test
    void aBulkCreateNamesOneRecordPerNewTag() {
        assertEquals(0, run("project", "add", "P"), err());
        input("[{\"title\":\"A\",\"project\":\"P\",\"tags\":[\"x\"]},{\"title\":\"B\",\"tags\":[\"x\",\"y\"]},"
                + "{\"title\":\"C\",\"project\":\"P\",\"tags\":[\"y\",\"z\",\"x\"]}]");

        final CliTestBase.Answer answer = json("add", "--input", "-");

        assertEquals(0, answer.status());
        assertEquals(List.of("A[P:x]", "B[-:x,y]", "C[P:y,z,x]"), state());
        assertEquals(List.of("x", "y", "z"), tagNames());
        final CliTestBase.Answer tags = json("tag", "list");
        assertEquals(List.of(3L, 2L, 1L), tasksPerTag(tags));
    }

    private static List<Long> tasksPerTag(final CliTestBase.Answer tagList) {
        final List<Long> counts = new ArrayList<>();
        for (final Map<String, Object> tag : tagList.list(null)) {
            counts.add((Long) tag.get("tasks"));
        }
        return counts;
    }

    @Test
    void theTasksAreFoundByTagAndTheTagCarriesItsIdAndColor() {
        assertEquals(0, run("tag", "add", "t", "--color", "#112233"), err());
        assertEquals(0, run("add", "A", "-t", "t"), err());
        assertEquals(0, run("add", "B"), err());

        final CliTestBase.Answer byTag = json("list", "--tag", "t");

        assertEquals(CliTestBase.titles(byTag), List.of("A"));
        final Map<String, Object> tag = Json.castMap(CliTestBase.objects(byTag.list(null).get(0).get("tags")).get(0));
        assertEquals("t", tag.get("name"));
        assertEquals("#112233", tag.get("color"));
        assertTrue(tag.get("id") instanceof Long, String.valueOf(tag));
    }

    @Test
    void whatTheStorageKeepsIsTheName() throws IOException {
        assertEquals(0, run("add", "A", "-t", "x"), err());

        final Path file;
        try (var files = Files.list(data().resolve("data").resolve("Task"))) {
            file = files.filter(name -> name.toString().endsWith(".yaml")).findFirst().orElseThrow();
        }
        final String stored = Files.readString(file, StandardCharsets.UTF_8);

        // one field of strings — no reference to a tag object, no resolved view
        final String flat = stored.replaceAll("\\s+", " ");
        assertTrue(flat.contains("name: 'tagNames' type: 'java.util.List' value: collection:"
                + " class: 'java.util.ArrayList' items: - item: type: 'java.lang.String' value: 'x'"), stored);
        assertFalse(flat.contains("name: 'tags'"), stored);
        assertFalse(flat.contains("name: 'resolvedTags'"), stored);
        assertFalse(stored.contains("taskboard.model.Tag"), "a reference to a tag object: " + stored);
        try (var tags = Files.list(data().resolve("data").resolve("Tag"))) {
            final Path record = tags.filter(name -> name.toString().endsWith(".yaml")).findFirst().orElseThrow();
            final String tag = Files.readString(record, StandardCharsets.UTF_8).replaceAll("\\s+", " ");
            assertTrue(tag.contains("name: 'name' type: 'java.lang.String' value: 'x'"), tag);
        }
    }

    @Test
    void aProjectWithTaggedTasksGoesWithThem() {
        assertEquals(0, run("project", "add", "P"), err());
        assertEquals(0, run("add", "A", "-p", "P", "-t", "x"), err());
        assertEquals(0, run("add", "B", "-p", "P", "-t", "y"), err());
        assertEquals(0, run("add", "C", "-t", "y"), err());

        assertEquals(0, run("project", "rm", "P", "--delete-tasks", "--yes"), err());

        assertEquals(List.of("C[-:y]"), state());
        assertEquals(List.of("x", "y"), tagNames(), "the tags stay; the tasks are gone");
    }

    @Test
    void aTaggedTaskThatMovedIsDeleted() {
        assertEquals(0, run("project", "add", "P"), err());
        assertEquals(0, run("project", "add", "Q"), err());
        assertEquals(0, run("add", "A", "-p", "P", "-t", "x"), err());
        assertEquals(0, run("edit", Long.toString(idOf("A")), "--project", "Q"));

        assertEquals(0, run("rm", Long.toString(idOf("A")), "--yes"));

        assertEquals(List.of(), state());
        assertEquals(List.of("x"), tagNames());
    }
}
