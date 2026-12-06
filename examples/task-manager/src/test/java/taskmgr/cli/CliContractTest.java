package taskmgr.cli;

import org.junit.jupiter.api.Test;
import taskmgr.json.Json;
import taskmgr.model.TaskStatus;

import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a program can rely on: the help, the schema, the envelope of an error, the exit status. */
class CliContractTest extends CliTestBase {

    private static String taskManager(final String... arguments) {
        return "task-manager " + String.join(" ", arguments);
    }

    private static List<String> field(final List<Map<String, Object>> rows, final String name) {
        final List<String> values = new ArrayList<>();
        for (final Map<String, Object> row : rows) {
            values.add(String.valueOf(row.get(name)));
        }
        return values;
    }

    @Test
    void theOverviewListsEveryCommandAndTheGlobalOptions() {
        assertEquals(0, run("--help"));
        assertTrue(out().startsWith("task-manager " + Version.current() + " — a task tracker on XdStorage\n"), out());
        for (final Command command : Command.all()) {
            assertTrue(out().contains("  " + command.usage() + " "), command.usage() + " is missing from the overview");
        }
        for (final Option option : Globals.OPTIONS) {
            assertTrue(out().contains(option.spelling()), option.longName());
        }
        assertTrue(out().contains("Exit status:"), out());
        assertTrue(out().contains("3  refused: a name is in use, a project still holds tasks, the data folder is open"
                + " elsewhere"), out());
        assertTrue(Files.notExists(data()));
        assertEquals(out(), Help.about(null));
    }

    @Test
    void everyCommandExplainsItselfWithoutOpeningTheFolder() {
        for (final Command command : Command.all()) {
            assertEquals(0, run("help", command.word()), command.word());
            final String expected = "Usage:\n  " + taskManager(command.usage())
                    + (command.options().length > 0 ? " [options]" : "") + "\n";
            assertTrue(out().startsWith(expected), command.word() + ":\n" + out());
            for (final Option option : command.options()) {
                final String line = option.spelling() + (option.takesValue() ? " " + option.argument() : "");
                assertTrue(out().contains("  " + line), line);
            }
            assertTrue(out().contains("JSON data: " + command.data()), out());
            for (final String example : command.examples()) {
                assertTrue(out().contains("  " + taskManager(example)), example);
            }
        }
        assertTrue(Files.notExists(data()));
    }

    @Test
    void theHelpFindsAGroupAnAliasAndRefusesAnUnknownName() {
        assertEquals(0, run("help", "project"));
        for (final Command command : Command.group("project")) {
            assertTrue(out().contains("  " + taskManager(command.usage())), command.word());
        }
        assertEquals(0, run("help", "tag"));
        assertTrue(out().contains("  " + taskManager("tag rm NAME")), out());

        assertEquals(0, run("help", "project", "add"));
        assertTrue(out().startsWith("Usage:\n  " + taskManager("project add NAME") + " [options]\n"), out());
        assertEquals(0, run("help", "projects"));
        assertTrue(out().contains("Usage:\n  " + taskManager("project list") + "\n"), out());
        assertEquals(0, run("help", "ls"));
        assertTrue(out().contains("Usage:\n  " + taskManager("list") + " [options]\n"), out());
        assertEquals(0, run("project", "-h"));
        assertTrue(out().contains("  " + taskManager("project add NAME")), out());

        assertEquals(1, run("help", "nope"));
        assertTrue(err().contains("no command 'nope' — `help` lists them"), err());

        final CliTestBase.Answer help = json("help");
        assertEquals(0, help.status());
        assertEquals("help", help.document().get("command"));
        assertNull(help.data().get("topic"));
        assertTrue(((String) help.data().get("text")).contains("Commands:"), out());
    }

