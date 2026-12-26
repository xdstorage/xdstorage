package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.TaskManager;
import taskboard.model.Tag;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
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

    /** The neutral grey a colourless tag stands in. */
    private static final Color NEUTRAL = new Color(0x98A2B3);

    TagsPanel(final TaskManager manager, final Host host) {
        this.manager = manager;
        this.host = host;
        table.onDoubleClick(this::edit);
        // the name cell carries the tag's colour as a chip beside the name
        table.getColumnModel().getColumn(1).setCellRenderer(new TagNameRenderer());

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

    /** The renderer component of a row's name cell — what the tests ask what colour a tag stands in. */
    Component nameCell(final int modelRow) {
        final Object value = table.getModel().getValueAt(modelRow, 1);
        return table.getCellRenderer(modelRow, 1)
                .getTableCellRendererComponent(table, value, false, false, modelRow, 1);
    }

    /** The chip of a tag: its own colour, or the neutral grey when it has none or it is broken. */
    private static ColorChipIcon chip(final Tag tag) {
        return new ColorChipIcon(tag == null ? NEUTRAL : parse(tag.getColor()));
    }

    /** {@code #RRGGBB} as a colour; anything else stands neutral — a broken chip never throws. */
    private static Color parse(final String hex) {
        if (hex == null) {
            return NEUTRAL;
        }
        try {
            return Color.decode(hex);
        } catch (final NumberFormatException e) {
            return NEUTRAL;
        }
    }

    /** The name cell: the tag's colour as a chip beside the name — a colourless tag stands neutral. */
    private final class TagNameRenderer extends DefaultTableCellRenderer {

        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(final JTable table, final Object value,
                                                       final boolean isSelected, final boolean hasFocus,
                                                       final int row, final int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
            setIconTextGap(6);
            setIcon(chip(tagAt(row)));
            return this;
        }

        /** The tag of a row, by the table's own conversion. */
        private Tag tagAt(final int row) {
            final int index = table.convertRowIndexToModel(row);
            final List<Tag> rows = table.rows();
            return index >= 0 && index < rows.size() ? rows.get(index) : null;
        }
    }

    /** A square of a tag's colour — the icon of the name cell. */
    static final class ColorChipIcon implements Icon {

        private static final int SIZE = 12;

        private final Color color;

        ColorChipIcon(final Color color) {
            this.color = color;
        }

        /** The colour the chip stands in. */
        Color color() {
            return color;
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D graphics = (Graphics2D) g.create();
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(color);
            graphics.fillRoundRect(x + 1, y + 1, SIZE - 2, SIZE - 2, 5, 5);
            graphics.dispose();
        }
    }

    /** Selects a row, the way a click would. */
    void select(final int index) {
        table.setRowSelectionInterval(index, index);
    }
}
