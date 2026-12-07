package taskboard.model;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The workflow state of a task, in workflow order.
 * <p>
 * A task is captured as a {@code DRAFT} (not yet committed to), becomes {@code OPEN} when it is
 * ready to be worked on, {@code WIP} while it is being worked on and {@code DONE} when finished.
 * The names are what the storage holds (an enum is stored as its constant name) and what every
 * command accepts; {@link #parse(String)} also takes a few lower-case aliases.
 */
public enum TaskStatus {
    DRAFT,
    OPEN,
    WIP,
    DONE;

    /**
     * Tells whether this state counts as finished — the only state excluded from the "open work"
     * views (overdue, today, the default dashboard tables).
     *
     * @return {@code true} only for {@code DONE}
     */
    public boolean isFinished() {
        return this == DONE;
    }

    /**
     * The statuses that are not finished, in workflow order.
     *
     * @return {@code DRAFT}, {@code OPEN} and {@code WIP}
     */
    public static Set<TaskStatus> active() {
        return EnumSet.range(DRAFT, WIP);
    }

    /** The aliases by their lower-case spelling. */
    private static final Map<String, TaskStatus> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("new", DRAFT);
        ALIASES.put("todo", OPEN);
        ALIASES.put("doing", WIP);
        ALIASES.put("in-progress", WIP);
        ALIASES.put("progress", WIP);
        ALIASES.put("closed", DONE);
        ALIASES.put("complete", DONE);
        ALIASES.put("completed", DONE);
    }

    /**
     * The aliases {@link #parse(String)} takes besides the constant names, by lower-case spelling.
     *
     * @return the aliases in the order the help lists them
     */
    public static Map<String, TaskStatus> aliases() {
        return Collections.unmodifiableMap(ALIASES);
    }

    /**
     * Resolves a status from a command-line or JSON value: the constant name in any case, or one
     * of the aliases {@code todo} ({@code OPEN}), {@code doing} / {@code in-progress}
     * ({@code WIP}) and {@code closed} / {@code completed} ({@code DONE}).
     *
     * @param value the text to resolve; blank values are refused
     * @return the resolved status
     * @throws IllegalArgumentException when the value matches no status (the message names them all)
     */
    public static TaskStatus parse(final String value) {
        if (value != null) {
            final String text = value.trim();
            for (final TaskStatus status : values()) {
                if (status.name().equalsIgnoreCase(text)) {
                    return status;
                }
            }
            final TaskStatus alias = ALIASES.get(text.toLowerCase(Locale.ROOT));
            if (alias != null) {
                return alias;
            }
        }
        throw new IllegalArgumentException(
                "unknown status '" + value + "' — expected one of: DRAFT, OPEN, WIP, DONE");
    }
}
