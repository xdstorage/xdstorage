package taskboard.gui;

import taskboard.core.DueWindow;
import taskboard.core.TaskFilter;
import taskboard.core.TaskManager;
import taskboard.core.TaskSort;
import taskboard.query.TaskQuery;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * The task list: a filter bar, the table (a click on a column sorts by it), and the actions —
 * new, edit, done, delete. Every refresh is one read of the storage.
 */
final class TasksPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final String[] COLUMNS = {"ID", "P", "STATUS", "DUE", "PROJECT", "TAGS", "TITLE"};
    private static final boolean[] RIGHT = {true, true, false, false, false, false, false};
    /** What a click on the column sorts by; {@code null} for a column that does not sort. */
    private static final TaskSort[] SORTS = {TaskSort.ID, TaskSort.PRIORITY, TaskSort.STATUS, TaskSort.DUE, null,
            null, TaskSort.TITLE};

    /** The id of the status choice "not done". */
    private static final long OPEN_WORK = -2L;

    /** An entry of a filter list. */
    private record Choice(String label, Long id) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final TaskManager manager;
    private final Host host;
    private final RowTable<Task> table = new RowTable<>(COLUMNS, RIGHT,
            task -> String.valueOf(task.getId()),
            task -> String.valueOf(task.getPriority()),
            task -> task.getStatus() == null ? "—" : task.getStatus().name(),
            task -> task.getDueDate() == null ? "—" : task.getDueDate().toString(),
            task -> task.getParent() == null ? "—" : task.getParent().getName(),
            task -> tagNames(task),
            task -> task.getTitle());
    private final JComboBox<Choice> projects = new JComboBox<>();
    private final JComboBox<Choice> statuses = new JComboBox<>();
    private final JComboBox<Choice> tags = new JComboBox<>();
    private final JComboBox<DueWindow> dues = new JComboBox<>(
            new DueWindow[] {DueWindow.ANY, DueWindow.OVERDUE, DueWindow.TODAY, DueWindow.WEEK, DueWindow.NONE});
    private final JTextField query = new JTextField(18);
    private TaskSort sort = TaskSort.DUE;
    private boolean descending;
    /** A refill of a filter list selects an entry, which asks for a refresh: that one is already running. */
    private boolean refreshing;

    TasksPanel(final TaskManager manager, final Host host) {
        this.manager = manager;
        this.host = host;
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.onDoubleClick(this::openSelected);

        // as wide as a name of a reasonable length: a longer one is cut, not the filters beside it
        projects.setPrototypeDisplayValue(new Choice("a rather long project name", null));
        statuses.setPrototypeDisplayValue(new Choice("not done", OPEN_WORK));
        tags.setPrototypeDisplayValue(new Choice("a long tag name", null));
        final JPanel filters = filterRow(new JLabel("Project:"), projects, new JLabel("Status:"), statuses,
                new JLabel("Tag:"), tags, new JLabel("Due:"), dues, new JLabel("Search:"), query);
        for (final JComboBox<?> box : List.of(projects, statuses, tags, dues)) {
            box.addActionListener(event -> refresh());
        }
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
        table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                sortClicked(table.columnAtPoint(event.getPoint()));
            }
        });

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        actions.add(button("New", this::create));
        actions.add(button("Edit", this::editSelected));
        actions.add(button("Done", this::done));
        actions.add(button("Delete", this::delete));

        setLayout(new BorderLayout(0, 6));
        filters.setBorder(BorderFactory.createEmptyBorder(6, 6, 0, 6));
        add(filters, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(actions, BorderLayout.SOUTH);
    }

    /**
     * The filter row: the parts from the left with a gap between them, and the last one — the
     * search field — taking the width that is left. The row never wraps: with a flow layout a
     * long project name pushed the search field onto a second line, out of sight.
     */
    private static JPanel filterRow(final JComponent... parts) {
        final JPanel row = new JPanel(new GridBagLayout());
        final GridBagConstraints at = new GridBagConstraints();
        at.gridy = 0;
        at.anchor = GridBagConstraints.BASELINE_LEADING;
        at.insets = new Insets(2, 0, 2, 4);
        for (int i = 0; i < parts.length; i++) {
            at.gridx = i;
            at.weightx = i == parts.length - 1 ? 1 : 0;
            at.fill = i == parts.length - 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            row.add(parts[i], at);
        }
        return row;
    }

    private static JButton button(final String label, final Runnable action) {
        final JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        return button;
    }

    private static String tagNames(final Task task) {
        final List<String> names = new ArrayList<>();
        for (final Tag tag : task.getTags()) {
            names.add(tag.getName());
        }
        return String.join(", ", names);
    }

    /** Reads the storage with the filters as they stand. */
    void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        try {
            host.guarded("The tasks could not be listed", () -> {
                refill(projects, projectChoices(), selectedId(projects));
                refill(statuses, statusChoices(), selectedId(statuses));
                refill(tags, tagChoices(), selectedId(tags));
                final DueWindow due = dues.getItemAt(Math.max(0, dues.getSelectedIndex()));
                // the search bar speaks the query grammar; a text it cannot parse stays a plain
                // text search — no error dialog in the middle of typing
                final TaskQuery parsed = parseQuietly(query.getText());
                final TaskFilter filter = new TaskFilter(statusSet(), selectedId(projects), null, selectedId(tags),
                        due, parsed == null ? query.getText() : null);
                final List<Task> found = manager.tasks(filter, sort, descending);
                table.setRows(parsed == null ? found : parsed.filter(found));
            });
        } finally {
            refreshing = false;
        }
    }

    /** The search-bar query; null when the text is not a valid query — it is searched as plain text then. */
    private static TaskQuery parseQuietly(final String text) {
        try {
            return TaskQuery.parse(text);
        } catch (final IllegalArgumentException e) {
            return null;
        }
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
        // the box cuts a long name; the tip says it whole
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

    private void sortClicked(final int column) {
        if (column < 0 || column >= SORTS.length || SORTS[column] == null) {
            return;
        }
        sortBy(SORTS[column], SORTS[column] == sort && !descending);
    }

    /** Sorts by the field in the direction given and reads the storage again. */
    void sortBy(final TaskSort field, final boolean reversed) {
        sort = field;
        descending = reversed;
        refresh();
    }

    /**
     * Chooses a project, a status or a tag filter by the text the list shows.
     *
     * @return whether one of the three lists has such an entry
     */
    boolean choose(final String label) {
        for (final JComboBox<Choice> box : List.of(projects, statuses, tags)) {
            for (int index = 0; index < box.getItemCount(); index++) {
                if (label.equals(box.getItemAt(index).label())) {
                    box.setSelectedIndex(index);
                    return true;
                }
            }
        }
        return false;
    }

    /** Chooses the due window. */
    void chooseDue(final DueWindow window) {
        dues.setSelectedItem(window);
    }

    /** Back to every task: the first entry of each filter list. */
    void clearFilters() {
        projects.setSelectedIndex(0);
        statuses.setSelectedIndex(0);
        tags.setSelectedIndex(0);
        dues.setSelectedIndex(0);
    }

    private void create() {
        if (host.editTask(null)) {
            host.changed();
        }
    }

    void openSelected() {
        final Task task = table.selected();
        if (task != null) {
            host.showTask(task);
        }
    }

    private void editSelected() {
        final Task task = table.selected();
        if (task != null && host.editTask(task)) {
            host.changed();
        }
    }

    void done() {
        final List<Task> selected = table.selectedAll();
        if (selected.isEmpty()) {
            return;
        }
        host.guarded("The tasks could not be marked done",
                () -> manager.setTasksStatus(ids(selected), TaskStatus.DONE));
        host.changed();
    }

    void delete() {
        final List<Task> selected = table.selectedAll();
        if (selected.isEmpty()) {
            return;
        }
        final String question = selected.size() == 1
                ? "Delete \"" + selected.get(0).getTitle() + "\"? This cannot be undone."
                : "Delete " + selected.size() + " tasks? This cannot be undone.";
        if (host.choose("Delete tasks", question, new String[] {"Cancel", "Delete"}) == 1) {
            host.guarded("The tasks could not be deleted", () -> manager.deleteTasks(ids(selected)));
            host.changed();
        }
    }

    private static List<Long> ids(final List<Task> tasks) {
        final List<Long> ids = new ArrayList<>();
        for (final Task task : tasks) {
            ids.add(task.getId());
        }
        return ids;
    }

    List<Task> rows() {
        return table.rows();
    }

    TaskSort sort() {
        return sort;
    }

    boolean descending() {
        return descending;
    }

    /** Puts a text into the search field — the way a test types. */
    void search(final String text) {
        query.setText(text);
    }
}