    @Test
    void theVersionIsTheApplicationThenTheEngine() {
        assertEquals(0, run("version"));
        assertEquals("task-manager " + Version.current(), out().lines().findFirst().orElseThrow(), out());
        assertEquals(0, run("-V"));
        assertEquals("task-manager " + Version.current(), out().lines().findFirst().orElseThrow(), out());

        final CliTestBase.Answer answer = json("version");
        assertEquals("task-manager", answer.data().get("name"));
        assertEquals(Version.current(), answer.data().get("version"));
        assertTrue((Long) answer.data().get("java") >= 17L, String.valueOf(answer.data()));
        assertEquals(List.of("name", "version", "java", "engine"), new ArrayList<>(answer.data().keySet()), out());
    }

    @Test
    void theSchemaNamesEveryCommandWithItsOptionsAndTheCodes() {
        assertEquals(0, run("schema"));
        final Map<String, Object> contract = Json.castMap(Json.parse(out()));

        assertEquals(Version.current(), contract.get("version"));
        final List<Map<String, Object>> commands = objects(contract.get("commands"));
        assertEquals(Command.all().stream().map(Command::word).toList(), field(commands, "name"));
        final List<Map<String, Object>> globalOptions = objects(contract.get("globalOptions"));
        assertEquals(List.of("--data", "--json", "--pretty", "--help", "--version"), field(globalOptions, "name"));
        assertEquals(List.of("USAGE", "VALIDATION", "NOT_FOUND", "CONFLICT", "IN_USE", "STORAGE", "INDEX_GAP"),
                field(objects(contract.get("errorCodes")), "code"));
        assertEquals(List.of("1", "1", "2", "3", "3", "4", "4"),
                field(objects(contract.get("errorCodes")), "exitStatus"));
        assertEquals(List.of("0", "1", "2", "3", "4"), new ArrayList<>(Json.castMap(contract.get("exitStatuses")).keySet()));
        assertEquals(List.of("DRAFT", "OPEN", "WIP", "DONE"), contract.get("statuses"));
        assertEquals("OPEN", Json.castMap(contract.get("statusAliases")).get("todo"));
        assertEquals(List.of("due", "priority", "status", "title", "id", "updated"), contract.get("sorts"));
        assertEquals("TASK_MANAGER_HOME", Json.castMap(contract.get("home")).get("environment"));
        assertEquals("TASK_MANAGER_DATA", Json.castMap(contract.get("dataFolder")).get("environment"));
        assertEquals(List.of("where", "total", "shown", "limit"),
                new ArrayList<>(Json.castMap(contract.get("page")).keySet()));
        assertEquals("for `list` only — see page; no other key stands here",
                Json.castMap(Json.castMap(contract.get("envelope")).get("success")).get("page"));
        assertEquals("-n VALUE, -nVALUE, or -n=VALUE", Json.castMap(contract.get("optionSyntax")).get("short"));
        assertEquals(List.of("where", "words", "scope", "answer"),
                new ArrayList<>(Json.castMap(contract.get("query")).keySet()));
        assertTrue(Files.notExists(data()));

        for (final Map<String, Object> command : commands) {
            final Command spec = Command.byName((String) command.get("name"));
            final List<String> expected = new ArrayList<>();
            for (final Option option : spec.options()) {
                expected.add("--" + option.longName());
            }
            assertEquals(expected, field(objects(command.get("options")), "name"), spec.word());
            assertEquals(spec.opensStorage(), command.get("holdsDataFolder"));
            assertEquals(spec.destructive(), command.get("needsYes"));
            assertEquals(taskManager(spec.usage()), command.get("usage"));
        }
        assertEquals(List.of("rm", "project rm", "tag rm"),
                commands.stream().filter(command -> Boolean.TRUE.equals(command.get("needsYes")))
                        .map(command -> command.get("name")).toList());
        assertEquals(List.of("help", "schema", "shell", "version"),
                commands.stream().filter(command -> Boolean.FALSE.equals(command.get("holdsDataFolder")))
                        .map(command -> command.get("name")).sorted().toList());

        final CliTestBase.Answer envelope = json("schema");
        assertEquals("schema", envelope.document().get("command"));
        assertEquals(contract, envelope.data());
    }

