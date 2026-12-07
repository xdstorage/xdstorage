package taskboard.cli;

import org.junit.jupiter.api.Test;
import taskboard.core.TaskManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A task from creation to deletion — in text, in JSON, and the rules behind the exit status. */
class CliWorkflowTest extends CliTestBase {

    @Test
    void aTaskFromCreationToDeletionInText() {
        assertEquals(0, run("project", "add", "Engine", "-D", "The storage engine"));
        assertTrue(out().startsWith("Created project #"), out());
        assertTrue(out().endsWith("\"Engine\"\n"), out());
        final long project = projectNamed("Engine");

        assertEquals(0, run("add", "Fix the build", "-p", "Engine", "-P", "1", "-d", "2030-01-15",
                "-t", "bug,urgent", "-D", "Fails since the RC"));
        assertTrue(out().startsWith("Created task #"), out());
        assertTrue(out().endsWith("\"Fix the build\"\n"), out());
        final long task = taskNamed("Fix the build");

        assertEquals(0, run("list"));
        assertTrue(out().contains("Tasks: 1\n"), out());
        assertTrue(out().contains(" Engine "), out());
        assertTrue(out().contains(" bug, urgent "), out());
        assertTrue(out().contains(" Fix the build"), out());

        assertEquals(0, run("show", Long.toString(task)));
        assertTrue(out().contains("#" + task + "  Fix the build\n"), out());
        assertTrue(out().contains("  Status:      OPEN\n"), out());
        assertTrue(out().contains("  Priority:    1 (1 is the highest)\n"), out());
        assertTrue(out().contains("  Due:         2030-01-15 (in "), out());
        assertTrue(out().contains("  Project:     Engine (#" + project + ")\n"), out());
        assertTrue(out().contains("  Tags:        bug, urgent\n"), out());
        assertTrue(out().contains("  Description:\n    Fails since the RC\n"), out());

        assertEquals(0, run("done", Long.toString(task)));
        assertEquals("Done #" + task + " \"Fix the build\"\n", out());

        assertEquals(0, run("edit", Long.toString(task), "--title", "Fix the build now", "--status", "wip",
                "--priority", "2", "--no-due", "--remove-tag", "urgent"));
        assertEquals("Updated task #" + task + " \"Fix the build now\"\n", out());
        assertEquals(0, run("show", Long.toString(task)));
        assertTrue(out().contains("  Status:      WIP\n"), out());
        assertTrue(out().contains("  Priority:    2 (1 is the highest)\n"), out());
        assertTrue(out().contains("  Due:         —\n"), out());
        assertTrue(out().contains("  Tags:        bug\n"), out());

        assertEquals(0, run("edit", Long.toString(task), "--no-project", "-D", ""));
        assertEquals(0, run("show", Long.toString(task)));
        assertTrue(out().contains("  Project:     —\n"), out());
        assertTrue(out().contains("  Description:\n    —\n"), out());

        assertEquals(0, run("rm", Long.toString(task), "--yes"));
        assertEquals("Deleted task #" + task + "\n", out());
        assertEquals(2, run("show", Long.toString(task)));
        assertEquals("task-board: no task #" + task + "\n", err());

        assertEquals(0, run("project", "rename", "Engine", "XdStorage engine"));
        assertEquals("Renamed project to #" + project + " \"XdStorage engine\"\n", out());
        assertEquals(0, run("project", "rm", "XdStorage engine", "--yes"));
        assertEquals("Deleted project #" + project + " \"XdStorage engine\"\n", out());
        assertEquals(0, run("project", "list"));
        assertEquals("No projects.\n", out());
    }

    private long projectNamed(final String name) {
        for (final Map<String, Object> project : json("project", "list").list(null)) {
            if (name.equals(project.get("name"))) {
                return (Long) project.get("id");
            }
        }
        throw new AssertionError("no project " + name);
    }

    private long taskNamed(final String title) {
        for (final Map<String, Object> task : json("list").list(null)) {
            if (title.equals(task.get("title"))) {
                return (Long) task.get("id");
            }
        }
        throw new AssertionError("no task " + title);
    }

    private long tagNamed(final String name) {
        for (final Map<String, Object> tag : json("tag", "list").list(null)) {
            if (name.equals(tag.get("name"))) {
                return (Long) tag.get("id");
            }
        }
        throw new AssertionError("no tag " + name);
    }

    private static List<String> tagNames(final Map<String, Object> task) {
        final List<String> names = new ArrayList<>();
        for (final Map<String, Object> tag : objects(task.get("tags"))) {
            names.add((String) tag.get("name"));
        }
        return names;
    }

