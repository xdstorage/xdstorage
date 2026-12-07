package taskboard.gui;

import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A read-only table over a list of rows, replaced as a whole on every refresh. The rows are the
 * objects themselves — the selection answers them, not strings.
 *
 * @param <T> the kind of row: a task, a project, a tag
 */
final class RowTable<T> extends JTable {

    private static final long serialVersionUID = 1L;

    private final transient Function<T, String>[] cells;
    private List<T> rows = List.of();

    /**
     * @param columns      the column titles
     * @param rightAligned per column: whether the values stand at the right edge
     * @param cells        per column: what the cell of a row shows
     */
    @SafeVarargs
    RowTable(final String[] columns, final boolean[] rightAligned, final Function<T, String>... cells) {
        super(new DefaultTableModel(columns, 0) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(final int row, final int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(final int column) {
                return String.class;
            }
        });
        this.cells = cells;
        setRowHeight(getRowHeight() + 4);
        setFillsViewportHeight(true);
        setShowGrid(false);
        setAutoCreateRowSorter(false);
        for (int column = 0; column < rightAligned.length; column++) {
            getColumnModel().getColumn(column).setCellRenderer(new CellRenderer(rightAligned[column]));
        }
    }

    /**
     * The text of a cell at the side of its column, a gap away from the neighbouring columns: the
     * default renderer leaves one pixel, and a right-aligned number stands glued to the text of
     * the next column — {@code 3OPEN} instead of {@code 3  OPEN}.
     */
    private static final class CellRenderer extends DefaultTableCellRenderer {

        private static final long serialVersionUID = 1L;

        /** The gap at each side of a cell. */
        static final int GAP = 6;

        private static final Border GAP_AROUND = BorderFactory.createEmptyBorder(0, GAP, 0, GAP);

        CellRenderer(final boolean rightAligned) {
            setHorizontalAlignment(rightAligned ? SwingConstants.RIGHT : SwingConstants.LEFT);
        }

        @Override
        public Component getTableCellRendererComponent(final JTable table, final Object value,
                                                       final boolean isSelected, final boolean hasFocus,
                                                       final int row, final int column) {
            // after the super call: it puts the one-pixel border of the look and feel back
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(GAP_AROUND);
            return this;
        }
    }

    /** Replaces every row. */
    void setRows(final List<T> rows) {
        this.rows = List.copyOf(rows);
        final DefaultTableModel model = (DefaultTableModel) getModel();
        model.setRowCount(0);
        for (final T row : this.rows) {
            final String[] line = new String[cells.length];
            for (int column = 0; column < line.length; column++) {
                line[column] = cells[column].apply(row);
            }
            model.addRow(line);
        }
    }

    List<T> rows() {
        return rows;
    }

    /** The selected row, or {@code null} when none is. */
    T selected() {
        final int index = getSelectedRow();
        return index < 0 ? null : rows.get(convertRowIndexToModel(index));
    }

    /** Every selected row, in table order. */
    List<T> selectedAll() {
        final List<T> selected = new ArrayList<>();
        for (final int index : getSelectedRows()) {
            selected.add(rows.get(convertRowIndexToModel(index)));
        }
        return selected;
    }

    /** Runs the action when a row is double-clicked. */
    void onDoubleClick(final Runnable action) {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (event.getClickCount() == 2 && rowAtPoint(event.getPoint()) >= 0) {
                    action.run();
                }
            }
        });
    }
}
