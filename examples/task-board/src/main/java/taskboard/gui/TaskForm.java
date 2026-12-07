package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.TaskInput;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.Color;
import java.awt.GridBagConstraints;
import java.awt.GridLayout;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fields of a task: title, status, priority, due date, project, tags, description — and the
 * translation between them and a {@link TaskInput}. A pane, not a dialog: the dialog around it is
 * {@link TaskDialog}; this part builds and tests without a screen.
 */
final class TaskForm extends JPanel {

    private static final long serialVersionUID = 1L;

    /** An entry of the project list; {@code id} is {@code null} for "no project". */
    private record ProjectChoice(String label, Long id) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final JTextField title = new JTextField(36);
    private final JTextArea description = new JTextArea(5, 44);
    private final JComboBox<TaskStatus> status = new JComboBox<>(TaskStatus.values());
    private final JComboBox<Integer> priority = new JComboBox<>(new Integer[] {1, 2, 3, 4, 5});
    private final JTextField due = new JTextField(12);
    private final JComboBox<ProjectChoice> project = new JComboBox<>();
    /** The tags grid: {@link #TAGS_PER_ROW} checkboxes per row, not one endless line. */
    private final JPanel tagChecks = new JPanel(new GridLayout(0, TAGS_PER_ROW, 12, 2));
    private static final int TAGS_PER_ROW = 10;
    private final Map<Long, JCheckBox> tagBoxes = new LinkedHashMap<>();
    private final Map<Long, String> tagNames = new LinkedHashMap<>();
    private final JLabel problem = new JLabel();
    private Set<Long> carried = Set.of();

    TaskForm(final List<Project> projects, final List<Tag> tags) {
        // as wide as a name of a reasonable length: a longer one is cut, and the tip says it whole
        project.setPrototypeDisplayValue(new ProjectChoice("a rather long project name", null));
        project.addItem(new ProjectChoice("No project", null));
        for (final Project item : projects) {
            project.addItem(new ProjectChoice(item.getName(), item.getId()));
        }
        project.setToolTipText(String.valueOf(project.getSelectedItem()));
        project.addActionListener(event -> project.setToolTipText(String.valueOf(project.getSelectedItem())));
        for (final Tag tag : tags) {
            final JCheckBox box = new JCheckBox(tag.getName());
            tagBoxes.put(tag.getId(), box);
            tagNames.put(tag.getId(), tag.getName());
            tagChecks.add(box);
        }
        build();
    }

    /** The tags grid, for the layout pin (the test sits in this package). */
    JPanel tagsPanelForPin() {
        return tagChecks;
    }

    private void build() {
        setLayout(new GridBagLayout());
        final GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(4, 4, 4, 4);
        at.anchor = GridBagConstraints.WEST;
        at.fill = GridBagConstraints.HORIZONTAL;
        at.gridx = 0;
        at.gridy = 0;
        add(new JLabel("Title:"), at);
        at.gridx = 1;
        at.weightx = 1;
        at.gridwidth = 2;
        add(title, at);
        at.gridwidth = 1;
        at.gridy = 1;
        at.gridx = 0;
        add(new JLabel("Status:"), at);
        at.gridx = 1;
        add(status, at);
        at.gridx = 2;
        add(new JLabel("  (DRAFT is not yet committed to, WIP is being worked on)"), at);
        at.gridy = 2;
        at.gridx = 0;
        add(new JLabel("Priority:"), at);
        at.gridx = 1;
        add(priority, at);
        at.gridx = 2;
        add(new JLabel("  (1 is the highest)"), at);
        at.gridy = 3;
        at.gridx = 0;
        add(new JLabel("Due:"), at);
        at.gridx = 1;
        add(due, at);
        at.gridx = 2;
        add(new JLabel("  (YYYY-MM-DD, today, +3d, +2w; empty = none)"), at);
        at.gridy = 4;
        at.gridx = 0;
        add(new JLabel("Project:"), at);
        at.gridx = 1;
        add(project, at);
        at.gridy = 5;
        at.gridx = 0;
        add(new JLabel("Tags:"), at);
        at.gridx = 1;
        at.gridwidth = 2;
        add(tagChecks, at);
        at.gridwidth = 1;
        at.gridy = 6;
        at.gridx = 0;
        at.anchor = GridBagConstraints.NORTHWEST;
        add(new JLabel("Description:"), at);
        at.gridx = 1;
        at.gridwidth = 2;
        at.weighty = 1;
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        add(description, at);
        at.gridwidth = 1;
        at.gridy = 7;
        at.gridx = 0;
        at.gridwidth = 3;
        at.weighty = 0;
        problem.setForeground(new Color(0xB00020));
        add(problem, at);
    }