    @Test
    void tagsInText() {
        final long task = createTask("Fix", "-t", "bug");
        final long bug = tagNamed("bug");

        assertEquals(0, run("tag", "add", "docs", "--color", "#112233"));
        assertTrue(out().startsWith("Created tag #"), out());
        assertTrue(out().endsWith("\"docs\"\n"), out());
        final long docs = tagNamed("docs");

        assertEquals(0, run("tag", "list"));
        assertTrue(out().contains("TASKS  NAME  COLOR\n"), out());
        assertTrue(out().contains("  bug   —\n"), out());
        assertTrue(out().contains("  docs  #112233\n"), out());
        assertTrue(out().contains("1  bug   —\n"), out());
        assertTrue(out().contains("0  docs  #112233\n"), out());

        assertEquals(0, run("tag", "rename", "docs", "documentation"));
        assertEquals("Renamed tag to #" + docs + " \"documentation\"\n", out());
        assertEquals(0, run("tag", "rm", "bug", "--yes"));
        assertEquals("Deleted tag #" + bug + " \"bug\" — detached from 1 task(s)\n", out());
        assertEquals(List.of(), json("show", Long.toString(task)).list(null).get(0).get("tags"));
    }

    @Test
    void theWorkflowInJson() {
        final CliTestBase.Answer project = json("project", "add", "Engine", "-D", "The engine");
        assertEquals(0, project.status());
        assertEquals(Boolean.TRUE, project.document().get("ok"));
        assertEquals("project add", project.document().get("command"));
        assertEquals("Engine", project.data().get("name"));
        assertEquals("The engine", project.data().get("description"));
        assertEquals(List.of(), project.data().get("tasks"));
        assertEquals(1, out().lines().count(), out());
        final long projectId = (Long) project.data().get("id");

        final CliTestBase.Answer add = json("add", "Fix the build", "-p", Long.toString(projectId), "-P", "1");
        assertEquals("add", add.document().get("command"));
        final Map<String, Object> task = add.list("created").get(0);
        assertEquals("Fix the build", task.get("title"));
        assertEquals("OPEN", task.get("status"));
        assertEquals(1L, task.get("priority"));
        assertEquals(Map.of("id", projectId, "name", "Engine"), task.get("project"));
        assertEquals(List.of(), task.get("tags"));
        final long taskId = (Long) task.get("id");

        assertEquals(List.of("Fix the build"), titles(json("list")));
        assertEquals(List.of("Fix the build"), titles(json("ls", "--project", "Engine")));
        assertEquals(List.of(), titles(json("list", "--no-project")));
        assertEquals(List.of(task), json("show", Long.toString(taskId)).list(null));

        final LocalDate before = LocalDate.now();
        final CliTestBase.Answer edit = json("edit", Long.toString(taskId), "--status", "doing", "--add-tag", "bug",
                "-d", "+2d", "--description", "d");
        final LocalDate after = LocalDate.now();
        assertEquals("edit", edit.document().get("command"));
        assertEquals("WIP", edit.data().get("status"));
        assertEquals("d", edit.data().get("description"));
        final String due = (String) edit.data().get("dueDate");
        assertTrue(due.equals(before.plusDays(2).toString()) || due.equals(after.plusDays(2).toString()), due);
        assertEquals(List.of("bug"), tagNames(edit.data()));

        final CliTestBase.Answer done = json("done", Long.toString(taskId));
        assertEquals("done", done.document().get("command"));
        assertEquals("DONE", done.list("updated").get(0).get("status"));

        assertEquals(0, run("list", "--json", "--pretty"));
        assertTrue(out().contains("\n  \"ok\": true,\n  \"command\": \"list\",\n  \"data\": [\n    {\n"), out());

        final CliTestBase.Answer removed = json("rm", Long.toString(taskId), "--yes");
        assertEquals("rm", removed.document().get("command"));
        assertEquals(List.of(taskId), removed.data().get("deleted"));
        assertEquals(2, json("show", Long.toString(taskId)).status());
    }

    @Test
    void aBulkCommandChangesEverythingOrNothing() {
        final long first = createTask("a");
        final long second = createTask("b");

        final CliTestBase.Answer done = json("done", Long.toString(first), "9999");
        assertEquals(2, done.status());
        assertEquals("NOT_FOUND", done.error().get("code"));
        assertEquals("no task #9999", done.error().get("message"));
        assertEquals("OPEN", json("show", Long.toString(first)).list(null).get(0).get("status"));

        assertEquals(2, run("rm", Long.toString(first), "9999", "--yes"));
        assertEquals(List.of("a", "b"), titles(json("list")));

        final CliTestBase.Answer both = json("done", Long.toString(first), Long.toString(second),
                Long.toString(first));
        assertEquals(2, both.list("updated").size());
        assertEquals(List.of("a", "b"), titles(json("list", "--status", "done")));
    }

