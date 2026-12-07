package taskboard.core;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * A window on the due date: the {@code --due} filter and the dashboard's tables.
 * <p>
 * The forms: {@code overdue} (before today), {@code today}, {@code week} (today and the six days
 * after), {@code none} (no due date), {@code before:YYYY-MM-DD}, {@code after:YYYY-MM-DD} and
 * {@code on:YYYY-MM-DD}.
 */
public final class DueWindow {

    /** The windows a due date can be matched against. */
    public enum Kind {
        ANY, OVERDUE, TODAY, WEEK, NONE, BEFORE, AFTER, ON
    }

    /** Matches every task. */
    public static final DueWindow ANY = new DueWindow(Kind.ANY, null);
    /** Due before today. */
    public static final DueWindow OVERDUE = new DueWindow(Kind.OVERDUE, null);
    /** Due today. */
    public static final DueWindow TODAY = new DueWindow(Kind.TODAY, null);
    /** Due today or in the six days after. */
    public static final DueWindow WEEK = new DueWindow(Kind.WEEK, null);
    /** No due date. */
    public static final DueWindow NONE = new DueWindow(Kind.NONE, null);

    private static final int WEEK_DAYS = 7;

    private final Kind kind;
    private final LocalDate date;

    private DueWindow(final Kind kind, final LocalDate date) {
        this.kind = kind;
        this.date = date;
    }

    public Kind kind() {
        return kind;
    }

    /** The bound of a {@code before:}, {@code after:} or {@code on:} window; {@code null} otherwise. */
    public LocalDate date() {
        return date;
    }

    /**
     * Parses the {@code --due} value.
     *
     * @param text the value as typed
     * @return the window
     * @throws IllegalArgumentException when the value is not one of the forms
     */
    public static DueWindow parse(final String text) {
        final String value = text.trim().toLowerCase(java.util.Locale.ROOT);
        switch (value) {
            case "any":
            case "all":
                return ANY;
            case "overdue":
                return OVERDUE;
            case "today":
                return TODAY;
            case "week":
                return WEEK;
            case "none":
            case "no-date":
                return NONE;
            default:
                break;
        }
        final int colon = value.indexOf(':');
        final String head = colon < 0 ? value : value.substring(0, colon);
        try {
            switch (head) {
                case "before":
                    return new DueWindow(Kind.BEFORE, LocalDate.parse(value.substring(colon + 1)));
                case "after":
                    return new DueWindow(Kind.AFTER, LocalDate.parse(value.substring(colon + 1)));
                case "on":
                    return new DueWindow(Kind.ON, LocalDate.parse(value.substring(colon + 1)));
                default:
                    break;
            }
        } catch (final IndexOutOfBoundsException | DateTimeParseException e) {
            throw new IllegalArgumentException("--due '" + text + "' — expected a date after '" + head + ':'
                    + "', like " + head + ":2030-01-31");
        }
        throw new IllegalArgumentException("--due '" + text + "' — expected overdue, today, week, none,"
                + " before:DATE, after:DATE or on:DATE");
    }

    /** The name of the window as the filter bar shows it. */
    @Override
    public String toString() {
        return switch (kind) {
            case ANY -> "any due date";
            case OVERDUE -> "overdue";
            case TODAY -> "due today";
            case WEEK -> "due this week";
            case NONE -> "no due date";
            case BEFORE -> "before " + date;
            case AFTER -> "after " + date;
            case ON -> "on " + date;
        };
    }

    /**
     * Tells whether a due date falls into the window.
     *
     * @param due  the due date; {@code null} when the task has none
     * @param today the day the relative windows count from
     * @return whether the due date matches
     */
    public boolean matches(final LocalDate due, final LocalDate today) {
        return switch (kind) {
            case ANY -> true;
            case NONE -> due == null;
            case OVERDUE -> due != null && due.isBefore(today);
            case TODAY -> due != null && due.isEqual(today);
            case WEEK -> due != null && !due.isBefore(today) && due.isBefore(today.plusDays(WEEK_DAYS));
            case BEFORE -> due != null && due.isBefore(date);
            case AFTER -> due != null && due.isAfter(date);
            case ON -> due != null && due.isEqual(date);
        };
    }
}
