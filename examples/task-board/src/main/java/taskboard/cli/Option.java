package taskboard.cli;

/**
 * One option a command takes.
 *
 * @param longName    the name after {@code --}
 * @param shortName   the single-letter form after {@code -}, or {@link #NONE}
 * @param takesValue  whether a value follows the name
 * @param repeatable  whether the option may be given more than once
 * @param argument    how the help names the value, for example {@code ID|NAME}
 * @param help        what the option does
 */
record Option(String longName, char shortName, boolean takesValue, boolean repeatable, String argument,
              String help) {

    /** No short form. */
    static final char NONE = '\0';

    static Option value(final String longName, final char shortName, final String argument, final String help) {
        return new Option(longName, shortName, true, false, argument, help);
    }

    static Option values(final String longName, final char shortName, final String argument, final String help) {
        return new Option(longName, shortName, true, true, argument, help);
    }

    static Option flag(final String longName, final char shortName, final String help) {
        return new Option(longName, shortName, false, false, null, help);
    }

    /** {@code -p, --project} or {@code --title}, aligned for a list of options. */
    String spelling() {
        return shortName == NONE ? "    --" + longName : "-" + shortName + ", --" + longName;
    }
}
