package taskmgr.cli;

import org.junit.jupiter.api.Test;
import taskmgr.Main;
import taskmgr.core.AppException;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shell: a pipe of commands is a batch, a terminal gets a prompt, the grammar is the same. */
class CliShellTest extends CliTestBase {

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    /** Runs the application exactly as {@code main} would, with the given input. */
    private int start(final String input, final boolean terminal, final String... arguments) {
        out.getBuffer().setLength(0);
        err.getBuffer().setLength(0);
        final String[] argv = new String[arguments.length + 2];
        argv[0] = "--data";
        argv[1] = data().toString();
        System.arraycopy(arguments, 0, argv, 2, arguments.length);
        return Main.run(argv, new StringReader(input), new PrintWriter(out, true), new PrintWriter(err, true),
                terminal);
    }

    private String outText() {
        return out.toString();
    }

    private String errText() {
        return err.toString();
    }

    @Test
    void aPipeOfCommandsRunsOnOneOpenStorage() {
        final int status = start("project add Engine\n"
                + "add \"Task one\" -p Engine\n"
                + "\n"
                + "# a comment\n"
                + "list --json\n"
                + "show 99\n"
                + "bogus\n"
                + "list\n"
                + "quit\n"
                + "list\n", false, "shell");

        assertEquals(1, status, "the last non-zero status: the unknown command");
        final String text = outText();
        assertTrue(text.contains("Created project #"), text);
        assertTrue(text.contains("Created task #"), text);
        assertEquals(1, text.lines().filter(line -> line.startsWith("{\"ok\"")).count(), text);
        assertEquals(1, text.lines().filter(line -> line.startsWith("Tasks: ")).count(), text);
        assertFalse(text.contains("task> "), text);
        assertTrue(errText().contains("task-manager: no task #99"), errText());
        assertTrue(errText().contains("task-manager: unknown command 'bogus'"), errText());
        assertEquals(List.of("Task one"), titles(json("list")));
    }

    @Test
    void aTerminalGetsAGreetingAndAPrompt() {
        assertEquals(0, start("\nquit\n", true, "shell"), errText());

        assertTrue(outText().startsWith("task-manager " + Version.current()
                + " — `help` lists the commands, `quit` ends the shell.\n"), outText());
        assertTrue(outText().endsWith("task> task> "), outText());
    }

    @Test
    void withJsonThePromptGoesToStderr() {
        assertEquals(0, start("project add Engine\nquit\n", true, "--json", "shell"), errText());

        assertEquals(1, outText().lines().count(), outText());
        assertTrue(outText().startsWith("{\"ok\":true,\"command\":\"project add\""), outText());
        assertTrue(errText().contains("task> "), errText());
    }

    @Test
    void exitEndsTheShellAndTheEndOfTheInputToo() {
        assertEquals(0, start("exit\nlist\n", false, "shell"));
        assertEquals("", outText());
        assertEquals(0, start("", false, "shell"));
        assertEquals("", outText());
    }

    @Test
    void aLineCannotChangeTheDataFolderOfTheShell() {
        assertEquals(1, start("list --data /elsewhere\nquit\n", false, "shell"), errText());

        assertTrue(errText().contains("the data folder is fixed for the whole shell — it was given as "
                + data() + " on the `shell` command"), errText());
    }

    @Test
    void anUnbalancedQuoteIsReportedAndTheShellGoesOn() {
        assertEquals(1, start("add \"unclosed\nproject add Engine\nquit\n", false, "shell"), errText());

        assertTrue(errText().contains("task-manager: a quote is not closed: add \"unclosed"), errText());
        assertTrue(outText().contains("Created project #"), outText());
    }

    @Test
    void quotesKeepATextTogether() {
        assertArrayEquals(new String[] {"add", "Fix the build", "-D", "a \"quoted\" word", "it's"},
                Shell.words("add \"Fix the build\" -D \"a \\\"quoted\\\" word\" it\\'s"));
        assertArrayEquals(new String[] {"add", "two words"}, Shell.words("add 'two words'"));
        assertArrayEquals(new String[] {"add", "a\\b"}, Shell.words("add \"a\\\\b\""));
        assertArrayEquals(new String[] {"add", "  "}, Shell.words("add \"  \""));
        assertArrayEquals(new String[] {"-x"}, Shell.words("\\-x"));
        assertArrayEquals(new String[0], Shell.words("   "));
        assertThrows(AppException.Usage.class, () -> Shell.words("add \"unclosed"));
    }

    @Test
    void withoutACommandAndWithoutATerminalTheHelpIsPrinted() {
        final int status = Main.run(new String[0], new StringReader(""), new PrintWriter(out, true),
                new PrintWriter(err, true), false);

        assertEquals(1, status);
        assertTrue(outText().contains("Commands:\n"), outText());
        assertTrue(outText().contains("add [TITLE]"), outText());
        assertTrue(errText().contains("no command — the shell needs a terminal; `task-manager shell` reads commands"
                + " from a pipe."), errText());
    }
}
