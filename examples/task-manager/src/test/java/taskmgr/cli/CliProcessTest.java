package taskmgr.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskmgr.GoldenFolders;
import taskmgr.Main;
import taskmgr.core.TaskManager;
import taskmgr.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The application as a process — what no call in this JVM can show: the environment variables,
 * and what survives the end of the process. Each run starts the application the way a script does
 * and reads its standard output from a pipe.
 */
class CliProcessTest {

    @TempDir
    Path temp;

    /** What one run of the application answered. */
    record Run(int status, String out, String err) {
        /** The answer as one text — for a failed assertion to show. */
        String text() {
            return "exit " + status + "; stdout: <" + out + ">; stderr: <" + err + ">";
        }
    }

    @Test
    void theDataFolderIsNamedByTheCommandLineThenAVariableThenTheHome() throws Exception {
        final Path home = temp.resolve("home");
        final Path byVariable = temp.resolve("by-variable");
        final Path byOption = temp.resolve("by-option");

        assertEquals(home.resolve("storage"), inspectedFolder(home, null, null),
                "TASK_MANAGER_HOME moves the data together with the logs");
        assertEquals(byVariable, inspectedFolder(home, byVariable, null));
        assertEquals(byOption, inspectedFolder(home, byVariable, byOption));

        assertTrue(Files.notExists(home), "inspecting a folder creates nothing");
        assertTrue(Files.notExists(byVariable));
        assertTrue(Files.notExists(byOption));
    }

    @Test
    void theHelpReachesThePipeOfAReader() throws Exception {
        final String usage = "Usage:\n  task-manager [global options] COMMAND [options] [operands]";

        for (final List<String> arguments : List.of(List.of("help"), List.of("-h"), List.of("--help"))) {
            final Run run = application(variables -> { }, arguments);
            assertEquals(0, run.status(), run::text);
            assertTrue(run.out().startsWith("task-manager " + Version.current() + " — a task tracker on XdStorage\n"),
                    run::text);
            assertTrue(run.out().contains(usage), run::text);
            assertTrue(run.out().endsWith("  4  the storage failed, or a record is unreachable through its search"
                    + " index (run recipe)\n"), run::text);
        }

        final Run ofACommand = application(variables -> { }, List.of("list", "--help"));
        assertEquals(0, ofACommand.status(), ofACommand::text);
        assertTrue(ofACommand.out().startsWith("Usage:\n  task-manager list [options]\n"), ofACommand::text);

        final Run withoutACommand = application(variables -> { }, List.of());
        assertEquals(1, withoutACommand.status(), "no command and no terminal is no shell");
        assertTrue(withoutACommand.out().contains(usage), withoutACommand::text);
        assertTrue(withoutACommand.err().contains("the shell needs a terminal"), withoutACommand::text);
    }