    @Test
    void inspectAndRecipeLookWithoutOpening() {
        createTask("Fix");

        assertEquals(0, run("inspect"));
        assertTrue(out().contains("Folder:  " + data() + "\n"), out());
        assertTrue(out().contains("Verdict: "), out());
        assertTrue(out().contains("Findings: "), out());

        final CliTestBase.Answer inspection = json("inspect");
        assertEquals("inspect", inspection.document().get("command"));
        assertEquals(data().toString(), inspection.data().get("folder"));
        assertTrue(inspection.data().get("verdict") instanceof String, String.valueOf(inspection.data()));
        final List<Map<String, Object>> classes = objects(inspection.data().get("classes"));
        assertTrue(field(classes, "class").stream().anyMatch(name -> name.endsWith("Task")), String.valueOf(classes));
        assertTrue(inspection.data().containsKey("findings"), String.valueOf(inspection.data()));

        final CliTestBase.Answer recipe = json("recipe");
        assertTrue(recipe.document().get("data") instanceof List, String.valueOf(recipe.document()));
    }

    @Test
    void aMissingFolderIsInspectedNotCreated() {
        final Path nowhere = temp.resolve("nowhere");

        final CliTestBase.Answer inspection = jsonWith(nowhere, "inspect");

        assertEquals(0, inspection.status());
        assertEquals("CORRUPT", inspection.data().get("verdict"));
        assertTrue(Files.notExists(nowhere));
        assertEquals(0, runWith(nowhere, "recipe"));
        assertTrue(Files.notExists(nowhere));
    }

    @Test
    void anErrorIsOneEnvelopeOnStdoutAndOneLineOnStderr() {
        final CliTestBase.Answer unknown = json("frobnicate");

        assertEquals(1, unknown.status());
        assertEquals(Boolean.FALSE, unknown.document().get("ok"));
        assertNull(unknown.document().get("command"));
        assertEquals("USAGE", unknown.error().get("code"));
        assertEquals("unknown command 'frobnicate' — `help` lists the commands", unknown.error().get("message"));
        assertEquals(1, out().lines().count(), out());
        assertEquals("task-manager: unknown command 'frobnicate' — `help` lists the commands", err().strip());
        assertEquals("{\"ok\":false,\"command\":null,\"error\":{\"code\":\"USAGE\",\"message\":\"unknown command"
                + " 'frobnicate' — `help` lists the commands\"}}", out().strip());
    }

    @Test
    void theAliasesDoWhatTheirCommandsDo() {
        final long task = createTask("x");
        assertEquals("y", json("update", Long.toString(task), "--title", "y").data().get("title"));
        assertEquals(0, run("projects"));
        assertTrue(out().contains("No projects."), out());
        assertEquals(0, run("tags"));
        assertTrue(out().contains("No tags."), out());
        assertEquals(0, run("project", "ls"));
        assertEquals(0, run("tag", "ls"));
        assertEquals(0, run("project", "create", "Engine"));
        assertEquals(0, run("tag", "create", "bug"));
        assertEquals(List.of(task), json("delete", Long.toString(task), "-y").data().get("deleted"));
    }

    @Test
    void theWindowNeedsAScreen() {
        assertTrue(GraphicsEnvironment.isHeadless(), "the tests run headless (surefire's argLine)");

        assertEquals(1, run("gui"));
        assertTrue(err().contains("no display — `gui` needs a screen; every other command works without one"), err());
        assertEquals("USAGE", json("gui").error().get("code"));
        assertTrue(Files.notExists(data()));
    }

    @Test
    void theStatusAliasesWorkOnTheCommandLine() {
        for (final Map.Entry<String, TaskStatus> alias : TaskStatus.aliases().entrySet()) {
            final long task = createTask("t");
            final CliTestBase.Answer answer = json("edit", Long.toString(task), "-s", alias.getKey());
            assertEquals(alias.getValue().name(), answer.data().get("status"), alias.getKey());
        }
        assertEquals("WIP", json("add", "u", "-s", "wip").list("created").get(0).get("status"));
    }
}
