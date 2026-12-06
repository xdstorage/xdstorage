package taskmgr.cli;

import taskmgr.core.Dashboard;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;

import java.io.PrintWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What the commands print when {@code --json} is not given: aligned tables and short lines, a
 * dash for what is missing.
 */
final class TextOutput {

    private static final int PROJECT_WIDTH = 16;
    private static final int TAGS_WIDTH = 18;
    private static final int TITLE_WIDTH = 44;
    private static final int TEXT_WIDTH = 48;

    private static final String[] TASK_COLUMNS = {"ID", "P", "STATUS", "DUE", "PROJECT", "TAGS", "TITLE"};
    private static final boolean[] FIRST_TWO_RIGHT = {true, true, false, false, false, false, false};
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private TextOutput() {
    }

    /** {@code #7 "Write the release notes"} */
    static String taskLine(final Task task) {
        return "#" + task.getId() + " \"" + task.getTitle() + "\"";
    }

    static String projectLine(final Project project) {
        return "#" + project.getId() + " \"" + project.getName() + "\"";
    }

    static String tagLine(final Tag tag) {
        return "#" + tag.getId() + " \"" + tag.getName() + "\"";
    }

    /** {@code 2026-12-08}, followed by how far it is. */
    static String dueText(final LocalDate due, final LocalDate today) {
        if (due == null) {
            return Tables.NONE;
        }
        final long days = ChronoUnit.DAYS.between(today, due);
        final String distance = days < 0 ? count(-days, "day") + " overdue"
                : days == 0 ? "today" : "in " + count(days, "day");
        return due + " (" + distance + ")";
    }

    static String stamp(final LocalDateTime time) {
        return time == null ? Tables.NONE : STAMP.format(time);
    }

    private static String count(final long number, final String thing) {
        return number + " " + thing + (number == 1 ? "" : "s");
    }

    /**
     * The list of tasks: a count line, then the table — or that there are none. A page cut by
     * {@code --limit} says so: how many are shown of how many the filters select.
     *
     * @param total how many tasks the filters select
     */
    static void taskList(final PrintWriter out, final List<Task> tasks, final int total) {
        if (tasks.isEmpty()) {
            out.println("No tasks.");
            return;
        }
        out.println("Tasks: " + tasks.size());
        taskTable(out, tasks);
        if (tasks.size() < total) {
            out.println("Showing " + tasks.size() + " of " + total + " — use --limit to see more.");
        }
    }

    /**
     * The task table's columns, each as wide as it ever needs to be: with the same floor under
     * every call, the header is one line whether a list, a page of it or a section of the
     * dashboard prints the table.
     */
    private static final int[] TASK_WIDTHS = {6, 1, 6, 10, PROJECT_WIDTH, TAGS_WIDTH, TITLE_WIDTH};

    /** The table of tasks, or {@code (none)}. */
    static void taskTable(final PrintWriter out, final List<Task> tasks) {
        if (tasks.isEmpty()) {
            out.println("(none)");
            return;
        }
        final List<String[]> rows = new ArrayList<>(tasks.size());
        for (final Task task : tasks) {
            rows.add(new String[] {
                String.valueOf(task.getId()),
                String.valueOf(task.getPriority()),
                Tables.cell(task.getStatus() == null ? null : task.getStatus().name()),
                Tables.cell(task.getDueDate() == null ? null : task.getDueDate().toString()),
                Tables.clipped(Tables.cell(projectName(task)), PROJECT_WIDTH),
                Tables.clipped(Tables.cell(tagNames(task)), TAGS_WIDTH),
                Tables.clipped(Tables.cell(task.getTitle()), TITLE_WIDTH)});
        }
        Tables.table(out, TASK_COLUMNS, FIRST_TWO_RIGHT, rows, TASK_WIDTHS);
    }

    private static String projectName(final Task task) {
        return task.getParent() == null ? null : task.getParent().getName();
    }

    private static String tagNames(final Task task) {
        final List<String> names = new ArrayList<>();
        for (final Tag tag : task.getTags()) {
            names.add(tag.getName());
        }
        return String.join(", ", names);
    }

    /** One task in full. */
    static void taskDetails(final PrintWriter out, final Task task, final LocalDate today) {
        out.println("#" + task.getId() + "  " + task.getTitle());
        field(out, "Status", Tables.cell(task.getStatus() == null ? null : task.getStatus().name()));
        field(out, "Priority", task.getPriority() + " (1 is the highest)");
        field(out, "Due", dueText(task.getDueDate(), today));
        field(out, "Project", task.getParent() == null ? Tables.NONE
                : task.getParent().getName() + " (#" + task.getParent().getId() + ")");
        field(out, "Tags", tagNames(task).isEmpty() ? Tables.NONE : tagNames(task));
        field(out, "Created", stamp(task.getCreatedAt()));
        field(out, "Updated", stamp(task.getUpdatedAt()));
        out.println("  Description:");
        final String description = task.getDescription();
        if (description == null || description.isBlank()) {
            out.println("    " + Tables.NONE);
        } else {
            for (final String line : description.split("\\R")) {
                out.println("    " + line);
            }
        }
    }

