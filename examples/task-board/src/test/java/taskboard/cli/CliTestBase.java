package taskboard.cli;

import taskboard.json.Json;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.io.TempDir;

/**
 * The harness of the command tests: every {@link #run} is one command as a process would run it —
 * its own session on a fresh data folder, the storage opened by the command and closed after it.
 * {@link #json} additionally insists on the output contract: stdout is exactly one document.
 */
abstract class CliTestBase {

    @TempDir
    Path temp;

    private final StringWriter outBuffer = new StringWriter();
    private final StringWriter errBuffer = new StringWriter();

    /** What the command reads when it asks for the standard input. */
    String stdin = "";

    /** The data folder of the test — created by the first command that opens it. */
    Path data() {
        return temp.resolve("data");
    }

    /** Runs one command against the test's data folder. */
    int run(final String... arguments) {
        return runWith(data(), arguments);
    }

    /** Runs one command against the given folder (or whatever stands there). */
    int runWith(final Path folder, final String... arguments) {
        outBuffer.getBuffer().setLength(0);
        errBuffer.getBuffer().setLength(0);
        final List<String> argv = new ArrayList<>(List.of("--data", folder.toString()));
        argv.addAll(List.of(arguments));
        try (Cli cli = new Cli(new StringReader(stdin), new PrintWriter(outBuffer, true),
                new PrintWriter(errBuffer, true), false)) {
            return cli.execute(argv.toArray(new String[0]));
        }
    }

    String out() {
        return outBuffer.toString();
    }

    String err() {
        return errBuffer.toString();
    }

    /** A command's answer: the exit status and the one document on stdout. */
    record Answer(int status, Map<String, Object> document) {
        /** The {@code data} when it is an object. */
        Map<String, Object> data() {
            return Json.castMap(document.get("data"));
        }

        /** The {@code data} (or a field of it) when it is an array of objects. */
        List<Map<String, Object>> list(final String field) {
            return objects(field == null ? document.get("data") : data().get(field));
        }

        /** The {@code error} of a failure. */
        Map<String, Object> error() {
            return Json.castMap(document.get("error"));
        }
    }

    /** Runs the command with {@code --json} and parses what it printed. */
    Answer json(final String... arguments) {
        final String[] withJson = Arrays.copyOf(arguments, arguments.length + 1);
        withJson[arguments.length] = "--json";
        final int status = run(withJson);
        return new Answer(status, Json.castMap(Json.parse(out())));
    }

    /** Runs the command with {@code --json} against the given folder and parses what it printed. */
    Answer jsonWith(final Path folder, final String... arguments) {
        final String[] withJson = Arrays.copyOf(arguments, arguments.length + 1);
        withJson[arguments.length] = "--json";
        return new Answer(runWith(folder, withJson), Json.castMap(Json.parse(out())));
    }

    /** The objects of a parsed array. */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> objects(final Object array) {
        return (List<Map<String, Object>>) array;
    }

    /** Creates a task through the command and answers its id. */
    long createTask(final String title, final String... options) {
        final List<String> arguments = new ArrayList<>(List.of("add", title));
        arguments.addAll(List.of(options));
        return created(json(arguments.toArray(new String[0])));
    }

    /** Creates a project through the command and answers its id. */
    long createProject(final String name) {
        return (Long) json("project", "add", name).data().get("id");
    }

    /** The id of the first created task of an {@code add} answer. */
    static long created(final Answer answer) {
        return (Long) answer.list("created").get(0).get("id");
    }

    /** The titles of a {@code list} answer, in order. */
    static List<String> titles(final Answer answer) {
        final List<String> titles = new ArrayList<>();
        for (final Map<String, Object> task : answer.list(null)) {
            titles.add((String) task.get("title"));
        }
        return titles;
    }
}
