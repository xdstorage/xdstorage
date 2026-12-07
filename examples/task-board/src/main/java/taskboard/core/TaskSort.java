package taskboard.core;

import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.util.Comparator;

/**
 * The fields a task listing can be ordered by ({@code --sort}, and the GUI's column headers).
 * <p>
 * The primary key never puts a missing value first: a task without a due date sorts after the
 * dated ones in both directions. Ties are broken by priority (1 first) and then by id, so the
 * order is always total and stable.
 */
public enum TaskSort {

    /** By due date — the default view of a task list. */
    DUE("due"),
    /** By priority, the most important first. */
    PRIORITY("priority"),
    /** By status in workflow order. */
    STATUS("status"),
    /** By title, ignoring case. */
    TITLE("title"),
    /** By id. */
    ID("id"),
    /** By the last change. */
    UPDATED("updated");

    private final String option;

    TaskSort(final String option) {
        this.option = option;
    }

    /** The name as {@code --sort} takes it. */
    public String option() {
        return option;
    }

    /**
     * Resolves a {@code --sort} value.
     *
     * @param text the value as typed
     * @return the sort
     * @throws IllegalArgumentException when the value names no sort
     */
    public static TaskSort parse(final String text) {
        for (final TaskSort sort : values()) {
            if (sort.option.equalsIgnoreCase(text.trim())) {
                return sort;
            }
        }
        throw new IllegalArgumentException("unknown sort '" + text + "' — expected one of: "
                + String.join(", ", java.util.Arrays.stream(values()).map(TaskSort::option).toList()));
    }

    /** The comparator for one direction. */
    public Comparator<Task> comparator(final boolean descending) {
        final Comparator<Task> primary;
        switch (this) {
            case DUE:
                primary = Comparator.comparing(Task::getDueDate, order(descending));
                break;
            case PRIORITY:
                primary = Comparator.comparingInt(priorityKey(descending));
                break;
            case STATUS:
                primary = Comparator.comparingInt(statusKey(descending));
                break;
            case TITLE:
                primary = Comparator.comparing(Task::getTitle, textOrder(descending));
                break;
            case ID:
                primary = Comparator.comparing(Task::getId, order(descending));
                break;
            default:
                primary = Comparator.comparing(Task::getUpdatedAt, order(descending));
                break;
        }
        return primary.thenComparingInt(priorityKey(false)).thenComparing(Task::getId, order(false));
    }

    private static <T extends Comparable<? super T>> Comparator<T> order(final boolean descending) {
        return descending
                ? Comparator.nullsLast(Comparator.<T>reverseOrder())
                : Comparator.nullsLast(Comparator.<T>naturalOrder());
    }

    private static Comparator<String> textOrder(final boolean descending) {
        return Comparator.nullsLast(descending
                ? String.CASE_INSENSITIVE_ORDER.reversed()
                : String.CASE_INSENSITIVE_ORDER);
    }

    /** A missing priority or status sorts as the least important; 1 is the top priority. */
    private static java.util.function.ToIntFunction<Task> priorityKey(final boolean descending) {
        return task -> {
            final int priority = task.getPriority() < Task.MIN_PRIORITY ? Task.MAX_PRIORITY : task.getPriority();
            return descending ? Task.MAX_PRIORITY - priority : priority;
        };
    }

    private static java.util.function.ToIntFunction<Task> statusKey(final boolean descending) {
        return task -> {
            final int ordinal = task.getStatus() == null ? 0 : task.getStatus().ordinal();
            return descending ? TaskStatus.values().length - ordinal : ordinal;
        };
    }
}
