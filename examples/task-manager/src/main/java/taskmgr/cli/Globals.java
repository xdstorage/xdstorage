package taskmgr.cli;

import taskmgr.core.AppException;

/**
 * The global options as given: they may stand before or after the command.
 */
final class Globals {

    /** The global options, for the help and the schema. */
    static final Option[] OPTIONS = {
        Option.value("data", Option.NONE, "DIR",
                "the data folder (default: $TASK_MANAGER_DATA, else storage/ under $TASK_MANAGER_HOME,"
                        + " else under ~/.task-manager)"),
        Option.flag("json", Option.NONE, "print one JSON document instead of text — for errors too"),
        Option.flag("pretty", Option.NONE, "indent the JSON"),
        Option.flag("help", 'h', "the list of the commands, or one command in detail"),
        Option.flag("version", 'V', "the version")};

    private String data;
    private boolean dataGiven;
    private boolean json;
    private boolean pretty;
    private boolean help;
    private boolean version;

    /** The folder given with {@code --data}, or {@code null} for the default one. */
    String data() {
        return data;
    }

    boolean json() {
        return json;
    }

    boolean pretty() {
        return pretty;
    }

    boolean help() {
        return help;
    }

    boolean version() {
        return version;
    }

    /** This (the shell's) options with what a line adds on top. */
    Globals with(final Globals line) {
        final Globals merged = new Globals();
        merged.data = data;
        merged.dataGiven = dataGiven;
        merged.json = json || line.json;
        merged.pretty = pretty || line.pretty;
        merged.help = help || line.help;
        merged.version = version || line.version;
        return merged;
    }

    Option option(final String longName) {
        for (final Option option : OPTIONS) {
            if (option.longName().equals(longName)) {
                return option;
            }
        }
        return null;
    }

    Option option(final char shortName) {
        for (final Option option : OPTIONS) {
            if (option.shortName() == shortName) {
                return option;
            }
        }
        return null;
    }

    /** Records a global option; {@code value} is {@code null} for a flag. */
    void set(final String longName, final String value) {
        switch (longName) {
            case "data" -> {
                if (dataGiven) {
                    throw new AppException.Usage("option --data is given twice");
                }
                dataGiven = true;
                data = value;
            }
            case "json" -> json = true;
            case "pretty" -> pretty = true;
            case "help" -> help = true;
            case "version" -> version = true;
            default -> throw new IllegalStateException(longName);
        }
    }
}
