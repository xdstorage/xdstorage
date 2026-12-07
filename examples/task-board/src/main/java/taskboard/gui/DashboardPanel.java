package taskboard.gui;

import taskboard.core.Dashboard;
import taskboard.core.TaskManager;
import taskboard.model.Task;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.border.TitledBorder;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.List;

/**
 * The dashboard: the counts by status, and the dated work that is not done — overdue, due today,
 * due in the week ahead. A double-click on a task opens its editor.
 */
final class DashboardPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final TaskManager manager;
    private final Host host;
    private final JLabel summary = new JLabel(" ");
    private final RowTable<Task> overdue = taskTable();
    private final RowTable<Task> dueToday = taskTable();
    private final RowTable<Task> upcoming = taskTable();
    private final JPanel overdueBox = section("Overdue", overdue);
    private final JPanel todayBox = section("Due today", dueToday);
    private final JPanel upcomingBox = section("Due in the week ahead", upcoming);
    /** What the last refresh read — the window's status line reuses it. */
    private Dashboard last;

    DashboardPanel(final TaskManager manager, final Host host) {
        this.manager = manager;
        this.host = host;
        overdue.onDoubleClick(() -> edit(overdue));
        dueToday.onDoubleClick(() -> edit(dueToday));
        upcoming.onDoubleClick(() -> edit(upcoming));

        final JPanel tables = new JPanel(new GridLayout(3, 1, 0, 8));
        tables.add(overdueBox);
        tables.add(todayBox);
        tables.add(upcomingBox);
        setLayout(new BorderLayout(0, 8));
        summary.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        add(summary, BorderLayout.NORTH);
        add(tables, BorderLayout.CENTER);
    }

    private static RowTable<Task> taskTable() {
        return new RowTable<>(new String[] {"ID", "P", "STATUS", "DUE", "TITLE"},
                new boolean[] {true, true, false, false, false},
                task -> String.valueOf(task.getId()),
                task -> String.valueOf(task.getPriority()),
                task -> task.getStatus() == null ? "—" : task.getStatus().name(),
                task -> task.getDueDate() == null ? "—" : task.getDueDate().toString(),
                task -> task.getTitle());
    }

    private static JPanel section(final String title, final RowTable<Task> table) {
        final JPanel section = new JPanel(new BorderLayout());
        section.add(new JScrollPane(table), BorderLayout.CENTER);
        section.setBorder(BorderFactory.createTitledBorder(title));
        return section;
    }

    void refresh() {
        host.guarded("The dashboard could not be read", () -> {
            last = manager.dashboard();
            summary.setText("<html><b>" + last.total() + "</b> tasks: draft " + last.draft() + ", open "
                    + last.open() + ", in progress " + last.inProgress() + ", done " + last.done()
                    + " — not done: <b>" + last.active() + "</b>. Today is " + last.today() + ".</html>");
            count(overdueBox, "Overdue", last.overdue().size());
            count(todayBox, "Due today", last.dueToday().size());
            count(upcomingBox, "Due in the week ahead", last.upcoming().size());
            overdue.setRows(last.overdue());
            dueToday.setRows(last.dueToday());
            upcoming.setRows(last.upcoming());
        });
    }

    private static void count(final JPanel section, final String title, final int number) {
        ((TitledBorder) section.getBorder()).setTitle(title + " (" + number + ")");
    }

    private void edit(final RowTable<Task> table) {
        final Task task = table.selected();
        if (task != null && host.editTask(task)) {
            host.changed();
        }
    }

    Dashboard last() {
        return last;
    }

    /** The overdue tasks of the last refresh. */
    List<Task> overdue() {
        return overdue.rows();
    }

    /** The tasks due today. */
    List<Task> dueToday() {
        return dueToday.rows();
    }

    /** The tasks due in the week ahead. */
    List<Task> upcoming() {
        return upcoming.rows();
    }
}
