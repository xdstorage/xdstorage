package taskmgr.json;

import taskmgr.core.AppException;
import taskmgr.core.Dashboard;
import taskmgr.core.TaskChange;
import taskmgr.core.TaskInput;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The JSON shapes of the application — what {@code --json} prints and what {@code --input}
 * takes. One shape per entity, stable field order, dates in ISO format.
 * <p>
 * A task: {@code id}, {@code title}, {@code description}, {@code status}, {@code priority}
 * (1 is the highest), {@code dueDate}, {@code createdAt}, {@code updatedAt}, {@code project}
 * (an {@code id}/{@code name} summary or {@code null}) and {@code tags} (the full tag objects).
 * A project: {@code id}, {@code name}, {@code description}, {@code createdAt}, {@code tasks}
 * (the task ids). A tag: {@code id}, {@code name}, {@code color}, {@code tasks} (how many tasks
 * carry it).
 */
public final class JsonCodec {

    /**
     * The fields a task input takes, in the order the error message names them. {@code tags} is
     * the creation form of {@code addTags}. {@code null} clears {@code description},
     * {@code dueDate} and {@code project}; for the other fields it means "not set".
     */
    static final List<String> INPUT_FIELDS = List.of("title", "description", "status", "priority",
            "dueDate", "project", "tags", "addTags", "removeTags");

    /** A timestamp of a fixed width: ISO-8601, the seconds always, the fraction in six digits. */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS");

    private JsonCodec() {
    }

    // ---------------------------------------------------------------- output

    public static Map<String, Object> task(final Task task) {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", task.getId());
        json.put("title", task.getTitle());
        json.put("description", task.getDescription());
        json.put("status", task.getStatus());
        json.put("priority", task.getPriority());
        json.put("dueDate", text(task.getDueDate()));
        json.put("createdAt", text(task.getCreatedAt(), DATE_TIME));
        json.put("updatedAt", text(task.getUpdatedAt(), DATE_TIME));
        json.put("project", summary(task.getParent()));
        json.put("tags", tags(task.getTags(), null));
        return json;
    }

    public static List<Object> tasks(final Collection<Task> tasks) {
        final List<Object> list = new ArrayList<>(tasks.size());
        for (final Task task : tasks) {
            list.add(task(task));
        }
        return list;
    }

    private static Map<String, Object> summary(final Project project) {
        if (project == null) {
            return null;
        }
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", project.getId());
        json.put("name", project.getName());
        return json;
    }

    public static Map<String, Object> project(final Project project) {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", project.getId());
        json.put("name", project.getName());
        json.put("description", project.getDescription());
        json.put("createdAt", text(project.getCreatedAt(), DATE_TIME));
        final List<Object> taskIds = new ArrayList<>();
        for (final Task task : project.getTasks()) {
            taskIds.add(task.getId());
        }
        json.put("tasks", taskIds);
        return json;
    }

    public static List<Object> projects(final Collection<Project> projects) {
        final List<Object> list = new ArrayList<>(projects.size());
        for (final Project project : projects) {
            list.add(project(project));
        }
        return list;
    }

    public static Map<String, Object> tag(final Tag tag, final Long usage) {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", tag.getId());
        json.put("name", tag.getName());
        json.put("color", tag.getColor());
        if (usage != null) {
            json.put("tasks", usage);
        }
        return json;
    }

    public static List<Object> tags(final Collection<Tag> tags, final Map<Long, Long> usage) {
        final List<Object> list = new ArrayList<>(tags.size());
        for (final Tag tag : tags) {
            list.add(tag(tag, usage == null ? null : usage.getOrDefault(tag.getId(), 0L)));
        }
        return list;
    }

    public static Map<String, Object> dashboard(final Dashboard dashboard) {
        final Map<String, Object> counts = new LinkedHashMap<>();
        for (final TaskStatus status : TaskStatus.values()) {
            counts.put(status.name(), count(dashboard, status));
        }
        counts.put("ACTIVE", dashboard.active());
        counts.put("TOTAL", dashboard.total());
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("today", text(dashboard.today()));
        json.put("counts", counts);
        json.put("overdue", tasks(dashboard.overdue()));
        json.put("dueToday", tasks(dashboard.dueToday()));
        json.put("upcoming", tasks(dashboard.upcoming()));
        return json;
    }

