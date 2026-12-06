package taskmgr.cli;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code --input}: JSON instead of options — from a file, from the standard input, one or many. */
class CliJsonInputTest extends CliTestBase {

    private Path file(final String name, final String json) throws IOException {
        final Path file = temp.resolve(name);
        Files.writeString(file, json);
        return file;
    }

    @Test
    void anArrayCreatesManyTasksAndTheCommandLineWinsOverIt() throws IOException {
        final Path tasks = file("tasks.json",
                "[{\"title\":\"a\",\"priority\":3},{\"title\":\"b\",\"description\":\"from json\"}]");

        final CliTestBase.Answer answer = json("add", "--input", tasks.toString(), "-P", "2", "-s", "draft");

        assertEquals(0, answer.status());
        final List<Map<String, Object>> created = answer.list("created");
        assertEquals(List.of("a", "b"), created.stream().map(task -> task.get("title")).toList());
        assertEquals(List.of(2L, 2L), created.stream().map(task -> task.get("priority")).toList());
        assertEquals(List.of("DRAFT", "DRAFT"), created.stream().map(task -> task.get("status")).toList());
        assertNull(created.get(0).get("description"));
        assertEquals("from json", created.get(1).get("description"));
    }

    @Test
    void theTitleComesFromTheCommandLineOrTheJson() throws IOException {
        final Path untitled = file("untitled.json", "{\"description\":\"d\"}");

        final CliTestBase.Answer neither = json("add", "--input", untitled.toString());
        assertEquals(1, neither.status());
        assertEquals("VALIDATION", neither.error().get("code"));
        assertEquals("a task needs a title", neither.error().get("message"));

        final CliTestBase.Answer fromLine = json("add", "From the command line", "--input", untitled.toString());
        assertEquals("From the command line", fromLine.list("created").get(0).get("title"));
        assertEquals("d", fromLine.list("created").get(0).get("description"));

        final Path titled = file("titled.json", "{\"title\":\"From json\"}");
        assertEquals("From json", json("add", "--input", titled.toString()).list("created").get(0).get("title"));
        assertEquals("Overridden", json("add", "Overridden", "--input", titled.toString())
                .list("created").get(0).get("title"));
    }

    @Test
    void aDashReadsTheStandardInput() {
        stdin = "{\"title\":\"From stdin\",\"dueDate\":\"+1d\",\"addTags\":[\"bug\"]}";

        final CliTestBase.Answer answer = json("add", "--input", "-");

        assertEquals(0, answer.status());
        final Map<String, Object> task = answer.list("created").get(0);
        assertEquals("From stdin", task.get("title"));
        assertEquals(LocalDate.now().plusDays(1).toString(), task.get("dueDate"));
        assertEquals("bug", objects(task.get("tags")).get(0).get("name"));
    }

    @Test
    void editTakesOneObjectCompletedByTheOptions() throws IOException {
        final long task = createTask("x");
        final Path change = file("change.json",
                "{\"status\":\"done\",\"addTags\":[\"bug\"],\"project\":null,\"description\":null}");

        final CliTestBase.Answer answer = json("edit", Long.toString(task), "--input", change.toString());

        assertEquals(0, answer.status());
        assertEquals("DONE", answer.data().get("status"));
        assertNull(answer.data().get("description"));
        assertEquals("bug", objects(answer.data().get("tags")).get(0).get("name"));

        final Path title = file("title.json", "{\"title\":\"From json\"}");
        final CliTestBase.Answer both = json("edit", Long.toString(task), "--input", title.toString(),
                "--title", "From options");
        assertEquals("From options", both.data().get("title"));
    }

    @Test
    void anArrayTakesNoIdOnTheCommandLine() throws IOException {
        final long task = createTask("x");
        final Path many = file("many.json", "[{\"title\":\"a\"},{\"title\":\"b\"}]");

        final CliTestBase.Answer answer = json("edit", Long.toString(task), "--input", many.toString());

        assertEquals(1, answer.status());
        assertEquals("USAGE", answer.error().get("code"));
        assertEquals("an edit array names its tasks by `id` in every item — no id on the command line",
                answer.error().get("message"));
        assertEquals(List.of("x"), titles(json("list")));
    }

    @Test
    void anInputThatIsNotRightChangesNothing() throws IOException {
        createTask("stays");

        final Path unterminated = file("unterminated.json", "{\"title\": \"x");
        final CliTestBase.Answer broken = json("add", "--input", unterminated.toString());
        assertEquals(1, broken.status());
        assertEquals("USAGE", broken.error().get("code"));
        assertEquals("the input '" + unterminated + "' is not JSON: the string is not closed at position 12"
                + " in \"{\\\"title\\\": \\\"x\"", broken.error().get("message"));

        final Path unknown = file("unknown.json", "{\"titel\":\"x\"}");
        assertEquals("unknown field 'titel' in the task input — the fields are: title, description, status, priority,"
                + " dueDate, project, tags, addTags, removeTags",
                json("add", "--input", unknown.toString()).error().get("message"));

        assertEquals("cannot read the input '/no/such/file.json': no such file",
                json("add", "--input", "/no/such/file.json").error().get("message"));
        assertEquals("item 1 of the input array is a number, not an object",
                json("add", "--input", file("mixed.json", "[{\"title\":\"a\"},5]").toString()).error().get("message"));

        assertEquals(List.of("stays"), titles(json("list")));
    }

    @Test
    void oneBadObjectRefusesTheWholeArray() throws IOException {
        createTask("stays");

        final Path badPriority = file("priority.json", "[{\"title\":\"fine\"},{\"title\":\"bad\",\"priority\":9}]");
        final CliTestBase.Answer refused = json("add", "--input", badPriority.toString());
        assertEquals(1, refused.status());
        assertEquals("VALIDATION", refused.error().get("code"));
        assertEquals("priority 9 is out of range 1..5 (1 is the highest)", refused.error().get("message"));
        assertEquals(List.of("stays"), titles(json("list")));

        final Path badProject = file("project.json", "[{\"title\":\"a\"},{\"title\":\"b\",\"project\":\"Nope\"}]");
        final CliTestBase.Answer missing = json("add", "--input", badProject.toString());
        assertEquals(2, missing.status());
        assertEquals("NOT_FOUND", missing.error().get("code"));
        assertTrue(((String) missing.error().get("message")).startsWith("no project 'Nope'"));
        assertEquals(List.of("stays"), titles(json("list")));
    }
}
