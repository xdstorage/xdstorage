package taskboard.query;

import taskboard.model.Project;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The GitHub-Issues-style search query over tasks, parsed into a filter spec and applied
 * as a predicate: one grammar everywhere — the GUI search bar and the CLI `list --query`.
 *
 * <p>The grammar (the AND of all the tokens; the minus prefix = the exclusion):
 * <pre>
 *   is:open | is:done          — the status bucket (open = not DONE)
 *   status:NAME                — the exact status (draft/open/wip/done, case-insensitive)
 *   -status:NAME               — exclude the exact status
 *   label:NAME                 — the tag required
 *   -label:NAME                — the tag excluded
 *   project:NAME               — the parent project by name
 *   priority:N                 — the exact priority (1..5)
 *   bare words / "quoted text" — ALL must occur (any case) in the title or the description
 * </pre>
 * The empty query = match-all. The unknown key = an {@link IllegalArgumentException}
 * naming the valid keys. The values may be quoted to carry spaces.
 */
public final class TaskQuery {

    private final Set<TaskStatus> statusesIn = EnumSet.noneOf(TaskStatus.class);
    private final Set<TaskStatus> statusesOut = EnumSet.noneOf(TaskStatus.class);
    private final Set<String> labelsIn = new LinkedHashSet<>();
    private final Set<String> labelsOut = new LinkedHashSet<>();
    private String projectName;
    private Integer priority;
    private final List<String> wordsIn = new ArrayList<>();
    private final List<String> wordsOut = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    private TaskQuery() {
    }

    // ── the grammar ────────────────────────────────────────────────────────────

    /** The valid keys, for the error messages and the UI hints. */
    public static final String KEYS =
            "is, status, label, project, priority (the bare words = the text search; '-' = exclude)";

    /** Parses the query text; the empty/null = match-all. Throws on the bad tokens. */
    public static TaskQuery parse(final String query) {
        final TaskQuery q = new TaskQuery();
        if (query == null || query.isBlank()) {
            return q;
        }
        for (final String raw : tokenize(query)) {
            final String token = raw.trim();
            if (token.isEmpty()) {
                continue;
            }
            final String key = token.startsWith("-") ? token.substring(1) : token;
            final int colon = key.indexOf(':');
            if (colon < 0) {
                if (token.startsWith("-")) {
                    q.wordsOut.add(key.toLowerCase());
                } else {
                    q.wordsIn.add(token.toLowerCase());
                }
                continue;
            }
            final String name = key.substring(0, colon).toLowerCase();
            String value = key.substring(colon + 1);
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            switch (name) {
                case "is" -> {
                    if (!value.equals("open") && !value.equals("done")) {
                        q.errors.add("is: expects open|done, got '" + value + "'");
                    } else if (value.equals("done")) {
                        q.statusesIn.add(TaskStatus.DONE);
                    } else {
                        q.statusesOut.add(TaskStatus.DONE);
                    }
                }
                case "state", "status" -> {
                    final TaskStatus st = TaskStatus.parse(value);
                    if (st == null) {
                        q.errors.add("status: expects draft|open|wip|done, got '" + value + "'");
                    } else if (token.startsWith("-")) {
                        q.statusesOut.add(st);
                    } else {
                        q.statusesIn.add(st);
                    }
                }
                case "label" -> {
                    if (token.startsWith("-")) {
                        q.labelsOut.add(value.toLowerCase());
                    } else {
                        q.labelsIn.add(value.toLowerCase());
                    }
                }
                case "project" -> q.projectName = value;
                case "priority" -> {
                    try {
                        final int p = Integer.parseInt(value);
                        if (p < Task.MIN_PRIORITY || p > Task.MAX_PRIORITY) {
                            q.errors.add("priority: expects " + Task.MIN_PRIORITY + ".."
                                    + Task.MAX_PRIORITY + ", got " + p);
                        } else {
                            q.priority = p;
                        }
                    } catch (final NumberFormatException e) {
                        q.errors.add("priority: expects a number 1..5, got '" + value + "'");
                    }
                }
                default -> q.errors.add("unknown query key '" + name + "' — valid keys: " + KEYS);
            }
        }
        if (!q.errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", q.errors));
        }
        return q;
    }

