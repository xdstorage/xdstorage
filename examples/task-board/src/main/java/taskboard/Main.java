package taskboard;

import taskboard.cli.Cli;
import taskboard.cli.Help;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/**
 * The entry point. One command, or — with no arguments on a terminal — the shell; with no
 * arguments and no terminal, the help and the exit status 1 (a command was clearly meant).
 */
public final class Main {

    private Main() {
    }

    public static void main(final String[] args) {
        final PrintWriter out = utf8(FileDescriptor.out);
        final PrintWriter err = utf8(FileDescriptor.err);
        final int status = run(args, new InputStreamReader(System.in, StandardCharsets.UTF_8), out, err,
                System.console() != null);
        // the writers buffer, and the process ends with System.exit: what a command printed
        // without ending a line — the help — reaches its reader only through this flush
        out.flush();
        err.flush();
        System.exit(status);
    }

    /**
     * Runs the application.
     *
     * @param argv     the arguments after the program name
     * @param stdin    the standard input
     * @param out      the standard output
     * @param err      the standard error
     * @param terminal whether the standard input is a terminal
     * @return the exit status
     */
    public static int run(final String[] argv, final Reader stdin, final PrintWriter out,
                          final PrintWriter err, final boolean terminal) {
        try (Cli cli = new Cli(stdin, out, err, terminal)) {
            if (argv.length > 0) {
                return cli.execute(argv);
            }
            if (terminal) {
                return cli.execute(new String[] {"shell"});
            }
            out.print(Help.about(null));
            err.println("task-board: no command — the shell needs a terminal;"
                    + " `task-board shell` reads commands from a pipe.");
            return 1;
        }
    }

    /**
     * The stream as it is, in UTF-8. The writer flushes itself on a line; what is printed
     * without one stays buffered until {@link #main} flushes before the exit.
     */
    private static PrintWriter utf8(final FileDescriptor descriptor) {
        return new PrintWriter(new OutputStreamWriter(new FileOutputStream(descriptor), StandardCharsets.UTF_8),
                true);
    }
}