    /** Fills the fields: from the task, or with the defaults of a new one. */
    void show(final Task task) {
        carried = Set.of();
        title.setText(task == null ? "" : task.getTitle());
        description.setText(task == null || task.getDescription() == null ? "" : task.getDescription());
        status.setSelectedItem(task == null ? TaskStatus.OPEN : task.getStatus());
        priority.setSelectedItem(task == null || task.getPriority() < Task.MIN_PRIORITY
                || task.getPriority() > Task.MAX_PRIORITY ? Task.DEFAULT_PRIORITY : task.getPriority());
        due.setText(task == null || task.getDueDate() == null ? "" : task.getDueDate().toString());
        project.setSelectedIndex(0);
        tagBoxes.values().forEach(box -> box.setSelected(false));
        if (task != null) {
            if (task.getParent() != null) {
                selectProject(task.getParent().getId());
            }
            final Set<Long> held = new HashSet<>();
            for (final Tag tag : task.getTags()) {
                held.add(tag.getId());
                final JCheckBox box = tagBoxes.get(tag.getId());
                if (box != null) {
                    box.setSelected(true);
                }
            }
            carried = held;
        }
        problem.setText(null);
    }

    private void selectProject(final Long id) {
        for (int index = 0; index < project.getItemCount(); index++) {
            if (id.equals(project.getItemAt(index).id())) {
                project.setSelectedIndex(index);
                return;
            }
        }
    }

    /**
     * What the fields say.
     *
     * @param creating whether the input creates a task (the defaults then stay unset)
     * @param today    the day a relative due date counts from
     * @return the input
     * @throws AppException.Validation when the title is empty or the due date is not a date
     */
    TaskInput input(final boolean creating, final LocalDate today) {
        final String text = title.getText().trim();
        if (text.isEmpty()) {
            throw new AppException.Validation("a task needs a title");
        }
        final TaskInput input = new TaskInput();
        input.setTitle(text);
        input.setStatus((TaskStatus) status.getSelectedItem());
        input.setPriority((Integer) priority.getSelectedItem());
        final String dueText = due.getText().trim();
        if (dueText.isEmpty()) {
            if (!creating) {
                input.setDueDate(null);
            }
        } else {
            try {
                input.setDueDate(TaskInput.parseDueDate(dueText, today));
            } catch (final IllegalArgumentException e) {
                throw new AppException.Validation("due date '" + dueText + "' — expected YYYY-MM-DD,"
                        + " today, tomorrow, +N[d|w|m], or empty for none");
            }
        }
        final Long projectId = ((ProjectChoice) project.getSelectedItem()).id();
        if (creating) {
            if (projectId != null) {
                input.setProject(String.valueOf(projectId));
            }
        } else {
            input.setProject(projectId == null ? null : String.valueOf(projectId));
        }
        if (!creating || !description.getText().isBlank()) {
            input.setDescription(description.getText());
        }
        for (final Map.Entry<Long, JCheckBox> entry : tagBoxes.entrySet()) {
            final boolean selected = entry.getValue().isSelected();
            if (selected && !carried.contains(entry.getKey())) {
                input.setAddTags(tagNames.get(entry.getKey()));
            } else if (!selected && carried.contains(entry.getKey())) {
                input.setRemoveTags(tagNames.get(entry.getKey()));
            }
        }
        return input;
    }

    /** Shows what was wrong with the last answer — the dialog stays open. */
    void problem(final String message) {
        problem.setText(message);
    }

    /** What the last answer was refused with, or {@code null} when nothing was. */
    String problem() {
        return problem.getText();
    }

    String titleText() {
        return title.getText();
    }

    void titleText(final String text) {
        title.setText(text);
    }

    String dueText() {
        return due.getText();
    }

    void dueText(final String text) {
        due.setText(text);
    }

    void status(final TaskStatus value) {
        status.setSelectedItem(value);
    }

    /** Checks the tag with this name, or none when the list does not have it. */
    void tag(final String name, final boolean selected) {
        tagBoxes.forEach((id, box) -> {
            if (tagNames.get(id).equals(name)) {
                box.setSelected(selected);
            }
        });
    }

    void project(final Long id) {
        if (id == null) {
            project.setSelectedIndex(0);
        } else {
            selectProject(id);
        }
    }
}
