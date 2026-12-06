package taskmgr.cli;

import java.io.PrintWriter;
import java.util.List;

/**
 * Aligned text: the tables and the widths they are computed from. A width counts code points,
 * without the combining marks — so a Cyrillic or accented title lines up with the rest. A cell
 * never holds a line break or a tab.
 */
final class Tables {

    /** What stands in a table for a missing value. */
    static final String NONE = "—";

    private static final String GAP = "  ";

    private Tables() {
    }

    /** How many columns the text takes. */
    static int width(final String text) {
        if (text == null) {
            return 0;
        }
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            final int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            width += isCombining(codePoint) ? 0 : 1;
        }
        return width;
    }

    private static boolean isCombining(final int codePoint) {
        switch (Character.getType(codePoint)) {
            case Character.NON_SPACING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.ENCLOSING_MARK:
                return true;
            default:
                return false;
        }
    }

    /** The text, or its first columns when it is wider, ending with an ellipsis. */
    static String clipped(final String text, final int maxWidth) {
        if (text == null || width(text) <= maxWidth) {
            return text;
        }
        final StringBuilder out = new StringBuilder();
        int used = 1;   // the ellipsis
        for (int i = 0; i < text.length(); ) {
            final int codePoint = text.codePointAt(i);
            final int columns = isCombining(codePoint) ? 0 : 1;
            if (used + columns > maxWidth) {
                break;
            }
            out.appendCodePoint(codePoint);
            used += columns;
            i += Character.charCount(codePoint);
        }
        return out.append('…').toString();
    }

    /** The text as a table cell: one line, a dash when there is nothing. */
    static String cell(final String text) {
        if (text == null || text.isBlank()) {
            return NONE;
        }
        return text.replaceAll("[\\r\\n\\t]+", " ");
    }

    /** The text followed by spaces (or preceded, when right-aligned) up to the width. */
    static String padded(final String text, final int width, final boolean rightAligned) {
        final String value = text == null ? "" : text;
        final String spaces = " ".repeat(Math.max(0, width - width(value)));
        return rightAligned ? spaces + value : value + spaces;
    }

    /**
     * Prints a table: the header, a ruler, the rows.
     *
     * @param out           where to print
     * @param headers       the column titles
     * @param rightAligned  per column: whether the values stand at the right edge
     * @param rows          the cells, already clipped; every row as long as the header
     */
    static void table(final PrintWriter out, final String[] headers, final boolean[] rightAligned,
                      final List<String[]> rows) {
        table(out, headers, rightAligned, rows, new int[headers.length]);
    }

    /**
     * Prints a table whose columns are at least {@code atLeast} wide: the same floor everywhere a
     * kind of table is printed gives it the same header, whatever the rows of one call hold.
     *
     * @param out           where to print
     * @param headers       the column titles
     * @param rightAligned  per column: whether the values stand at the right edge
     * @param rows          the cells, already clipped; every row as long as the header
     * @param atLeast       per column: the width it never goes below
     */
    static void table(final PrintWriter out, final String[] headers, final boolean[] rightAligned,
                      final List<String[]> rows, final int[] atLeast) {
        final int columns = headers.length;
        final int[] widths = new int[columns];
        for (int column = 0; column < columns; column++) {
            widths[column] = Math.max(atLeast[column], width(headers[column]));
            for (final String[] row : rows) {
                widths[column] = Math.max(widths[column], width(row[column]));
            }
        }
        final StringBuilder ruler = new StringBuilder();
        for (int column = 0; column < columns; column++) {
            ruler.append(column == 0 ? "" : GAP).append("-".repeat(widths[column]));
        }
        out.println(join(headers, widths, rightAligned));
        out.println(ruler.toString().stripTrailing());
        for (final String[] row : rows) {
            out.println(join(row, widths, rightAligned));
        }
    }

    /** One line of the table, without the blanks after its last column. */
    private static String join(final String[] cells, final int[] widths, final boolean[] rightAligned) {
        final StringBuilder line = new StringBuilder();
        for (int column = 0; column < cells.length; column++) {
            line.append(column == 0 ? "" : GAP).append(padded(cells[column], widths[column], rightAligned[column]));
        }
        return line.toString().stripTrailing();
    }
}