    /** "Description:" is the widest name: the values start after it on every line. */
    private static void field(final PrintWriter out, final String name, final String value) {
        out.println("  " + Tables.padded(name + ":", 13, false) + value);
    }

    static void projects(final PrintWriter out, final List<Project> projects) {
        if (projects.isEmpty()) {
            out.println("No projects.");
            return;
        }
        final List<String[]> rows = new ArrayList<>(projects.size());
        for (final Project project : projects) {
            rows.add(new String[] {
                String.valueOf(project.getId()),
                String.valueOf(project.getTasks().size()),
                Tables.cell(project.getName()),
                Tables.clipped(Tables.cell(project.getDescription()), TEXT_WIDTH)});
        }
        Tables.table(out, new String[] {"ID", "TASKS", "NAME", "DESCRIPTION"},
                new boolean[] {true, true, false, false}, rows);
    }

    static void tags(final PrintWriter out, final List<Tag> tags, final Map<Long, Long> usage) {
        if (tags.isEmpty()) {
            out.println("No tags.");
            return;
        }
        final List<String[]> rows = new ArrayList<>(tags.size());
        for (final Tag tag : tags) {
            rows.add(new String[] {
                String.valueOf(tag.getId()),
                String.valueOf(usage.getOrDefault(tag.getId(), 0L)),
                Tables.cell(tag.getName()),
                Tables.cell(tag.getColor())});
        }
        Tables.table(out, new String[] {"ID", "TASKS", "NAME", "COLOR"},
                new boolean[] {true, true, false, false}, rows);
    }

    static void dashboard(final PrintWriter out, final Dashboard dashboard) {
        out.println("Tasks: " + dashboard.total() + " — draft " + dashboard.draft() + ", open " + dashboard.open()
                + ", in progress " + dashboard.inProgress() + ", done " + dashboard.done()
                + ". Not done: " + dashboard.active() + ".");
        section(out, "Overdue", dashboard.overdue());
        section(out, "Due today", dashboard.dueToday());
        section(out, "Due in the week ahead", dashboard.upcoming());
    }

    private static void section(final PrintWriter out, final String title, final List<Task> tasks) {
        out.println();
        out.println(title + " (" + tasks.size() + ")");
        taskTable(out, tasks);
    }

    /** An inspection: the verdict, the counts per class, the parity, the findings. */
    static void inspection(final PrintWriter out, final Map<String, Object> inspection) {
        out.println("Folder:  " + inspection.get("folder"));
        out.println("Verdict: " + inspection.get("verdict"));
        if (inspection.get("formatVersion") != null) {
            out.println("Format:  " + inspection.get("formatVersion"));
        }
        final List<String[]> rows = new ArrayList<>();
        for (final Object row : (List<?>) inspection.getOrDefault("classes", List.of())) {
            final Map<?, ?> counts = (Map<?, ?>) row;
            rows.add(new String[] {
                    String.valueOf(counts.get("class")),
                    String.valueOf(counts.get("records")),
                    String.valueOf(counts.get("indexEntries")),
                    String.valueOf(counts.get("journalRecords")),
                    String.valueOf(counts.get("estimatedRecords"))});
        }
        out.println();
        if (rows.isEmpty()) {
            out.println("The folder holds no records.");
        } else {
            Tables.table(out, new String[] {"CLASS", "RECORDS", "INDEX ENTRIES", "IN JOURNALS", "ESTIMATED"},
                    new boolean[] {false, true, true, true, true}, rows);
        }
        out.println();
        out.println("Parity:  " + parityText((Map<?, ?>) inspection.get("parity")));
        out.println();
        final List<?> findings = (List<?>) inspection.getOrDefault("findings", List.of());
        if (findings.isEmpty()) {
            out.println("Findings: none");
        } else {
            out.println("Findings (" + findings.size() + "):");
            for (final Object finding : findings) {
                out.println("  - " + finding);
            }
            out.println("`task-manager recipe` lists the recovery steps.");
        }
    }

    /** The application's layer of the inspection — the records against what was built from them. */
    private static String parityText(final Map<?, ?> parity) {
        if (!Boolean.TRUE.equals(parity.get("checked"))) {
            return "not checked — " + parity.get("reason");
        }
        final Object found = parity.get("findings");
        final List<?> findings = found == null ? List.of() : (List<?>) found;
        if (!findings.isEmpty()) {
            return "the structures built from the records do not agree with them — " + findings.size()
                    + " finding" + (findings.size() == 1 ? "" : "s") + " below";
        }
        final Map<?, ?> tasks = (Map<?, ?>) parity.get("tasks");
        final Map<?, ?> projects = (Map<?, ?>) parity.get("projects");
        final Map<?, ?> tags = (Map<?, ?>) parity.get("tags");
        return "tasks " + tasks.get("records") + " — the status index agrees; projects " + projects.get("records")
                + " — the relation agrees; tags " + tags.get("records") + " — every name resolves.";
    }

    /** The recovery steps, numbered — or that there are none. */
    static void recipe(final PrintWriter out, final List<String> steps) {
        if (steps.isEmpty()) {
            out.println("The folder needs no recovery.");
            return;
        }
        for (int i = 0; i < steps.size(); i++) {
            out.println(Tables.padded(String.valueOf(i + 1) + ".", 3, true) + " " + steps.get(i));
        }
    }
}
