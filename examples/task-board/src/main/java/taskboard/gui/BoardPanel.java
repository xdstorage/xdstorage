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
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
    private final JLabel detail = new JLabel(" ");
    /** A refill of a filter list selects an entry, which asks for a refresh: that one is already running. */
    private boolean refreshing;
    private Board board;

    BoardPanel(final TaskManager manager, final Host host) {
        this.manager = manager;
        this.host = host;
        projects.setPrototypeDisplayValue(new Choice("a rather long project name", null));
        statuses.setPrototypeDisplayValue(new Choice("not done", OPEN_WORK));
        tags.setPrototypeDisplayValue(new Choice("a long tag name", null));

        final JPanel filters = row(new JLabel("Project:"), projects, new JLabel("Status:"), statuses,
                new JLabel("Tag:"), tags, new JLabel("Lines by:"), groupings, new JLabel("Search:"), query);
        for (final JComboBox<Choice> box : List.of(projects, statuses, tags)) {
            box.addActionListener(event -> refresh());
        }
        groupings.addActionListener(event -> refresh());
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

        canvas.onSelect(this::showDetail);
        canvas.onEdit(this::openSelected);
        canvas.onDrop(drop -> {
            host.guarded("The task could not be moved", () -> manager.updateTask(drop.taskId(),
                    new TaskInput().setPriority(drop.priority())));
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
        } finally {
            refreshing = false;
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
            detail.setText("Click a task to see its links; drag a card onto another line to change its priority.");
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
        final Task task = selected();
        if (task != null && host.editTask(task)) {
            host.changed();
        }
    }

    private void done() {
        final Task task = selected();
        if (task != null) {
            host.guarded("The task could not be marked done",
                    () -> manager.setTasksStatus(List.of(task.getId()), TaskStatus.DONE));
            host.changed();
        }
    }

    private void delete() {
        final Task task = selected();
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
        final Task task = selected();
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
        final Task task = selected();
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
