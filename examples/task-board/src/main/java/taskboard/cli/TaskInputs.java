package taskboard.cli;

import taskboard.core.AppException;
import taskboard.core.BoardGrouping;
import taskboard.core.DueWindow;
import taskboard.core.TaskFilter;
import taskboard.core.TaskInput;
import taskboard.core.TaskSort;
import taskboard.model.Task;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The values a command line carries, turned into what the service takes: numbers, statuses,
 * dates, and the {@link TaskInput} behind {@code add} and {@code edit}.
 */
final class TaskInputs {

    private static final Pattern WHOLE = Pattern.compile("[0-9]+");

    private final LocalDate today;

    TaskInputs(final LocalDate today) {
        this.today = today;
    }

    /** The day the relative dates count from. */
    LocalDate today() {
        return today;
    }

    /** What the options of {@code add} or {@code edit} say; an option not given leaves its field unset. */
    TaskInput fromOptions(final Options options) {
        final TaskInput input = new TaskInput();
        final String project = options.value("project");
        if (project != null) {
            input.setProject(project);
        }
        if (options.isSet("no-project")) {
            input.setProject(null);
        }
        final String status = options.value("status");
        if (status != null) {
            input.setStatus(status(status));
        }
        final String priority = options.value("priority");
        if (priority != null) {
            input.setPriority(priority(priority));
        }
        final String due = options.value("due");
        if (due != null) {
            input.setDueDate(dueDate(due));
        }
        if (options.isSet("no-due")) {
            input.setDueDate(null);
        }
        final String description = options.value("description");
        if (description != null) {
            input.setDescription(description);
        }
        final String title = options.value("title");
        if (title != null) {
            input.setTitle(title);
        }
        for (final String list : options.values("tag")) {
            input.setAddTags(names(list));
        }
        for (final String list : options.values("add-tag")) {
            input.setAddTags(names(list));
        }
        for (final String list : options.values("remove-tag")) {
            input.setRemoveTags(names(list));
        }
        return input;
    }

    private static String[] names(final String list) {
        return TaskInput.splitList(list).toArray(new String[0]);
    }

    /**
     * Copies what the overlay sets onto the base: the options complete a JSON object, they do
     * not erase it.
     *
     * @param base    the input read from JSON
     * @param overlay the input read from the options
     * @return the base
     */
    static TaskInput completed(final TaskInput base, final TaskInput overlay) {
        if (overlay.getTitle() != null) {
            base.setTitle(overlay.getTitle());
        }
        if (overlay.getDescription() != null) {
            base.setDescription(overlay.getDescription());
        }
        if (overlay.getStatus() != null) {
            base.setStatus(overlay.getStatus());
        }
        if (overlay.getPriority() != null) {
            base.setPriority(overlay.getPriority());
        }
        if (overlay.isDueDateSet()) {
            base.setDueDate(overlay.getDueDate());
        }
        if (overlay.isProjectSet()) {
            base.setProject(overlay.getProject());
        }
        for (final String name : overlay.getAddTags()) {
            base.setAddTags(name);
        }
        for (final String name : overlay.getRemoveTags()) {
            base.setRemoveTags(name);
        }
        return base;
    }

    /** The operands as task ids. */
    static List<Long> ids(final Options options) {
        final List<Long> ids = new ArrayList<>();
        for (final String operand : options.operands()) {
            ids.add(id(operand, "task"));
        }
        return ids;
    }

    /** A positive whole number, as {@code list} prints ids. */
    static long id(final String text, final String what) {
        if (text == null || !WHOLE.matcher(text).matches()) {
            throw new AppException.Validation(what + " id '" + text + "' — expected a whole number as `list` prints it");
        }
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException e) {
            throw new AppException.Validation(what + " id '" + text + "' is too large");
        }
    }

    static int priority(final String text) {
        if (!WHOLE.matcher(text.trim()).matches()) {
            throw new AppException.Validation("priority '" + text + "' — expected a whole number "
                    + Task.MIN_PRIORITY + ".." + Task.MAX_PRIORITY + " (1 is the highest)");
        }
        final int priority = Integer.parseInt(text.trim());
        if (priority < Task.MIN_PRIORITY || priority > Task.MAX_PRIORITY) {
            throw new AppException.Validation("priority " + priority + " is out of range "
                    + Task.MIN_PRIORITY + ".." + Task.MAX_PRIORITY + " (1 is the highest)");
        }
        return priority;
    }

    static TaskStatus status(final String text) {
        try {
            return TaskStatus.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    LocalDate dueDate(final String text) {
        try {
            return TaskInput.parseDueDate(text, today);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    static DueWindow dueWindow(final String text) {
        try {
            return DueWindow.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    static TaskSort sort(final String text) {
        try {
            return TaskSort.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    /** The value of {@code --kind}: a link kind, by name or alias. */
    static TaskLinkKind kind(final String text) {
        try {
            return TaskLinkKind.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    /** The value of {@code --by}: what makes a line of the board. */
    static BoardGrouping grouping(final String text) {
        try {
            return BoardGrouping.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Validation(e.getMessage());
        }
    }

    /** The value of {@code --limit}: a positive whole number. */
    static int limit(final String text) {
        if (!WHOLE.matcher(text.trim()).matches() || Integer.parseInt(text.trim()) < 1) {
            throw new AppException.Validation("--limit '" + text + "' — expected a positive whole number");
        }
        return Integer.parseInt(text.trim());
    }

    /** The filter the options of {@code list} describe. */
    TaskFilter filter(final Options options, final Long project, final Long tag) {
        return filter(options, project, tag, options.value("query"));
    }

    /** The same with the search text given explicitly — null when the query grammar owns the words. */
    TaskFilter filter(final Options options, final Long project, final Long tag, final String query) {
        final Set<TaskStatus> statuses = new LinkedHashSet<>();
        if (options.isSet("open")) {
            statuses.addAll(TaskStatus.active());
        }
        for (final String list : options.values("status")) {
            for (final String name : TaskInput.splitList(list)) {
                statuses.add(status(name));
            }
        }
        final Integer priority = options.value("priority") == null ? null : priority(options.value("priority"));
        final DueWindow due = options.value("due") == null ? DueWindow.ANY : dueWindow(options.value("due"));
        return new TaskFilter(statuses, project, priority, tag, due, query);
    }
}
