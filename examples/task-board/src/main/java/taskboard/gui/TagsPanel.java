package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.TaskManager;
import taskboard.model.Tag;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;
import java.util.Map;

/**
 * The tags: the table with how many tasks carry each, and new, edit, delete.
 */
final class TagsPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final String[] FIELDS = {"Name", "Color (#RRGGBB, or empty)"};

    private final TaskManager manager;
    private final Host host;
    /** How many tasks carry each tag, from the last refresh. */
    private Map<Long, Long> usage = Map.of();
    private final RowTable<Tag> table = new RowTable<>(
            new String[] {"ID", "NAME", "COLOR", "TASKS"}, new boolean[] {true, false, false, true},
            tag -> String.valueOf(tag.getId()),
            tag -> tag.getName(),
            tag -> tag.getColor() == null ? "—" : tag.getColor(),
            tag -> String.valueOf(usage.getOrDefault(tag.getId(), 0L)));

    TagsPanel(final TaskManager manager, final Host host) {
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
        host.guarded("The tags could not be listed", () -> {
            final List<Tag> tags = manager.tags();
            usage = manager.tagUsage();
            table.setRows(tags);
        });
    }

    void create() {
        String problem = null;
        while (true) {
            final String[] answer = host.ask("New tag", FIELDS, new String[] {"", ""}, problem);
            if (answer == null) {
                return;
            }
            try {
                manager.createTag(answer[0], answer[1]);
                host.changed();
                return;
            } catch (final AppException e) {
                problem = e.getMessage();
            }
        }
    }

    void edit() {
        final Tag tag = table.selected();
        if (tag == null) {
            return;
        }
        String problem = null;
        while (true) {
            final String[] answer = host.ask("Edit tag #" + tag.getId(), FIELDS,
                    new String[] {tag.getName(), tag.getColor() == null ? "" : tag.getColor()}, problem);
            if (answer == null) {
                return;
            }
            try {
                manager.updateTag(tag.getId(), answer[0], answer[1]);
                host.changed();
                return;
            } catch (final AppException e) {
                problem = e.getMessage();
            }
        }
    }

    void delete() {
        final Tag tag = table.selected();
        if (tag == null) {
            return;
        }
        final long attached = usage.getOrDefault(tag.getId(), 0L);
        final String question = attached == 0
                ? "Delete tag \"" + tag.getName() + "\"? This cannot be undone."
                : "Delete tag \"" + tag.getName() + "\"? It is removed from " + attached
                        + " task(s); the tasks stay.";
        if (host.choose("Delete tag", question, new String[] {"Cancel", "Delete"}) == 1) {
            host.guarded("The tag could not be deleted", () -> manager.deleteTag(tag.getId()));
            host.changed();
        }
    }
    List<Tag> rows() {
        return table.rows();
    }

    /** Selects a row, the way a click would. */
    void select(final int index) {
        table.setRowSelectionInterval(index, index);
    }
}
