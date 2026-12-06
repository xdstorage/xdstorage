package taskmgr.core;

import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Which tasks a listing selects. Every criterion is optional; a task matches when all the set
 * ones hold.
 * <p>
 * The statuses are served by the {@code by_status} index; the other criteria are applied to the
 * hydrated tasks — an application of this size reads every task anyway, and a filter in memory is
 * exact (case-insensitive text, a tag by id) where an index lookup would be literal.
 * <p>
 * The text is a search: {@link #words()} are the blank-separated words of what was typed, in
 * lower case. A task matches when every one of them occurs — in any case, as a substring — in
 * its title or its description. The order of the words does not matter, and a task whose title
 * and description both carry a word is found once: it is one task.
 *
 * @param statuses  the statuses to select; empty = every status
 * @param projectId the owning project's id, {@link #UNASSIGNED} for the tasks of no project, or
 *                  {@code null} for any (and none)
 * @param priority  the exact priority, or {@code null} for any
 * @param tagId     a tag the task must carry, or {@code null} for any
 * @param due       the due-date window
 * @param words     the words of the search, in lower case; empty = no text filter
 */
public record TaskFilter(Set<TaskStatus> statuses, Long projectId, Integer priority, Long tagId,
                         DueWindow due, List<String> words) {

    /** Matches every task. */
    public static final TaskFilter ALL = new TaskFilter(Set.of(), null, null, null, DueWindow.ANY, List.of());

    /** The {@code projectId} that selects the tasks that belong to no project. */
    public static final long UNASSIGNED = -1L;

    public TaskFilter {
        statuses = statuses == null ? Set.of() : Set.copyOf(statuses);
        due = due == null ? DueWindow.ANY : due;
        words = words == null ? List.of() : List.copyOf(words);
    }

    /**
     * The filter with a search text instead of its words — see {@link #words()}.
     *
     * @param query the text as typed; {@code null} or blank for no text filter
     * @return the filter
     */
    public static TaskFilter withText(final Set<TaskStatus> statuses, final Long projectId, final Integer priority,
                                      final Long tagId, final DueWindow due, final String query) {
        return new TaskFilter(statuses, projectId, priority, tagId, due, searchWords(query));
    }

    /**
     * The words of a search text: separated by blanks, in lower case, in the order typed, each
     * once.
     *
     * @param query the text as typed
     * @return the words; empty when nothing was typed
     */
    public static List<String> searchWords(final String query) {
        final List<String> words = new ArrayList<>();
        if (query != null) {
            for (final String word : query.strip().toLowerCase(Locale.ROOT).split("\\s+")) {
                if (!word.isEmpty() && !words.contains(word)) {
                    words.add(word);
                }
            }
        }
        return words;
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
        if (words.isEmpty()) {
            return true;
        }
        // the title and the description as one text: a word may sit in either
        final String text = ((task.getTitle() == null ? "" : task.getTitle()) + "\n"
                + (task.getDescription() == null ? "" : task.getDescription())).toLowerCase(Locale.ROOT);
        for (final String word : words) {
            if (!text.contains(word)) {
                return false;
            }
        }
        return true;
    }

    private static boolean ownedBy(final Task task, final Long projectId) {
        final Long owner = task.getParent() == null ? null : task.getParent().getId();
        return projectId == UNASSIGNED ? owner == null : projectId.equals(owner);
    }
}
