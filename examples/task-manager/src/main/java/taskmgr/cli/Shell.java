package taskmgr.cli;

import taskmgr.core.AppException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * The interactive mode: one command per line, the same grammar as the command line, on one open
 * storage. An empty line does nothing, {@code #} starts a comment, {@code quit} ends the shell.
 * A line that fails is reported and the next one runs; the exit status is the last non-zero one.
 * <p>
 * Without a terminal the shell reads the whole standard input — a pipe of commands is a batch.
 * With {@code --json} the prompt goes to stderr, so stdout stays one document per command.
 */
final class Shell {

    private static final String PROMPT = "task> ";

    private final Cli session;
    private final Reader in;
    private final PrintWriter out;
    private final PrintWriter err;
    private final boolean json;

    Shell(final Cli session, final Reader in, final PrintWriter out, final PrintWriter err,
          final boolean json) {
        this.session = session;
        this.in = in;
        this.out = out;
        this.err = err;
        this.json = json;
    }

    int run(final boolean interactive) {
        final PrintWriter prompt = json ? err : out;
        final BufferedReader reader = new BufferedReader(in);
        if (interactive) {
            prompt.println(Version.line() + " — `help` lists the commands, `quit` ends the shell.");
        }
        int status = 0;
        while (true) {
            if (interactive) {
                prompt.print(PROMPT);
                prompt.flush();
            }
            final String line;
            try {
                line = reader.readLine();
            } catch (final IOException e) {
                err.println("task-manager: cannot read the input: " + e.getMessage());
                return AppException.Code.STORAGE.exitStatus();
            }
            if (line == null) {
                if (interactive) {
                    prompt.println();
                }
                return status;
            }
            final String text = line.trim();
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            if (text.equals("quit") || text.equals("exit")) {
                return status;
            }
            final String[] argv;
            try {
                argv = words(text);
            } catch (final AppException.Usage e) {
                err.println("task-manager: " + e.getMessage());
                status = e.exitCode();
                continue;
            }
            if (argv.length > 0) {
                final int code = session.execute(argv);
                if (code != 0) {
                    status = code;
                }
            }
        }
    }

    /**
     * Splits a line into words the way a shell does: whitespace separates, {@code "..."} and
     * {@code '...'} keep a text together, a backslash takes the next character as it is (inside
     * double quotes too).
     *
     * @param line the line without the surrounding whitespace
     * @return the words
     * @throws AppException.Usage when a quote is not closed
     */
    static String[] words(final String line) {
        final List<String> words = new ArrayList<>();
        final StringBuilder word = new StringBuilder();
        boolean inWord = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else if (c == '\\' && quote == '"' && i + 1 < line.length()) {
                    word.append(line.charAt(++i));
                } else {
                    word.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
                inWord = true;
            } else if (c == '\\' && i + 1 < line.length()) {
                word.append(line.charAt(++i));
                inWord = true;
            } else if (Character.isWhitespace(c)) {
                if (inWord) {
                    words.add(word.toString());
                    word.setLength(0);
                    inWord = false;
                }
            } else {
                word.append(c);
                inWord = true;
            }
        }
        if (quote != 0) {
            throw new AppException.Usage("a quote is not closed: " + line);
        }
        if (inWord) {
            words.add(word.toString());
        }
        return words.toArray(new String[0]);
    }
}
