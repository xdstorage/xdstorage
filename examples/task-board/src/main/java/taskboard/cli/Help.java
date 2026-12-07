package taskboard.cli;

import taskboard.core.AppException;

import java.util.ArrayList;
import java.util.List;

/**
 * The help texts, generated from the {@linkplain Command command list} — the same list the parser
 * reads, so the help cannot promise what the parser refuses.
 */
public final class Help {

    private static final int LINE = 80;
    private static final int GAP = 2;

    private Help() {
    }

    /**
     * The help about a topic.
     *
     * @param topic a command's name or alias, a group's name ({@code project}), or {@code null}
     *              for the overview
     * @return the text
     * @throws AppException.Usage when no command has this name
     */
    public static String about(final String topic) {
        if (topic == null || topic.isBlank()) {
            return overview();
        }
        if (Command.isGroup(topic)) {
            return group(topic);
        }
        Command command = Command.byName(topic);
        if (command == null) {
            command = Command.topLevel(topic);
        }
        if (command == null) {
            throw new AppException.Usage("no command '" + topic + "' — `help` lists them");
        }
        return command(command);
    }

    /** The whole application on one screen. */
    static String overview() {
        final StringBuilder text = new StringBuilder();
        text.append(Version.line()).append(" — a task board on XdStorage: the tasks lined up by priority,"
                + " the links between them\n");
        text.append('\n');
        text.append("Usage:\n");
        text.append("  task-board [global options] COMMAND [options] [operands]\n");
        text.append("  task-board              the shell when a terminal is attached;"
                + " `shell` also reads commands from a pipe\n");
        text.append('\n');
        text.append("Commands:\n");
        final List<String[]> rows = new ArrayList<>();
        for (final Command command : Command.all()) {
            rows.add(new String[] {"  " + command.usage(), command.headline()});
        }
        text.append(listing(rows));
        text.append("  `help COMMAND` explains one. `projects` and `tags` list them; ls, del, delete,"
                + " update and new\n  are aliases. Destructive commands need --yes.\n");
        text.append('\n');
        text.append("For programs and agents: every command takes --json and prints one document —\n");
        text.append("  {\"ok\":true,\"command\":\"list\",\"data\":…} or"
                + " {\"ok\":false,\"command\":\"edit\",\"error\":{\"code\":\"NOT_FOUND\",\"message\":…}}.\n");
        text.append("  The exit status repeats the code; `task-board schema` prints the contract.\n");
        text.append('\n');
        text.append("Global options (before or after the command):\n");
        final List<String[]> options = new ArrayList<>();
        for (final Option option : Globals.OPTIONS) {
            options.add(new String[] {"  " + option.spelling() + argument(option), option.help()});
        }
        text.append(listing(options));
        text.append('\n');
        text.append("Exit status:\n");
        text.append("  0  ok\n");
        text.append("  1  a command, an option or a value is wrong\n");
        text.append("  2  no such task, project, tag or link\n");
        text.append("  3  refused: a name is in use, a project still holds tasks, a link would make a circle"
                + " of blocking,\n     the data folder is open elsewhere\n");
        text.append("  4  the storage failed\n");
        return text.toString();
    }

    /** The commands of a group. */
    static String group(final String group) {
        final StringBuilder text = new StringBuilder();
        text.append("Usage:\n");
        final List<String[]> rows = new ArrayList<>();
        for (final Command command : Command.group(group)) {
            text.append("  task-board ").append(command.usage());
            if (command.options().length > 0) {
                text.append(" [options]");
            }
            text.append('\n');
            rows.add(new String[] {"  " + command.usage().substring(group.length() + 1), command.headline()});
        }
        text.append('\n');
        text.append(listing(rows));
        text.append("`help ").append(group).append(" <command>` explains one of them.\n");
        return text.toString();
    }

    /** One command in detail. */
    static String command(final Command command) {
        final StringBuilder text = new StringBuilder();
        text.append("Usage:\n  task-board ").append(command.usage());
        if (command.options().length > 0) {
            text.append(" [options]");
        }
        text.append('\n');
        if (command.aliases().length > 0) {
            text.append("Also written: ").append(String.join(", ", command.aliases())).append('\n');
        }
        text.append('\n');
        for (final String line : wrap(command.summary(), LINE)) {
            text.append(line).append('\n');
        }
        if (command.options().length > 0) {
            text.append("\nOptions:\n");
            final List<String[]> rows = new ArrayList<>();
            for (final Option option : command.options()) {
                rows.add(new String[] {"  " + option.spelling() + argument(option), option.help()});
            }
            text.append(listing(rows));
        }
        text.append("\nJSON data: ").append(command.data()).append('\n');
        if (command.destructive()) {
            text.append("Needs --yes.\n");
        }
        text.append("\nExamples:\n");
        for (final String example : command.examples()) {
            text.append("  task-board ").append(example).append('\n');
        }
        return text.toString();
    }

    private static String argument(final Option option) {
        return option.takesValue() ? " " + option.argument() : "";
    }

    /** Two columns: the left one as wide as its longest entry, the right one wrapped to the line. */
    private static String listing(final List<String[]> rows) {
        int left = 0;
        for (final String[] row : rows) {
            left = Math.max(left, Tables.width(row[0]));
        }
        final StringBuilder text = new StringBuilder();
        for (final String[] row : rows) {
            final List<String> lines = wrap(row[1], LINE - left - GAP);
            text.append(Tables.padded(row[0], left, false)).append(" ".repeat(GAP)).append(lines.get(0)).append('\n');
            for (int i = 1; i < lines.size(); i++) {
                text.append(" ".repeat(left + GAP)).append(lines.get(i)).append('\n');
            }
        }
        return text.toString();
    }

    /** Splits the text at spaces so that no line is wider than the width. */
    private static List<String> wrap(final String text, final int width) {
        final List<String> lines = new ArrayList<>();
        final StringBuilder line = new StringBuilder();
        for (final String word : text.trim().split("\\s+")) {
            if (line.length() > 0 && Tables.width(line + " " + word) > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.length() == 0 ? "" : " ").append(word);
        }
        lines.add(line.toString());
        return lines;
    }
}
