package taskboard.gui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taskboard.core.AppException;
import taskboard.core.TaskInput;
import taskboard.core.TaskManager;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.util.List;

/**
 * The task editor: a modal dialog around a {@link TaskForm}. Save writes through the storage at
 * once; a refusal — an empty title, a bad date, a rule of the storage — is shown inside the
 * dialog, which stays open with what was typed.
 */
final class TaskDialog extends JDialog {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = LoggerFactory.getLogger(TaskDialog.class);

    private final TaskManager manager;
    private final Task task;
    private final TaskForm form;
    private boolean saved;

    private TaskDialog(final Window owner, final TaskManager manager, final Task task,
                       final List<Project> projects, final List<Tag> tags) {
        super(owner, task == null ? "New task" : "Edit task #" + task.getId(),
                ModalityType.APPLICATION_MODAL);
        this.manager = manager;
        this.task = task;
        this.form = new TaskForm(projects, tags);
        this.form.show(task);

        final JButton save = new JButton("Save");
        save.addActionListener(event -> save());
        final JButton cancel = new JButton("Cancel");
        cancel.addActionListener(event -> dispose());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(save);

        setLayout(new BorderLayout(8, 8));
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        getRootPane().setDefaultButton(save);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    private void save() {
        if (TaskDialog.save(form, manager, task, LocalDate.now()) == Outcome.SAVED) {
            saved = true;
            dispose();
        }
    }

    /** What a click on Save led to: the dialog closes on {@code SAVED}, stays open on {@code REFUSED}. */
    enum Outcome {
        SAVED, REFUSED
    }

    /**
     * Writes what the form shows: a validation and the storage's refusal are reported inside the
     * form, which keeps what was typed.
     *
     * @param form    the form
     * @param manager the storage
     * @param task    the task being edited, or {@code null} for a new one
     * @param today   the day a relative due date counts from
     * @return the outcome
     */
    static Outcome save(final TaskForm form, final TaskManager manager, final Task task, final LocalDate today) {
        final TaskInput input;
        try {
            input = form.input(task == null, today);
        } catch (final AppException e) {
            form.problem(e.getMessage());
            return Outcome.REFUSED;
        }
        try {
            if (task == null) {
                manager.createTask(input);
            } else {
                manager.updateTask(task.getId(), input);
            }
        } catch (final AppException e) {
            form.problem(e.getMessage());
            return Outcome.REFUSED;
        } catch (final RuntimeException e) {
            LOG.error("the task could not be saved", e);
            form.problem("internal error — " + e);
            return Outcome.REFUSED;
        }
        return Outcome.SAVED;
    }

    /**
     * Opens the editor and returns when it closes.
     *
     * @param owner   the window
     * @param manager the storage
     * @param task    the task to edit, or {@code null} for a new one
     * @return whether something was saved
     * @throws AppException when the projects and the tags cannot be read
     */
    static boolean show(final Window owner, final TaskManager manager, final Task task) {
        final List<Project> projects = manager.projects();
        final List<Tag> tags = manager.tags();
        final TaskDialog dialog = new TaskDialog(owner, manager, task, projects, tags);
        dialog.setVisible(true);
        return dialog.saved;
    }
}
