package taskboard.cli;

import taskboard.core.Board;
import taskboard.core.BoardLine;
import taskboard.core.Dashboard;
import taskboard.core.TaskLinkView;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskLink;
import taskboard.model.TaskLinkKind;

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

    /** The list of tasks: a count line, then the table — or that there are none. */
    static void taskList(final PrintWriter out, final List<Task> tasks) {
        if (tasks.isEmpty()) {
            out.println("No tasks.");
            return;
        }
        out.println("Tasks: " + tasks.size());
        taskTable(out, tasks);
    }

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
        Tables.table(out, TASK_COLUMNS, FIRST_TWO_RIGHT, rows);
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
        field(out, "Links", linkText(task));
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

    /** {@code blocks #12, relates to #15} — what the task's links say — or a dash. */
    static String linkText(final Task task) {
        final List<String> parts = new ArrayList<>();
        for (final TaskLink link : task.getLinks()) {
            parts.add(link.getKind() == TaskLinkKind.RELATES
                    ? "relates to #" + link.getTaskId()
                    : "blocks #" + link.getTaskId());
        }
        return parts.isEmpty() ? Tables.NONE : String.join(", ", parts);
    }

    /** The links between tasks: from, to, what the link means. */
    static void links(final PrintWriter out, final List<TaskLinkView> links) {
        if (links.isEmpty()) {
            out.println("No links.");
            return;
        }
        final List<String[]> rows = new ArrayList<>(links.size());
        for (final TaskLinkView link : links) {
            rows.add(new String[] {
                String.valueOf(link.from()),
                String.valueOf(link.to()),
                Tables.cell(link.kind() == null ? null : link.kind().word())});
        }
        Tables.table(out, new String[] {"FROM", "TO", "KIND"}, new boolean[] {true, true, false}, rows);
    }

    /**
     * The board as text: one block per line, the tasks of a line by due date, each with what it
     * links to — then the links.
     */
    static void board(final PrintWriter out, final Board board) {
        out.println("Board: " + board.shown().size() + " task(s) lined up by " + board.by().word()
                + ", " + board.links().size() + " link(s) between them.");
        for (final BoardLine line : board.lines()) {
            out.println();
            out.println(line.key() + "  " + line.title() + " (" + line.tasks().size() + ")");
            if (line.tasks().isEmpty()) {
                out.println("  " + Tables.NONE);
                continue;
            }
            for (final Task task : line.tasks()) {
                out.println("  " + Tables.padded("#" + task.getId(), 6, false)
                        + Tables.padded(Tables.cell(task.getStatus() == null ? null : task.getStatus().name()), 11,
                        false)
                        + Tables.padded(Tables.cell(task.getDueDate() == null ? null : task.getDueDate().toString()),
                        12, false)
                        + Tables.padded(Tables.clipped(Tables.cell(task.getTitle()), TITLE_WIDTH), TITLE_WIDTH, false)
                        + marks(board, task));
            }
        }
        if (!board.links().isEmpty()) {
            out.println();
            out.println("Links:");
            for (final TaskLinkView link : board.links()) {
                out.println("  " + link);
            }
        }
    }

    /** What stands behind a task on the board: the tasks it points at, the links pointing at it, whether it waits. */
    private static String marks(final Board board, final Task task) {
        final List<String> marks = new ArrayList<>();
        final List<TaskLinkView> outgoing = board.outgoing(task.getId());
        if (!outgoing.isEmpty()) {
            final List<String> targets = new ArrayList<>();
            for (final TaskLinkView link : outgoing) {
                targets.add("#" + link.to());
            }
            marks.add("→ " + String.join(", ", targets));
        }
        final int incoming = board.incoming(task.getId()).size();
        if (incoming > 0) {
            marks.add("← " + incoming);
        }
        if (board.isBlocked(task.getId())) {
            marks.add("blocked");
        }
        return marks.isEmpty() ? "" : "   " + String.join("  ", marks);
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

    /** An inspection: the verdict, the counts per class, the findings. */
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
        final List<?> findings = (List<?>) inspection.getOrDefault("findings", List.of());
        if (findings.isEmpty()) {
            out.println("Findings: none");
        } else {
            out.println("Findings (" + findings.size() + "):");
            for (final Object finding : findings) {
                out.println("  - " + finding);
            }
            out.println("`task-board recipe` lists the recovery steps.");
        }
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
