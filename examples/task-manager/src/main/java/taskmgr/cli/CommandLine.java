package taskmgr.cli;

import taskmgr.core.AppException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The command line parser: one grammar for the single command and for every line of the shell.
 * <p>
 * The command word comes first, after optional global options ({@code --json}, {@code --data},
 * … — they are accepted after the command too). What follows belongs to the command: its options
 * in either form ({@code --project Engine}, {@code --project=Engine}, {@code -p Engine},
 * {@code -pEngine}, {@code -p=Engine}) and its operands. {@code --} ends the options, so a title may start with a
 * dash. Everything structural is decided here — an unknown command or option, a missing or
 * repeated value, a wrong number of operands, a conflicting pair, a destructive command without
 * {@code --yes} — before anything is opened.
 */
public final class CommandLine {

    /** Options that cannot be given together: either one or the other. */
    private static final Map<Command, String[][]> EITHER_OR = Map.of(
            Command.EDIT, new String[][] {{"due", "no-due"}, {"project", "no-project"}},
            Command.LIST, new String[][] {{"project", "no-project"}, {"status", "open"}},
            Command.TAG_RENAME, new String[][] {{"color", "merge"}});

    private CommandLine() {
    }

    /**
     * What a parse produced.
     *
     * @param globals the global options
     * @param help    {@code -h}/{@code --help} was given — show help instead of running anything
     * @param topic   what the help is about: a command's name, a group's ({@code project}), or
     *                {@code null} for the list of the commands
     * @param version {@code -V}/{@code --version} was given
     * @param command the command; {@code null} when only help or the version was asked
     * @param options what the command was given; empty when there is no command
     */
    public record Parsed(Globals globals, boolean help, String topic, boolean version, Command command,
                         Options options) {
    }

    /**
     * Parses a command line.
     *
     * @param argv the arguments after the program name
     * @return what was asked
     * @throws AppException.Usage when the line is not a command of this application
     */
    public static Parsed parse(final String[] argv) {
        return new Parser(argv).parse();
    }

    /**
     * The command a line names, as far as one can tell without validating the rest — for the
     * error envelope of a line that turned out to be wrong.
     *
     * @param argv the arguments
     * @return the canonical name, or {@code null}
     */
    public static String commandWord(final String[] argv) {
        String group = null;
        for (int i = 0; i < argv.length; i++) {
            final String arg = argv[i];
            if (arg.equals("--data")) {
                i++;   // the option and its value
                continue;
            }
            if (isOption(arg)) {
                continue;
            }
            if (group == null && Command.isGroup(arg)) {
                group = arg;
                continue;
            }
            final Command command = group == null ? Command.topLevel(arg) : Command.grouped(group, arg);
            return command == null ? null : command.word();
        }
        return null;
    }

    private static boolean isOption(final String arg) {
        return arg.length() > 1 && arg.charAt(0) == '-';
    }

    private static AppException.Usage usage(final String message) {
        return new AppException.Usage(message);
    }

    private static String optionsOf(final Command command) {
        final List<String> names = new ArrayList<>();
        for (final Option option : command.options()) {
            names.add("--" + option.longName());
        }
        return String.join(", ", names);
    }

    private static String globalsList() {
        final List<String> names = new ArrayList<>();
        for (final Option option : Globals.OPTIONS) {
            names.add("--" + option.longName());
        }
        return String.join(", ", names);
    }

    /** The parser behind {@link #parse(String[])}. */
    private static final class Parser {
        private final String[] argv;
        private final Globals globals = new Globals();
        private final Options options = new Options();
        private int index;

        Parser(final String[] argv) {
            this.argv = argv;
        }

        Parsed parse() {
            Command command = null;
            String group = null;
            String unknown = null;

            // up to the command word: global options only
            while (index < argv.length) {
                final String arg = argv[index];
                if (arg.equals("--")) {
                    index++;
                } else if (isOption(arg)) {
                    read(null);
                } else {
                    index++;
                    if (Command.isGroup(arg)) {
                        group = arg;
                        if (index < argv.length && !isOption(argv[index])) {
                            final String sub = argv[index++];
                            command = Command.grouped(group, sub);
                            if (command == null) {
                                unknown = group + " " + sub;
                            }
                        }
                    } else {
                        command = Command.topLevel(arg);
                        if (command == null) {
                            unknown = arg;
                        }
                    }
                    break;
                }
            }
            if (unknown != null) {
                final String known = group != null
                        ? "`" + group + "` takes " + subWords(group)
                        : "`help` lists the commands";
                throw usage("unknown command '" + unknown + "' — " + known);
            }

            // after the command word: the command's options, the global ones, the operands
            boolean endOfOptions = false;
            while (index < argv.length) {
                final String arg = argv[index];
                if (endOfOptions) {
                    options.operand(arg);
                    index++;
                } else if (arg.equals("--")) {
                    endOfOptions = true;
                    index++;
                } else if (isOption(arg)) {
                    read(command);
                } else {
                    options.operand(arg);
                    index++;
                }
            }

            if (globals.help()) {
                return new Parsed(globals, true, command == null ? group : command.word(), false, null,
                        new Options());
            }
            if (globals.version()) {
                return new Parsed(globals, false, null, true, null, new Options());
            }
            if (command == null) {
                throw usage(group == null ? "no command — `help` lists them"
                        : "`" + group + "` takes " + subWords(group) + " — `help " + group + "` explains them");
            }
            check(command);
            return new Parsed(globals, false, null, false, command, options);
        }

