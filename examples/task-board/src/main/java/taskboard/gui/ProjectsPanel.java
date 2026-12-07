package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.TaskManager;
import taskboard.model.Project;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;

/**
 * The projects: the table, and new, edit, delete. The storage decides whether a name is good —
 * its refusal goes back into the dialog.
 */
final class ProjectsPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final String[] FIELDS = {"Name", "Description"};

    private final TaskManager manager;
    private final Host host;
    private final RowTable<Project> table = new RowTable<>(
            new String[] {"ID", "NAME", "TASKS", "DESCRIPTION"}, new boolean[] {true, false, true, false},
            project -> String.valueOf(project.getId()),
            project -> project.getName(),
            project -> String.valueOf(project.getTasks().size()),
            project -> project.getDescription() == null ? "—" : project.getDescription());

    ProjectsPanel(final TaskManager manager, final Host host) {
        this.manager = manager;
        this.host = host;
        table.onDoubleClick(this::edit);

        final JButton create = new JButton("New");
        create.addActionListener(event -> create());
        final JButton edit = new JButton("Edit");
        edit.addActionListener(event -> edit());
        final JButton delete = new JButton("Delete");
        delete.addActionListener(event -> delete());

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        actions.add(create);
        actions.add(edit);
        actions.add(delete);

        setLayout(new BorderLayout(0, 6));
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(actions, BorderLayout.SOUTH);
    }

    void refresh() {
        host.guarded("The projects could not be listed", () -> table.setRows(manager.projects()));
    }

    void create() {
        String problem = null;
        while (true) {
            final String[] answer = host.ask("New project", FIELDS, new String[] {"", ""}, problem);
            if (answer == null) {
                return;
            }
            try {
                manager.createProject(answer[0], answer[1]);
                host.changed();
                return;
            } catch (final AppException e) {
                problem = e.getMessage();
            }
        }
    }

    void edit() {
        final Project project = table.selected();
        if (project == null) {
            return;
        }
        String problem = null;
        while (true) {
            final String[] answer = host.ask("Edit project #" + project.getId(), FIELDS,
                    new String[] {project.getName(), project.getDescription() == null ? "" : project.getDescription()},
                    problem);
            if (answer == null) {
                return;
            }
            try {
                manager.updateProject(project.getId(), answer[0], answer[1]);
                host.changed();
                return;
            } catch (final AppException e) {
                problem = e.getMessage();
            }
        }
    }

    void delete() {
        final Project project = table.selected();
        if (project == null) {
            return;
        }
        final int tasks = project.getTasks().size();
        final String question = tasks == 0
                ? "Delete project \"" + project.getName() + "\"? This cannot be undone."
                : "Delete project \"" + project.getName() + "\" and its " + tasks + " task(s)?"
                        + " This cannot be undone — move the tasks first to keep them.";
        if (host.choose("Delete project", question, new String[] {"Cancel", "Delete"}) == 1) {
            host.guarded("The project could not be deleted",
                    () -> manager.deleteProject(project.getId(), tasks > 0));
            host.changed();
        }
    }
    List<Project> rows() {
        return table.rows();
    }

    /** Selects a row, the way a click would. */
    void select(final int index) {
        table.setRowSelectionInterval(index, index);
    }
}