    @Test
    void aProjectThatHoldsTasksIsRefusedUnlessToldOtherwise() {
        final long project = createProject("Engine");
        final long task = createTask("Fix", "-p", "Engine");

        final CliTestBase.Answer refused = json("project", "rm", "Engine", "--yes");
        assertEquals(3, refused.status());
        assertEquals("CONFLICT", refused.error().get("code"));
        assertTrue(((String) refused.error().get("message")).contains("still holds 1 task(s)"),
                String.valueOf(refused.error().get("message")));
        assertEquals(List.of("Fix"), titles(json("list")));

        final CliTestBase.Answer deleted = json("project", "rm", "Engine", "--yes", "--delete-tasks");
        assertEquals(0, deleted.status());
        assertEquals("project rm", deleted.document().get("command"));
        assertEquals(project, deleted.data().get("deleted"));
        assertEquals(List.of(task), deleted.data().get("deletedTasks"));
        assertEquals(List.of(), titles(json("list")));
        assertEquals(2, run("show", Long.toString(task)));
    }

    @Test
    void namesAreUniqueComparedExactly() {
        createProject("Engine");
        final CliTestBase.Answer twice = json("project", "add", "Engine");
        assertEquals(3, twice.status());
        assertEquals("CONFLICT", twice.error().get("code"));
        assertEquals("a project named 'Engine' exists already (#" + projectNamed("Engine") + ")",
                twice.error().get("message"));
        assertEquals(0, run("project", "add", "engine"));
        assertEquals(2, json("project", "list").list(null).size());

        createTask("Fix", "-t", "bug");
        assertEquals(3, json("tag", "add", "bug").status());
        assertEquals(0, json("tag", "add", "Bug").status());
        assertEquals(2, json("tag", "list").list(null).size());
    }

    @Test
    void aProjectIsNamedByIdOrByName() {
        final long project = createProject("Engine");
        createTask("Fix", "-p", "Engine");
        createTask("Fix by id", "-p", Long.toString(project));
        createTask("Loose");

        assertEquals(List.of("Fix", "Fix by id"), titles(json("list", "--project", "Engine")));
        assertEquals(List.of("Fix", "Fix by id"), titles(json("list", "-p", Long.toString(project))));
        assertEquals(List.of("Loose"), titles(json("list", "--no-project")));

        final CliTestBase.Answer byName = json("list", "--project", "Nope");
        assertEquals(2, byName.status());
        assertEquals("NOT_FOUND", byName.error().get("code"));
        assertEquals("no project 'Nope' — `project list` shows them", byName.error().get("message"));
        assertEquals(2, json("list", "-p", "9999").status());

        assertEquals(0, run("project", "rename", Long.toString(project), "Engine 2"));
        assertEquals(0, run("project", "rename", "Engine 2", "Engine 3", "-D", "d"));
        final Map<String, Object> renamed = json("project", "list").list(null).get(0);
        assertEquals("Engine 3", renamed.get("name"));
        assertEquals("d", renamed.get("description"));
        assertEquals(2, json("list", "-p", "Engine 2").status());
    }

    @Test
    void aRelativeDueDateCountsFromToday() {
        final LocalDate before = LocalDate.now();
        final CliTestBase.Answer answer = json("add", "x", "-d", "+5d");
        final LocalDate after = LocalDate.now();

        final String due = (String) answer.list("created").get(0).get("dueDate");
        assertTrue(due.equals(before.plusDays(5).toString()) || due.equals(after.plusDays(5).toString()), due);

        final long task = created(answer);
        final CliTestBase.Answer refused = json("edit", Long.toString(task), "-d", "soon");
        assertEquals(1, refused.status());
        assertEquals("VALIDATION", refused.error().get("code"));
        assertEquals("due date 'soon' — expected YYYY-MM-DD, today, tomorrow, +N[d|w|m] or none",
                refused.error().get("message"));
        final CliTestBase.Answer cleared = json("edit", Long.toString(task), "-d", "none");
        assertEquals(0, cleared.status());
        assertNull(cleared.data().get("dueDate"));
    }

    @Test
    void aFolderThatCannotBeOpenedIsAStorageFailure() throws IOException {
        final Path file = temp.resolve("not-a-folder");
        Files.writeString(file, "x");

        final CliTestBase.Answer answer = jsonWith(file, "list");

        assertEquals(4, answer.status());
        assertEquals("list", answer.document().get("command"));
        assertEquals("STORAGE", answer.error().get("code"));
        assertEquals("cannot open the data folder " + file + ": it is not a folder",
                answer.error().get("message"));
    }

    @Test
    void aFolderHeldElsewhereIsInUse() {
        createTask("Fix");
        try (TaskManager held = TaskManager.open(data())) {
            final CliTestBase.Answer write = json("add", "Another");
            assertEquals(3, write.status());
            assertEquals("IN_USE", write.error().get("code"));
            assertEquals("the data folder " + data() + " is already open in this process",
                    write.error().get("message"));

            final CliTestBase.Answer read = json("list");
            assertEquals(3, read.status());
            assertEquals("IN_USE", read.error().get("code"));

            assertEquals(Boolean.TRUE, json("inspect").document().get("ok"));
            assertEquals(Boolean.TRUE, json("recipe").document().get("ok"));
        }
        assertEquals(List.of("Fix"), titles(json("list")));
    }
}