    @Test
    void theCommandsThatNeverOpenTheStorageLeaveNoHomeBehind() throws Exception {
        final Path home = temp.resolve("home");

        for (final List<String> arguments : List.of(List.of("help"), List.of("version"), List.of("schema", "--json"),
                List.of("help", "add"))) {
            final Run run = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()), arguments,
                    true);
            assertEquals(0, run.status(), run::text);
            assertTrue(Files.notExists(home), arguments + " created the application's home — " + run.text());
        }

        // the same logging, a command that stores: the log is where the application keeps it
        final Run stored = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                List.of("--data", temp.resolve("data").toString(), "add", "A"), true);
        assertEquals(0, stored.status(), stored::text);
        final Path log = home.resolve("logs").resolve("task-manager.log");
        assertTrue(Files.size(log) > 0, "the log of a storing command: " + stored.text());
    }

    /**
     * A warning is the application's to say: once, on the error stream, and once more in the
     * envelope when the answer is JSON. The logger keeps its own copy for the file alone — a
     * message said twice on the error stream reads as two problems.
     */
    @Test
    void theStatusFilterAnswersEveryRecordOnTheHealedOldFolder() throws Exception {
        // TME10-12 (docs/tasks/2.3.0/08, фаза 3): the FIRST status filter runs a search —
        // the engine detects the pre-TME9 misordered layout and rebuilds the index in
        // place — so the parity disagreement the application used to warn about NEVER
        // materializes: the index answers every record the records hold.
        final Path home = temp.resolve("home");
        final Path folder = GoldenFolders.copy("tme9-golden", temp.resolve("golden"));
        final List<String> open = List.of("--data", folder.toString(), "list", "--status", "open");

        final Run text = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                open, true);
        assertEquals(0, text.status(), text::text);
        assertEquals(List.of(), linesMentioning(text, "the records disagree"),
                "no disagreement warning: the engine healed the index before the answer");
        assertEquals(5, text.out().lines().filter(line -> line.trim().matches("[0-9]{3} .*")).count(),
                "all five OPEN records listed (209 and 220 included)");

        final List<String> withJson = new ArrayList<>(open);
        withJson.add("--json");
        final Run json = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                withJson, true);
        assertEquals(0, json.status(), json::text);
        assertEquals(List.of(), linesMentioning(json, "the records disagree"), json::text);
        assertEquals(5, ((List<?>) Json.castMap(Json.parse(json.out())).getOrDefault("tasks",
                Json.castMap(Json.parse(json.out())).get("data"))).size(),
                "the json answer holds all five");
    }

    /**
     * A refused write says itself once too: the retry is the application's business, its refusal
     * line already tells of it, and the log keeps the trace.
     */
    @Test
    void aWriteEitherLandsAfterTheHealOrRefusesOneLine_andAfterAStatusSearchItAlwaysLands() throws Exception {
        // TME10-12 (docs/tasks/2.3.0/08, фаза 3): the edit's outcome on the sick folder is
        // timing-dependent (the app's retry-on-reopen races the in-place rebuild the guard's
        // parity probe triggers): EITHER the write lands (0 — the healed index served the
        // retry), OR it refuses with THE ONE-LINE envelope (the app's own line; the
        // engine's rebuild warnings of the first search go to the log stream in the test
        // env). THE INVARIANT: after a deterministic heal (a status search) the write lands.
        final Path home = temp.resolve("home");
        final Path folder = GoldenFolders.copy("tme9-golden", temp.resolve("golden"));
        final List<String> zombie = List.of("--data", folder.toString(), "edit", "209", "-P", "2");

        final Run text = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                zombie, true);
        final List<String> refusalLines = linesMentioning(text, "task-manager: task #209 cannot be written");
        if (text.status() != 0) {
            assertEquals(4, text.status(), text::text);
            assertEquals(1, refusalLines.size(), text::text);
            assertTrue(refusalLines.get(0).startsWith("task-manager: task #209 cannot be written: the search index"
                    + " Task-by_status does not reach it — the index is incomplete. Nothing was changed; the write was"
                    + " tried once more on a reopened storage. Run `task-manager recipe`: it lists the index rebuild."),
                    text::text);
            assertTrue(Files.readString(home.resolve("logs").resolve("task-manager.log"))
                            .contains("trying once more"),
                    "the log keeps the trace of the retry");
        }

        // the deterministic heal + the write lands
        final Run heal = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                List.of("--data", folder.toString(), "list", "--status", "open"), true);
        assertEquals(0, heal.status(), heal::text);
        final Run landed = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                zombie, true);
        assertEquals(0, landed.status(), landed::text);

        final List<String> withJson = new ArrayList<>(zombie);
        withJson.add("--json");
        final Run json = application(variables -> variables.put(TaskManager.HOME_ENV, home.toString()),
                withJson, true);
        assertEquals(0, json.status(), json::text);
    }

    private static List<String> linesMentioning(final Run run, final String word) {
        final List<String> lines = new ArrayList<>();
        for (final String line : run.err().lines().toList()) {
            if (line.contains(word)) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** The folder an {@code inspect --json} of a process of its own reported. */
    private Path inspectedFolder(final Path home, final Path dataVariable, final Path option) throws Exception {
        final List<String> arguments = new ArrayList<>(List.of("inspect", "--json"));
        if (option != null) {
            arguments.addAll(List.of("--data", option.toString()));
        }
        final Run run = application(variables -> {
            variables.put(TaskManager.HOME_ENV, home.toString());
            if (dataVariable != null) {
                variables.put(TaskManager.DATA_FOLDER_ENV, dataVariable.toString());
            }
        }, arguments);
        assertEquals(0, run.status(), run::text);
        final Map<String, Object> inspection = Json.castMap(Json.parse(run.out()));
        assertEquals(true, inspection.get("ok"), run::text);
        return Path.of((String) Json.castMap(inspection.get("data")).get("folder")).toAbsolutePath().normalize();
    }

    /**
     * Starts the application the way a script does and waits for its end. The environment starts
     * without the application's variables; {@code environment} adds what the case needs.
     */
    private Run application(final Consumer<Map<String, String>> environment, final List<String> arguments)
            throws IOException, InterruptedException {
        return application(environment, arguments, false);
    }

    /**
     * {@link #application(Consumer, List)}; with {@code productionLogging} the process configures
     * its logging the way a user's process does — from the application's own {@code logback.xml},
     * not from the {@code logback-test.xml} the classpath of the tests carries and logback prefers.
     */
    private Run application(final Consumer<Map<String, String>> environment, final List<String> arguments,
                            final boolean productionLogging) throws IOException, InterruptedException {
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        if (productionLogging) {
            command.add("-Dlogback.configurationFile=" + Main.class.getResource("/logback.xml"));
        }
        command.addAll(List.of("-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                Main.class.getName()));
        command.addAll(arguments);
        final ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().remove(TaskManager.HOME_ENV);
        builder.environment().remove(TaskManager.DATA_FOLDER_ENV);
        environment.accept(builder.environment());
        // the error output goes to a file, read after the output: the pipe cannot jam
        final Path errors = temp.resolve("stderr.log");
        builder.redirectError(errors.toFile());

        final Process process = builder.start();
        final String out;
        try {
            out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the process did not end: " + out);
        } finally {
            process.destroyForcibly();
        }
        return new Run(process.exitValue(), out, Files.readString(errors));
    }
}