    /** The whitespace tokenizer: the double quotes group the spaces into one token. */
    private static List<String> tokenize(final String query) {
        final List<String> tokens = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < query.length(); i++) {
            final char c = query.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                current.append(c);
            } else if (Character.isWhitespace(c) && !quoted) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    // the read views (the tests/tools mirror of the parsed spec)
    Set<TaskStatus> statusesIn() {
        return Collections.unmodifiableSet(statusesIn);
    }

    Set<TaskStatus> statusesOut() {
        return Collections.unmodifiableSet(statusesOut);
    }

    Set<String> labelsIn() {
        return Collections.unmodifiableSet(labelsIn);
    }

    Set<String> labelsOut() {
        return Collections.unmodifiableSet(labelsOut);
    }

    List<String> wordsIn() {
        return Collections.unmodifiableList(wordsIn);
    }

    List<String> wordsOut() {
        return Collections.unmodifiableList(wordsOut);
    }

    String projectName() {
        return projectName;
    }

    Integer priority() {
        return priority;
    }

    List<String> errorsView() {
        return Collections.unmodifiableList(errors);
    }

    // ── the application ────────────────────────────────────────────────────────

    /** The AND of all the parsed tokens, over one task. */
    public boolean matches(final Task task) {
        if (!statusesIn.isEmpty() && !statusesIn.contains(task.getStatus())) {
            return false;
        }
        if (!statusesOut.isEmpty() && statusesOut.contains(task.getStatus())) {
            return false;
        }
        final List<String> taskTags = task.getTagNames() == null ? List.of()
                : task.getTagNames().stream().map(String::toLowerCase).toList();
        for (final String required : labelsIn) {
            if (!taskTags.contains(required)) {
                return false;
            }
        }
        for (final String excluded : labelsOut) {
            if (taskTags.contains(excluded)) {
                return false;
            }
        }
        final Project parent = task.getParent();
        final String taskProject = parent == null ? "" : parent.getName().toLowerCase();
        if (projectName != null && !taskProject.equals(projectName.toLowerCase())) {
            return false;
        }
        if (priority != null && task.getPriority() != priority) {
            return false;
        }
        final String haystack = (nz(task.getTitle()) + "\n" + nz(task.getDescription())).toLowerCase();
        for (final String word : wordsIn) {
            if (!haystack.contains(word.toLowerCase())) {
                return false;
            }
        }
        for (final String word : wordsOut) {
            if (haystack.contains(word.toLowerCase())) {
                return false;
            }
        }
        return true;
    }

    /** The tasks of the list that match this query, preserving the list's order. */
    public List<Task> filter(final List<Task> tasks) {
        final List<Task> out = new ArrayList<>();
        for (final Task task : tasks) {
            if (matches(task)) {
                out.add(task);
            }
        }
        return out;
    }

    /** True when nothing is constrained — the query matches everything. */
    public boolean isMatchAll() {
        return statusesIn.isEmpty() && statusesOut.isEmpty() && labelsIn.isEmpty()
                && labelsOut.isEmpty() && projectName == null && priority == null
                && wordsIn.isEmpty() && wordsOut.isEmpty();
    }

    /** The one-line human render, for the UI bars and the logs. */
    public String describe() {
        final StringBuilder sb = new StringBuilder();
        append(sb, "is:", statusesIn.stream().map(Enum::name).toList());
        append(sb, "-status:", statusesOut.stream().map(Enum::name).toList());
        append(sb, "label:", List.copyOf(labelsIn));
        append(sb, "-label:", List.copyOf(labelsOut));
        if (projectName != null) {
            append(sb, "project:", List.of(projectName));
        }
        if (priority != null) {
            append(sb, "priority:", List.of(String.valueOf(priority)));
        }
        append(sb, "text:", wordsIn);
        append(sb, "-text:", wordsOut);
        return sb.isEmpty() ? "(match all)" : sb.toString().trim();
    }

    private static void append(final StringBuilder sb, final String prefix, final List<String> values) {
        for (final String v : values) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(prefix).append(v);
        }
    }

    private static String nz(final String s) {
        return s == null ? "" : s;
    }

}
