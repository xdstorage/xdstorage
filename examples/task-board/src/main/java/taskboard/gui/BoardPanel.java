/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.Board;
import taskboard.core.BoardGrouping;
import taskboard.core.BoardLine;
import taskboard.core.DueWindow;
import taskboard.core.TaskFilter;
import taskboard.core.TaskInput;
import taskboard.core.TaskLinkView;
import taskboard.core.TaskManager;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JFileChooser;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The board screen: the filters, the board, and the actions — new, edit, done, delete, link,
 * unlink. A click on a card selects the task; a card dragged onto another line moves it to that
 * priority. Every refresh is one read of the storage.
 */
final class BoardPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    /** The id of the status choice "not done". */
    private static final long OPEN_WORK = -2L;

    /** What makes a line, as the list spells the choices. */
    private static final String[] LINES = {"Priority", "Project", "Status"};

    /** An entry of a filter list. */
    private record Choice(String label, Long id) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final TaskManager manager;
    private final Host host;
    private final BoardCanvas canvas = new BoardCanvas();
    private final JComboBox<Choice> projects = new JComboBox<>();
    private final JComboBox<Choice> statuses = new JComboBox<>();
    private final JComboBox<Choice> tags = new JComboBox<>();
    private final JTextField query = new JTextField(16);
    private final JComboBox<String> groupings = new JComboBox<>(LINES);
    private final JSpinner wipLimitField = new JSpinner(new SpinnerNumberModel(0, 0, 99, 1));
    private final JLabel wipWarningLabel = new JLabel();
    private final JLabel detail = new JLabel(" ");
    /** A refill of a filter list selects an entry, which asks for a refresh: that one is already running. */
    private boolean refreshing;
    /** Where the board remembers the grouping and the WIP limit; {@code null} — no remembering. */
    private final java.nio.file.Path settingsHome;
    /** The remembered values; {@code null} when the board remembers nothing. */
    private final Settings settings;
    /** The moves of this board, newest last — what the Undo button and Ctrl+Z walk back. */
    private final UndoManager undoStack = new UndoManager();
    private Board board;

    BoardPanel(final TaskManager manager, final Host host) {
        this(manager, host, null);
    }

    BoardPanel(final TaskManager manager, final Host host, final java.nio.file.Path settingsHome) {
        this.manager = manager;
        this.host = host;
        this.settingsHome = settingsHome;
        this.settings = settingsHome == null ? null : Settings.load(settingsHome);
        projects.setPrototypeDisplayValue(new Choice("a rather long project name", null));
        statuses.setPrototypeDisplayValue(new Choice("not done", OPEN_WORK));
        tags.setPrototypeDisplayValue(new Choice("a long tag name", null));

        // the remembered values stand before the listeners, so loading does not refresh
        groupings.setSelectedIndex(settings == null ? 0 : settings.getInt("board.grouping", 0));
        wipLimitField.setValue(settings == null ? 0 : settings.getInt("board.wip.limit", 0));

        final JPanel wipParts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        wipParts.add(new JLabel("WIP limit:"));
        wipParts.add(wipLimitField);
        wipWarningLabel.setForeground(BoardPainter.OVERDUE);
        wipParts.add(wipWarningLabel);
        final JPanel filters = row(new JLabel("Project:"), projects, new JLabel("Status:"), statuses,
                new JLabel("Tag:"), tags, new JLabel("Lines by:"), groupings, new JLabel("Search:"), query,
                wipParts);
        for (final JComboBox<Choice> box : List.of(projects, statuses, tags)) {
            box.addActionListener(event -> refresh());
        }
        groupings.addActionListener(event -> {
            refresh();
            remember("board.grouping", groupings.getSelectedIndex());
        });
        wipLimitField.addChangeListener(event -> {
            refresh();
            remember("board.wip.limit", wipLimitValue());
        });
        query.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                refresh();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                refresh();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                refresh();
            }
        });

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        actions.add(button("New", this::create));
        actions.add(button("Edit", this::editSelected));
        actions.add(button("Done", this::done));
        actions.add(button("Delete", this::delete));
        actions.add(button("Link…", this::link));
        actions.add(button("Unlink…", this::unlink));
        actions.add(button("Undo", this::undo));
        actions.add(button("Image…", this::image));

        // the keyboard: the same actions the buttons carry, for the hand that stays on the keys
        final KeyAdapter keys = new KeyAdapter() {
            @Override
            public void keyPressed(final KeyEvent event) {
                key(event.getKeyCode(), event.getModifiers());
            }
        };
        setFocusable(true);
        addKeyListener(keys);
        canvas.setFocusable(true);
        canvas.addKeyListener(keys);

        canvas.onSelect(this::showDetail);
        canvas.onEdit(this::openSelected);
        canvas.onPopup((task, point) -> menuFor(task).show(canvas, point.x, point.y));
        canvas.onDrop(drop -> {
            if (drop instanceof BoardCanvas.Drop.ToStatus moved) {
                final TaskStatus before = statusOnBoard(moved.taskId());
                host.guarded("The task could not be moved", () -> manager.updateTask(moved.taskId(),
                        new TaskInput().setStatus(moved.status())));
                if (manager.task(moved.taskId()).getStatus() != before) {
                    undoStack.addEdit(new MoveEdit(moved.taskId(), before, moved.status(), 0, 0));
                }
            } else if (drop instanceof BoardCanvas.Drop.ToPriority moved) {
                final int before = priorityOnBoard(moved.taskId());
                host.guarded("The task could not be moved", () -> manager.updateTask(moved.taskId(),
                        new TaskInput().setPriority(moved.priority())));
                if (manager.task(moved.taskId()).getPriority() != before) {
                    undoStack.addEdit(new MoveEdit(moved.taskId(), null, null, before, moved.priority()));
                }
            }
            host.changed();
        });

        final JPanel south = new JPanel(new BorderLayout(0, 4));
        detail.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        south.add(detail, BorderLayout.NORTH);
        south.add(actions, BorderLayout.SOUTH);

        setLayout(new BorderLayout(0, 6));
        filters.setBorder(BorderFactory.createEmptyBorder(6, 6, 0, 6));
        add(filters, BorderLayout.NORTH);
        add(new JScrollPane(canvas), BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
    }

    /**
     * One row of labeled parts, the last part taking the width that is left; the row never wraps.
     */
    private static JPanel row(final JComponent... parts) {
        final JPanel panel = new JPanel(new GridBagLayout());
        final GridBagConstraints at = new GridBagConstraints();
        at.gridy = 0;
        at.anchor = GridBagConstraints.BASELINE_LEADING;
        at.insets = new Insets(2, 0, 2, 4);
        for (int i = 0; i < parts.length; i++) {
            at.gridx = i;
            at.weightx = i == parts.length - 1 ? 1 : 0;
            at.fill = i == parts.length - 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            panel.add(parts[i], at);
        }
        return panel;
    }

    private static JButton button(final String label, final Runnable action) {
        final JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        return button;
    }

    /** Reads the storage with the filters as they stand, then draws. */
    void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        try {
            host.guarded("The board could not be read", () -> {
                refill(projects, projectChoices(), selectedId(projects));
                refill(statuses, statusChoices(), selectedId(statuses));
                refill(tags, tagChoices(), selectedId(tags));
                board = manager.board(new TaskFilter(statusSet(), selectedId(projects), null, selectedId(tags),
                        DueWindow.ANY, query.getText()), grouping());
                canvas.show(board);
                showDetail(canvas.selected());
            });
            updateWipWarning();
        } finally {
            refreshing = false;
        }
    }

    /** Writes the board as it stands into a PNG file — the picture the window's own code paints. */
    void exportBoardImage(final java.nio.file.Path target) {
        if (board != null) {
            BoardImage.write(board, target.toString());
        }
    }

    /** The Image… button: picks a file, then writes the board into it. */
    private void image() {
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save the board as a picture");
        chooser.setSelectedFile(new java.io.File("board.png"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            host.guarded("The board could not be saved",
                    () -> exportBoardImage(chooser.getSelectedFile().toPath()));
        }
    }

    /** The WIP limit the spinner carries. */
    private int wipLimitValue() {
        return ((Number) wipLimitField.getValue()).intValue();
    }

    /** Sets the WIP limit the way the spinner does — remembered, and the board re-read. */
    void setWipLimit(final int limit) {
        wipLimitField.setValue(limit);
    }

    /** The warning the board shows over the WIP limit — "" when it is quiet. */
    String wipWarning() {
        return wipWarningLabel.getText();
    }

    /**
     * The WIP warning: over the limit the board says so in red — the kanban's one loud rule.
     * Off (the limit at 0), or on a board that has no WIP line, the warning is quiet.
     */
    private void updateWipWarning() {
        final int limit = wipLimitValue();
        if (limit <= 0 || board == null || board.by() != BoardGrouping.STATUS) {
            wipWarningLabel.setText("");
            return;
        }
        int inProgress = 0;
        for (final BoardLine line : board.lines()) {
            if (TaskStatus.WIP.name().equals(line.key())) {
                inProgress = line.tasks().size();
            }
        }
        if (inProgress > limit) {
            wipWarningLabel.setText("In progress: " + inProgress + " — over the WIP limit of " + limit);
        } else {
            wipWarningLabel.setText("");
        }
    }

    /** Remembers one setting, when the board remembers at all. */
    private void remember(final String key, final int value) {
        if (settings != null) {
            settings.setInt(key, value);
            settings.save(settingsHome);
        }
    }

    /** What makes a line, from the choice under the cursor. */
    BoardGrouping grouping() {
        return BoardGrouping.values()[Math.max(0, groupings.getSelectedIndex())];
    }

    /** The board as last read. */
    Board board() {
        return board;
    }

    /** The canvas — what the tests ask what lies where. */
    BoardCanvas canvas() {
        return canvas;
    }

    /** Chooses what makes a line. */
    void group(final BoardGrouping by) {
        groupings.setSelectedIndex(by.ordinal());
    }

    /** Puts a text into the search field — the way a test types. */
    void search(final String text) {
        query.setText(text);
    }

    /** Back to every task: the first entry of each filter list. */
    void clearFilters() {
        projects.setSelectedIndex(0);
        statuses.setSelectedIndex(0);
        tags.setSelectedIndex(0);
    }

    /** The line under the board: what the selected task links to, and what links to it. */
    private void showDetail(final Long id) {
        final Task task = id == null || board == null ? null : board.task(id);
        if (task == null) {
            detail.setText(board != null && board.by() == BoardGrouping.STATUS
                    ? "Click a task to see its links; drag a card onto another status column to move the task."
                    : "Click a task to see its links; drag a card onto another line to change its priority.");
            return;
        }
        final List<String> parts = new ArrayList<>();
        for (final TaskLinkView link : board.outgoing(id)) {
            parts.add((link.kind() == TaskLinkKind.RELATES ? "relates to #" : "blocks #") + link.to());
        }
        for (final TaskLinkView link : board.incoming(id)) {
            parts.add((link.kind() == TaskLinkKind.RELATES ? "related from #" : "blocked by #") + link.from());
        }
        if (board.isBlocked(id)) {
            parts.add("waits for a task that is not done");
        }
        detail.setText("#" + task.getId() + " \"" + task.getTitle() + "\" — "
                + (parts.isEmpty() ? "no links on the board" : String.join("; ", parts)));
    }

    private List<Choice> projectChoices() {
        final List<Choice> choices = new ArrayList<>();
        choices.add(new Choice("any", null));
        choices.add(new Choice("no project", TaskFilter.UNASSIGNED));
        for (final Project project : manager.projects()) {
            choices.add(new Choice(project.getName(), project.getId()));
        }
        return choices;
    }

    /** Any status, the work that is not done, then one entry per status. */
    private List<Choice> statusChoices() {
        final List<Choice> choices = new ArrayList<>();
        choices.add(new Choice("any", null));
        choices.add(new Choice("not done", OPEN_WORK));
        for (final TaskStatus status : TaskStatus.values()) {
            choices.add(new Choice(status.name().toLowerCase(Locale.ROOT), (long) status.ordinal()));
        }
        return choices;
    }

    private List<Choice> tagChoices() {
        final List<Choice> choices = new ArrayList<>();
        choices.add(new Choice("any", null));
        for (final Tag tag : manager.tags()) {
            choices.add(new Choice(tag.getName(), tag.getId()));
        }
        return choices;
    }

    /** Replaces the entries, keeping the selected one when it is still there (the first one else). */
    private static void refill(final JComboBox<Choice> box, final List<Choice> choices, final Long selected) {
        box.removeAllItems(); // removeAll() is the CONTAINER method — it drops the child widgets, not the items (the duplicates bug, the manager's fix carried here)
        choices.forEach(box::addItem);
        box.setToolTipText(String.valueOf(box.getSelectedItem()));
        for (int index = 0; index < choices.size(); index++) {
            if (Objects.equals(choices.get(index).id(), selected)) {
                box.setSelectedIndex(index);
                return;
            }
        }
    }

    private static Long selectedId(final JComboBox<Choice> box) {
        final Choice selected = (Choice) box.getSelectedItem();
        return selected == null ? null : selected.id();
    }

    private Set<TaskStatus> statusSet() {
        final Long id = selectedId(statuses);
        if (id == null) {
            return Set.of();
        }
        if (id == OPEN_WORK) {
            return EnumSet.copyOf(TaskStatus.active());
        }
        return EnumSet.of(TaskStatus.values()[id.intValue()]);
    }

    private Task selected() {
        return canvas.selected() == null || board == null ? null : board.task(canvas.selected());
    }

    /** The popup menu of a task — the actions a right-click on its card offers. */
    JPopupMenu menuFor(final Task task) {
        final JPopupMenu menu = new JPopupMenu();
        menu.add(menuItem("Edit…", () -> edit(task)));
        menu.add(menuItem("Done", () -> done(task)));
        menu.add(menuItem("Delete", () -> delete(task)));
        menu.add(menuItem("Link…", () -> link(task)));
        menu.add(menuItem("Unlink…", () -> unlink(task)));
        return menu;
    }

    private static JMenuItem menuItem(final String label, final Runnable action) {
        final JMenuItem item = new JMenuItem(label);
        item.addActionListener(event -> action.run());
        return item;
    }

    /**
     * The keyboard: the same actions the buttons carry. A listener on the panel and the canvas
     * calls it — headless AWT routes no synthetic key to a listener, so the tests drive it here.
     */
    void key(final int keyCode, final int modifiers) {
        switch (keyCode) {
            case KeyEvent.VK_N -> create();
            case KeyEvent.VK_E -> editSelected();
            case KeyEvent.VK_D -> done();
            case KeyEvent.VK_DELETE -> delete();
            case KeyEvent.VK_SLASH -> query.requestFocusInWindow();
            case KeyEvent.VK_Z -> {
                if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) {
                    undo();
                }
            }
            default -> {
                // any other key is the search field's or nobody's business
            }
        }
    }

    /** Undoes the last move the board made — a quiet no-op when there is none. */
    void undo() {
        if (undoStack.canUndo()) {
            undoStack.undo();
            host.changed();
        }
    }

    /** The status a task on the board carries, a missing one reading as {@code DRAFT}. */
    private TaskStatus statusOnBoard(final Long taskId) {
        final Task task = board == null ? null : board.task(taskId);
        return task == null || task.getStatus() == null ? TaskStatus.DRAFT : task.getStatus();
    }

    /** The priority a task on the board carries. */
    private int priorityOnBoard(final Long taskId) {
        final Task task = board == null ? null : board.task(taskId);
        return task == null ? Task.DEFAULT_PRIORITY : task.getPriority();
    }

    /**
     * One move of a task's status or priority, remembered for the undo — the Command of the
     * Swing undo framework: {@code undo} puts the old value back, {@code redo} the new one.
     * A {@code null} status or a {@code 0} priority stands for "this move did not touch it".
     */
    private final class MoveEdit extends AbstractUndoableEdit {

        private final long taskId;
        private final TaskStatus statusBefore;
        private final TaskStatus statusAfter;
        private final int priorityBefore;
        private final int priorityAfter;

        MoveEdit(final long taskId, final TaskStatus statusBefore, final TaskStatus statusAfter,
                 final int priorityBefore, final int priorityAfter) {
            this.taskId = taskId;
            this.statusBefore = statusBefore;
            this.statusAfter = statusAfter;
            this.priorityBefore = priorityBefore;
            this.priorityAfter = priorityAfter;
        }

        @Override
        public void undo() {
            apply(statusBefore, priorityBefore);
        }

        @Override
        public void redo() {
            apply(statusAfter, priorityAfter);
        }

        private void apply(final TaskStatus status, final int priority) {
            final TaskInput changes = new TaskInput();
            if (status != null) {
                changes.setStatus(status);
            }
            if (priority > 0) {
                changes.setPriority(priority);
            }
            manager.updateTask(taskId, changes);
        }
    }

    private void create() {
        if (host.editTask(null)) {
            host.changed();
        }
    }

    void openSelected() {
        final Task task = selected();
        if (task != null) {
            host.showTask(task);
        }
    }

    private void editSelected() {
        edit(selected());
    }

    private void edit(final Task task) {
        if (task != null && host.editTask(task)) {
            host.changed();
        }
    }

    private void done() {
        done(selected());
    }

    private void done(final Task task) {
        if (task != null) {
            final TaskStatus before = task.getStatus();
            host.guarded("The task could not be marked done",
                    () -> manager.setTasksStatus(List.of(task.getId()), TaskStatus.DONE));
            if (manager.task(task.getId()).getStatus() != before) {
                undoStack.addEdit(new MoveEdit(task.getId(), before, TaskStatus.DONE, 0, 0));
            }
            host.changed();
        }
    }

    private void delete() {
        delete(selected());
    }

    private void delete(final Task task) {
        if (task == null) {
            return;
        }
        final String question = "Delete \"" + task.getTitle() + "\"? This cannot be undone."
                + " The links to it go with it.";
        if (host.choose("Delete task", question, new String[] {"Cancel", "Delete"}) == 1) {
            host.guarded("The task could not be deleted", () -> manager.deleteTasks(List.of(task.getId())));
            host.changed();
        }
    }

    /** Asks what to link the selected task with, until the answer works or the dialog is closed. */
    private void link() {
        link(selected());
    }

    private void link(final Task task) {
        if (task == null) {
            return;
        }
        String problem = null;
        while (true) {
            final String[] answer = host.ask("Link \"" + task.getTitle() + "\"",
                    new String[] {"Kind (blocks / relates)", "To task ids"}, new String[] {"blocks", ""}, problem);
            if (answer == null) {
                return;
            }
            final TaskLinkKind kind;
            final List<Long> targets = new ArrayList<>();
            try {
                kind = TaskLinkKind.parse(answer[0]);
            } catch (IllegalArgumentException e) {
                problem = e.getMessage();
                continue;
            }
            boolean whole = true;
            for (final String word : answer[1].trim().split("[\\s,;]+")) {
                if (word.isEmpty()) {
                    continue;
                }
                try {
                    targets.add(Long.valueOf(word));
                } catch (NumberFormatException e) {
                    whole = false;
                }
            }
            if (!whole) {
                problem = "a task id is a whole number, as `list` prints it";
                continue;
            }
            if (targets.isEmpty()) {
                problem = "give at least one task id";
                continue;
            }
            try {
                manager.linkTasks(task.getId(), targets, kind);
            } catch (AppException e) {
                problem = e.getMessage();
                continue;
            }
            host.changed();
            return;
        }
    }

    /** Asks which link to remove from the selected task. */
    private void unlink() {
        unlink(selected());
    }

    private void unlink(final Task task) {
        if (task == null) {
            return;
        }
        String problem = null;
        while (true) {
            final String[] answer = host.ask("Unlink \"" + task.getTitle() + "\"",
                    new String[] {"To task id"}, new String[] {""}, problem);
            if (answer == null) {
                return;
            }
            final long target;
            try {
                target = Long.parseLong(answer[0].trim());
            } catch (NumberFormatException e) {
                problem = "a task id is a whole number, as `list` prints it";
                continue;
            }
            try {
                manager.unlinkTasks(task.getId(), target);
            } catch (AppException e) {
                problem = e.getMessage();
                continue;
            }
            host.changed();
            return;
        }
    }
}