        private String subWords(final String group) {
            final List<String> words = new ArrayList<>();
            for (final Command command : Command.group(group)) {
                words.add(command.word().substring(group.length() + 1));
            }
            final String last = words.remove(words.size() - 1);
            return String.join(", ", words) + " or " + last;
        }

        /** Reads the option {@code argv[index]} and its value, if it takes one. */
        private void read(final Command command) {
            final String arg = argv[index];
            final boolean longForm = arg.startsWith("--");
            final String body = longForm ? arg.substring(2) : arg.substring(1);
            final int equals = longForm ? body.indexOf('=') : -1;
            final String spelled = equals < 0 ? body : body.substring(0, equals);
            final Option own = command == null ? null
                    : (longForm ? command.option(spelled) : command.option(body.charAt(0)));
            final Option option = own != null ? own
                    : (longForm ? globals.option(spelled) : globals.option(body.charAt(0)));
            if (option == null) {
                throw usage("unknown option '" + arg + "' — "
                        + (command == null ? "the global options are " + globalsList()
                        : "`" + command.word() + "` takes " + optionsOf(command)
                        + "; the global ones are " + globalsList()));
            }

            // --name=value, -name; a short value option may carry its value attached: -pEngine —
            // behind an equals sign too: -p=Engine (a search text that starts with one is still
            // given as --query==… or as the next argument)
            String value = equals < 0 ? null : body.substring(equals + 1);
            final String attached = longForm || body.length() < 2 ? "" : body.substring(1);
            if (!option.takesValue()) {
                if (value != null) {
                    throw usage("option --" + option.longName() + " takes no value");
                }
                if (!attached.isEmpty()) {
                    throw usage("option " + arg + " takes no value — short options are written one by one");
                }
            } else if (value == null) {
                if (!attached.isEmpty()) {
                    value = attached.substring(attached.charAt(0) == '=' ? 1 : 0);
                } else if (index + 1 < argv.length) {
                    value = argv[++index];
                } else {
                    throw usage("option " + option.spelling() + " needs a value: " + option.spelling()
                            + " " + option.argument());
                }
            }
            record(command, option, value);
            index++;
        }

        /** Files the option: a command's own, or a global one. */
        private void record(final Command command, final Option option, final String value) {
            final boolean own = command != null && command.option(option.longName()) != null;
            if (!own) {
                globals.set(option.longName(), value);
            } else if (value == null) {
                options.set(option.longName());
            } else {
                if (!option.repeatable() && options.given(option.longName())) {
                    throw usage("option --" + option.longName() + " is given twice");
                }
                options.add(option.longName(), value);
            }
        }

        private void check(final Command command) {
            final int count = options.operands().size();
            // `add --input` takes the title from the JSON; `edit --input` may be an array that names every task
            final boolean fromInput = options.given("input") && (command == Command.ADD || command == Command.EDIT);
            final int minimum = fromInput ? 0 : command.minOperands();
            if (count < minimum || count > command.maxOperands()) {
                final String takes = command.operands().isEmpty()
                        ? "takes no operands"
                        : "takes " + command.operands().replace("[", "").replace("]", "");
                throw usage("`" + command.word() + "` " + takes + " — got " + count
                        + ". For example: " + command.examples()[0]);
            }
            for (final String[] pair : EITHER_OR.getOrDefault(command, new String[0][])) {
                if (options.given(pair[0]) && options.given(pair[1])) {
                    throw usage("give either --" + pair[0] + " or --" + pair[1] + ", not both");
                }
            }
            if (command.destructive() && !options.isSet("yes")) {
                throw usage("`" + command.word() + "` deletes without a way back — pass --yes (or -y) to confirm");
            }
        }
    }
}
