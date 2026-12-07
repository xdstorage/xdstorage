package taskboard.core;

import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;

/**
 * Which tasks a listing selects. Every criterion is optional; a task matches when all the set
 * ones hold.
 * <p>
 * The statuses are served by the {@code by_status} index; the other criteria are applied to the
 * hydrated tasks — an application of this size reads every task anyway, and a filter in memory is
 * exact (case-insensitive text, a tag by id) where an index lookup would be literal.
 *
 * @param statuses   the statuses to select; empty = every status
 * @param projectId  the owning project's id, {@link #UNASSIGNED} for the tasks of no project, or
 *                  {@code null} for any (and none)
 * @param priority   the exact priority, or {@code null} for any
 * @param tagId      a tag the task must carry, or {@code null} for any
 * @param due        the due-date window
 * @param query      a case-insensitive substring of the title or the description, or {@code null}
 */
public record TaskFilter(Set<TaskStatus> statuses, Long projectId, Integer priority, Long tagId,
                         DueWindow due, String query) {

    /** Matches every task. */
    public static final TaskFilter ALL = new TaskFilter(Set.of(), null, null, null, DueWindow.ANY, null);

    /** The {@code projectId} that selects the tasks that belong to no project. */
    public static final long UNASSIGNED = -1L;

    public TaskFilter {
        statuses = statuses == null ? Set.of() : Set.copyOf(statuses);
        due = due == null ? DueWindow.ANY : due;
        query = query == null || query.isBlank() ? null : query.toLowerCase(Locale.ROOT);
    }

    /** Tells whether a status filter is set (and so served through the index). */
    public boolean hasStatuses() {
        return !statuses.isEmpty();
    }

    /**
     * Tells whether the task satisfies every criterion.
     *
     * @param task  a task whose project and tags were hydrated
     * @param today the day the relative due-date windows count from
     * @return whether the task matches
     */
    public boolean matches(final Task task, final LocalDate today) {
        if (!statuses.isEmpty() && (task.getStatus() == null || !statuses.contains(task.getStatus()))) {
            return false;
        }
        if (projectId != null && !ownedBy(task, projectId)) {
            return false;
        }
        if (priority != null && priority != task.getPriority()) {
            return false;
        }
        if (tagId != null && task.getTags().stream()
                .noneMatch(tag -> tag != null && tagId.equals(tag.getId()))) {
            return false;
        }
        if (!due.matches(task.getDueDate(), today)) {
            return false;
        }
        return query == null || contains(task.getTitle(), query) || contains(task.getDescription(), query);
    }

    private static boolean ownedBy(final Task task, final Long projectId) {
        final Long owner = task.getParent() == null ? null : task.getParent().getId();
        return projectId == UNASSIGNED ? owner == null : projectId.equals(owner);
    }

    private static boolean contains(final String text, final String query) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(query);
    }
}