    private static long count(final Dashboard dashboard, final TaskStatus status) {
        return switch (status) {
            case DRAFT -> dashboard.draft();
            case OPEN -> dashboard.open();
            case WIP -> dashboard.inProgress();
            case DONE -> dashboard.done();
        };
    }

    /** The success envelope: {@code {"ok":true,"command":…,"data":…}}. */
    public static Map<String, Object> success(final String command, final Object data) {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("ok", Boolean.TRUE);
        json.put("command", command);
        json.put("data", data);
        return json;
    }

    /**
     * The failure envelope: {@code {"ok":false,"command":…,"error":{"code":…,"message":…}}} — and,
     * for an index gap, the index, the records it does not reach, and whether the write was retried.
     */
    public static Map<String, Object> failure(final String command, final AppException error) {
        final Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", error.code().name());
        detail.put("message", error.getMessage());
        if (error instanceof final AppException.IndexGap gap) {
            detail.put("index", gap.index());
            detail.put("unreachable", gap.unreachable());
            detail.put("retried", gap.retried());
        }
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put("ok", Boolean.FALSE);
        json.put("command", command);
        json.put("error", detail);
        return json;
    }

    /** A JSON object that keeps the order it was filled in: {@code key, value, key, value, …}. */
    public static Map<String, Object> object(final Object... keysAndValues) {
        final Map<String, Object> json = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            json.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return json;
    }

    private static String text(final Object value) {
        return value == null ? null : value.toString();
    }

    private static String text(final LocalDateTime value, final DateTimeFormatter format) {
        return value == null ? null : format.format(value);
    }

    // ---------------------------------------------------------------- input

