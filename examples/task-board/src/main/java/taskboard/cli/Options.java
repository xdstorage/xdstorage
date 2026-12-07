package taskboard.cli;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a command was given: the values of its options (in the order they came), the flags that
 * were set, and the operands — everything after the command word that is not an option.
 */
public final class Options {

    private final Map<String, List<String>> values = new HashMap<>();
    private final Set<String> flags = new HashSet<>();
    private final List<String> operands = new ArrayList<>();

    /** Tells whether the option was given (a value) or set (a flag). */
    public boolean given(final String longName) {
        return flags.contains(longName) || values.containsKey(longName);
    }

    /** The value of an option given once, or {@code null}. */
    public String value(final String longName) {
        final List<String> all = values.get(longName);
        return all == null ? null : all.get(0);
    }

    /** Every value of a repeatable option, in order; empty when it was not given. */
    public List<String> values(final String longName) {
        final List<String> all = values.get(longName);
        return all == null ? List.of() : List.copyOf(all);
    }

    /** Tells whether the flag was set. */
    public boolean isSet(final String longName) {
        return flags.contains(longName);
    }

    /** The operands, in order. */
    public List<String> operands() {
        return List.copyOf(operands);
    }

    void set(final String longName) {
        flags.add(longName);
    }

    void add(final String longName, final String value) {
        values.computeIfAbsent(longName, name -> new ArrayList<>()).add(value);
    }

    void operand(final String text) {
        operands.add(text);
    }
}
