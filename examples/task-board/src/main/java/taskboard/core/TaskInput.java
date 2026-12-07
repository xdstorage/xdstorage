package taskboard.core;

import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What to create, or what to change, on a task — the one input shape behind the command options
 * and the JSON input.
 * <p>
 * A field that was never set is {@code null} and means "leave as is" (for a new task: the
 * default). The nullable fields are cleared explicitly: {@link #setDescription(String)} with a
 * blank text, {@link #setDueDate(LocalDate) setDueDate(null)}, {@link #setProject(String)
 * setProject(null)}. Tags are changed by name: {@code addTags} are attached (created when no tag
 * has the name yet), {@code removeTags} are detached.
 */
public final class TaskInput {

    private String title;
    private String description;
    private TaskStatus status;
    private Integer priority;
    private LocalDate dueDate;
    private boolean dueDateSet;
    private String project;
    private boolean projectSet;
    private final Set<String> addTags = new LinkedHashSet<>();
    private final Set<String> removeTags = new LinkedHashSet<>();

    public String getTitle() {
        return title;
    }

    public TaskInput setTitle(final String title) {
        this.title = title;
        return this;
    }

    public String getDescription() {
        return description;
    }

    public TaskInput setDescription(final String description) {
        this.description = description;
        return this;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public TaskInput setStatus(final TaskStatus status) {
        this.status = status;
        return this;
    }

    public Integer getPriority() {
        return priority;
    }

    public TaskInput setPriority(final Integer priority) {
        this.priority = priority;
        return this;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public boolean isDueDateSet() {
        return dueDateSet;
    }

    public TaskInput setDueDate(final LocalDate dueDate) {
        this.dueDate = dueDate;
        this.dueDateSet = true;
        return this;
    }

    /** The project as the user named it — an id or a name; {@code null} (once set) detaches. */
    public String getProject() {
        return project;
    }

    public boolean isProjectSet() {
        return projectSet;
    }

    public TaskInput setProject(final String project) {
        this.project = project;
        this.projectSet = true;
        return this;
    }

    public Set<String> getAddTags() {
        return addTags;
    }

    public Set<String> getRemoveTags() {
        return removeTags;
    }

    /** Attaches these tags (by name, trimmed; blanks ignored) — adds to what was given before. */
    public TaskInput setAddTags(final String... names) {
        addNames(addTags, names);
        return this;
    }

    /** Detaches these tags (by name, trimmed; blanks ignored) — adds to what was given before. */
    public TaskInput setRemoveTags(final String... names) {
        addNames(removeTags, names);
        return this;
    }

    private static void addNames(final Set<String> target, final String... names) {
        if (names != null) {
            for (final String name : names) {
                if (name != null && !name.isBlank()) {
                    target.add(name.trim());
                }
            }
        }
    }

    /** Tells whether anything would change — an edit that changes nothing is a usage error. */
    public boolean hasAnyChange() {
        return title != null || description != null || status != null || priority != null || dueDateSet
                || projectSet || !addTags.isEmpty() || !removeTags.isEmpty();
    }

    /**
     * Parses a due date as given on the command line or in JSON: {@code YYYY-MM-DD}, or one of
     * {@code today}, {@code tomorrow}, {@code +N} / {@code +Nd} (days), {@code +Nw} (weeks),
     * {@code +Nm} (months) counted from {@code today}.
     *
     * @param text the text to parse; {@code none} answers {@code null} (no due date)
     * @param today the day the relative forms count from
     * @return the date, or {@code null} for {@code none}
     * @throws IllegalArgumentException when the text is neither a date nor a relative form
     */
    public static LocalDate parseDueDate(final String text, final LocalDate today) {
        final String value = text.trim();
        final String lower = value.toLowerCase(java.util.Locale.ROOT);
        switch (lower) {
            case "none":
            case "no-date":
                return null;
            case "today":
                return today;
            case "tomorrow":
                return today.plusDays(1);
            default:
                break;
        }
        if (lower.startsWith("+")) {
            final String body = lower.substring(1);
            final String digits = body.endsWith("d") || body.endsWith("w") || body.endsWith("m")
                    ? body.substring(0, body.length() - 1)
                    : body;
            final long amount;
            try {
                amount = Long.parseLong(digits);
            } catch (final NumberFormatException e) {
                throw new IllegalArgumentException("relative due date '" + text
                        + "' — expected +N, +Nd, +Nw or +Nm");
            }
            if (amount < 0) {
                throw new IllegalArgumentException("relative due date '" + text + "' cannot be negative");
            }
            if (body.endsWith("w")) {
                return today.plusWeeks(amount);
            }
            if (body.endsWith("m")) {
                return today.plusMonths(amount);
            }
            return today.plusDays(amount);
        }
        try {
            return LocalDate.parse(value);
        } catch (final DateTimeParseException e) {
            throw new IllegalArgumentException("due date '" + text
                    + "' — expected YYYY-MM-DD, today, tomorrow, +N[d|w|m] or none");
        }
    }

    /**
     * Splits a comma-separated list, trimming and dropping blanks.
     *
     * @param text the list as typed, for example {@code "bug, docs"}
     * @return the items in order, without duplicates
     */
    public static List<String> splitList(final String text) {
        final Set<String> items = new LinkedHashSet<>();
        for (final String item : text.split(",")) {
            final String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return new ArrayList<>(items);
    }

    /** Checks that the input makes a whole task (the defaults fill the rest); validates only. */
    static void validateForNewTask(final TaskInput input) {
        if (input == null) {
            throw new AppException.Usage("a task input is required");
        }
        if (input.title == null || input.title.isBlank()) {
            throw new AppException.Validation("a task needs a title");
        }
        checkPriority(input.priority);
        checkTagNames(input.addTags);
    }

    /** Checks the values of a change; a field that is not set is not looked at. */
    static void validateForChange(final TaskInput input) {
        if (input == null) {
            throw new AppException.Usage("a task input is required");
        }
        if (input.title != null && input.title.isBlank()) {
            throw new AppException.Validation("a task needs a title — a rename takes a non-blank one");
        }
        checkPriority(input.priority);
        checkTagNames(input.addTags);
        checkTagNames(input.removeTags);
    }

    static void checkPriority(final Integer priority) {
        if (priority != null && (priority < Task.MIN_PRIORITY || priority > Task.MAX_PRIORITY)) {
            throw new AppException.Validation("priority " + priority + " is out of range "
                    + Task.MIN_PRIORITY + ".." + Task.MAX_PRIORITY + " (1 is the highest)");
        }
    }

    static void checkTagNames(final Iterable<String> names) {
        for (final String name : names) {
            if (name.isBlank()) {
                throw new AppException.Validation("a tag needs a name");
            }
        }
    }
}