    /**
     * Turns a parsed {@code --input} document into task inputs: one object is one task, an array
     * is many. For a change the document is one object — the array a bulk edit takes is
     * {@link #changes}.
     *
     * @param parsed   the parsed JSON document
     * @param creating whether the inputs create tasks ({@code true}) or change one ({@code false} —
     *                 then the document is one object)
     * @param today    the day the relative due dates ({@code today}, {@code +3d}, …) count from
     * @return the inputs, in the order given
     * @throws AppException.Usage when the document is not an object or an array of objects
     */
    public static List<TaskInput> inputs(final Object parsed, final boolean creating, final LocalDate today) {
        if (parsed instanceof Map) {
            return List.of(input(Json.castMap(parsed), creating, today));
        }
        if (!creating) {
            throw new AppException.Usage("an edit takes one JSON object, not " + Json.describe(parsed));
        }
        if (!(parsed instanceof List)) {
            throw new AppException.Usage("the input is " + Json.describe(parsed)
                    + " — expected one JSON object or an array of them");
        }
        final List<?> items = (List<?>) parsed;
        final List<TaskInput> inputs = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            final Object item = items.get(i);
            if (!(item instanceof Map)) {
                throw new AppException.Usage("item " + i + " of the input array is " + Json.describe(item)
                        + ", not an object");
            }
            inputs.add(input(Json.castMap(item), true, today));
        }
        if (inputs.isEmpty()) {
            throw new AppException.Usage("the input array is empty");
        }
        return inputs;
    }

    /**
     * Turns the array a bulk edit takes into the changes: every item names its task by
     * {@code id} and carries the fields of a change — {@code [{"id": 7, "title": "…"}, …]}.
     *
     * @param parsed the parsed JSON array
     * @param today  the day the relative due dates count from
     * @return the changes, in the order given
     * @throws AppException.Usage when the document is not an array of objects, an item has no
     *                            {@code id}, or a field is unknown or has the wrong kind of value
     */
    public static List<TaskChange> changes(final Object parsed, final LocalDate today) {
        if (!(parsed instanceof List)) {
            throw new AppException.Usage("the input is " + Json.describe(parsed) + " — expected an array of objects");
        }
        final List<?> items = (List<?>) parsed;
        if (items.isEmpty()) {
            throw new AppException.Usage("the input array is empty");
        }
        final List<TaskChange> changes = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            final Object item = items.get(i);
            if (!(item instanceof Map)) {
                throw new AppException.Usage("item " + i + " of the input array is " + Json.describe(item)
                        + ", not an object");
            }
            final Map<String, Object> object = Json.castMap(item);
            if (!object.containsKey("id")) {
                throw new AppException.Usage("item " + i + " of the edit array has no id");
            }
            final Map<String, Object> fields = new LinkedHashMap<>(object);
            fields.remove("id");
            changes.add(new TaskChange(itemId(object.get("id"), i), input(fields, false, today)));
        }
        return changes;
    }

    private static long itemId(final Object value, final int item) {
        if (value instanceof Long || value instanceof Integer) {
            return ((Number) value).longValue();
        }
        if (value instanceof String && ((String) value).matches("[0-9]{1,18}")) {
            return Long.parseLong((String) value);
        }
        throw new AppException.Usage("item " + item + " of the edit array: id '" + value
                + "' — expected a whole number as `list` prints it");
    }

    /**
     * Turns one JSON object into a task input; a field that is absent is not set.
     *
     * @param object   the parsed object
     * @param creating whether the input creates a task — only then {@code tags} is allowed (it
     *                 attaches the tags; an edit names {@code addTags})
     * @param today    the day the relative due dates count from
     * @return the input
     * @throws AppException.Usage when a field is unknown or has the wrong kind of value
     */
    public static TaskInput input(final Map<String, Object> object, final boolean creating,
                                  final LocalDate today) {
        final TaskInput input = new TaskInput();
        for (final String field : object.keySet()) {
            if (!INPUT_FIELDS.contains(field)) {
                throw new AppException.Usage("unknown field '" + field + "' in the task input — the fields are: "
                        + String.join(", ", INPUT_FIELDS));
            }
        }
        if (!creating && object.containsKey("tags")) {
            throw new AppException.Usage("field 'tags' gives a new task its tags — an edit takes 'addTags'"
                    + " and 'removeTags'");
        }
        if (object.containsKey("title")) {
            input.setTitle(text(object, "title"));
        }
        if (object.containsKey("description")) {
            // null clears the description, like "" does
            input.setDescription(object.get("description") == null ? "" : text(object, "description"));
        }
        if (object.containsKey("status") && object.get("status") != null) {
            final String name = text(object, "status");
            try {
                input.setStatus(TaskStatus.parse(name));
            } catch (final IllegalArgumentException e) {
                throw new AppException.Usage("field 'status': " + e.getMessage());
            }
        }
        if (object.containsKey("priority") && object.get("priority") != null) {
            input.setPriority(integer(object, "priority"));
        }
        if (object.containsKey("dueDate")) {
            final Object value = object.get("dueDate");
            if (value == null) {
                input.setDueDate(null);
            } else {
                final String name = text(object, "dueDate");
                try {
                    input.setDueDate(TaskInput.parseDueDate(name, today));
                } catch (final IllegalArgumentException e) {
                    throw new AppException.Usage("field 'dueDate': " + e.getMessage());
                }
            }
        }
        if (object.containsKey("project")) {
            final Object value = object.get("project");
            if (value == null) {
                input.setProject(null);
            } else if (value instanceof Number) {
                input.setProject(String.valueOf(integer(object, "project")));
            } else {
                input.setProject(text(object, "project"));
            }
        }
        input.setAddTags(strings(object, "tags"));
        input.setAddTags(strings(object, "addTags"));
        input.setRemoveTags(strings(object, "removeTags"));
        return input;
    }

    private static String text(final Map<String, Object> object, final String field) {
        final Object value = object.get(field);
        if (!(value instanceof String)) {
            throw new AppException.Usage("field '" + field + "' must be a string, got " + Json.describe(value));
        }
        return (String) value;
    }

    private static Integer integer(final Map<String, Object> object, final String field) {
        final Object value = object.get(field);
        if (!(value instanceof Long || value instanceof Integer)) {
            throw new AppException.Usage("field '" + field + "' must be a whole number, got "
                    + Json.describe(value));
        }
        final long number = ((Number) value).longValue();
        if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
            throw new AppException.Usage("field '" + field + "' is out of range: " + number);
        }
        return (int) number;
    }

    private static String[] strings(final Map<String, Object> object, final String field) {
        if (!object.containsKey(field) || object.get(field) == null) {
            return new String[0];
        }
        final Object value = object.get(field);
        if (!(value instanceof List)) {
            throw new AppException.Usage("field '" + field + "' must be an array of strings, got "
                    + Json.describe(value));
        }
        final List<String> names = new ArrayList<>();
        for (final Object item : (List<?>) value) {
            if (!(item instanceof String)) {
                throw new AppException.Usage("field '" + field + "' must hold strings, got "
                        + Json.describe(item));
            }
            names.add((String) item);
        }
        return names.toArray(new String[0]);
    }
}
