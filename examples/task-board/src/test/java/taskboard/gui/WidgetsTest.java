package taskboard.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.TaskManager;
import taskboard.gui.TaskDialog.Outcome;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.JLabel;
import javax.swing.SwingConstants;
import java.awt.Insets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts that need no window: the table over the rows, and what Save does with a form. */
class WidgetsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    @TempDir
    Path temp;

    @Test
    void aTableAnswersItsRowsNotStrings() {
        final RowTable<String> table = new RowTable<>(new String[] {"WORD", "LENGTH"}, new boolean[] {false, true},
                word -> word, word -> String.valueOf(word.length()));

        assertNull(table.selected(), "nothing is selected on a new table");
        table.setRows(List.of("one", "three"));

        assertEquals(List.of("one", "three"), table.rows());
        assertEquals(2, table.getRowCount());
        assertEquals("three", table.getValueAt(1, 0));
        assertEquals("5", table.getValueAt(1, 1));
        assertNull(table.selected());
        assertTrue(table.selectedAll().isEmpty());

        table.setRowSelectionInterval(1, 1);
        assertEquals("three", table.selected());
        assertEquals(List.of("three"), table.selectedAll());
        assertEquals("WORD", table.getColumnName(0));

        table.setRows(List.of("only"));
        assertEquals(List.of("only"), table.rows(), "a refresh replaces every row");
    }

    @Test
    void aCellStandsAGapAwayFromItsNeighbouringColumns() {
        final RowTable<String> table = new RowTable<>(new String[] {"WORD", "LENGTH"}, new boolean[] {false, true},
                word -> word, word -> String.valueOf(word.length()));
        final int[] side = {SwingConstants.LEFT, SwingConstants.RIGHT};

        for (int column = 0; column < side.length; column++) {
            final JLabel cell = (JLabel) table.getColumnModel().getColumn(column).getCellRenderer()
                    .getTableCellRendererComponent(table, "one", false, false, 0, column);
            final Insets gap = cell.getBorder().getBorderInsets(cell);
            assertEquals(side[column], cell.getHorizontalAlignment());
            assertTrue(gap.left >= 5 && gap.right >= 5,
                    "column " + column + " — a number glued to the next text reads as one word: " + gap);
        }
    }

    @Test
    void aMessageKeepsItsAngleBracketsAsText() {
        assertEquals("&lt;b&gt;&amp;", ItemDialog.plain("<b>&"));
    }

    @Test
    void saveClosesOnTheStorageAndStaysOpenOnARefusal() {
        try (TaskManager manager = TaskManager.open(temp.resolve("data"))) {
            final Project project = manager.createProject("Engine", null);
            final Tag tag = manager.createTag("bug", null);
            final TaskForm form = new TaskForm(List.of(project), List.of(tag));

            form.show(null);
            assertEquals(Outcome.REFUSED, TaskDialog.save(form, manager, null, TODAY));
            assertEquals("a task needs a title", form.problem());
            assertTrue(manager.tasks(taskboard.core.TaskFilter.ALL, taskboard.core.TaskSort.ID, false).isEmpty());

            form.titleText("New");
            form.tag("bug", true);
            form.project(project.getId());
            form.dueText("+2d");
            assertEquals(Outcome.SAVED, TaskDialog.save(form, manager, null, TODAY));
            final Task created = manager.tasks(taskboard.core.TaskFilter.ALL, taskboard.core.TaskSort.ID, false).get(0);
            assertEquals("New", created.getTitle());
            assertEquals(TaskStatus.OPEN, created.getStatus());
            assertEquals("Engine", created.getParent().getName());
            assertEquals("bug", created.getTags().get(0).getName());
            assertEquals(TODAY.plusDays(2), created.getDueDate());

            form.show(created);
            form.status(TaskStatus.DONE);
            assertEquals(Outcome.SAVED, TaskDialog.save(form, manager, created, TODAY));
            assertEquals(TaskStatus.DONE, manager.task(created.getId()).getStatus());

            final Task gone = manager.task(created.getId());
            manager.deleteTasks(List.of(created.getId()));
            form.show(gone);
            form.titleText("Too late");
            assertEquals(Outcome.REFUSED, TaskDialog.save(form, manager, gone, TODAY));
            assertEquals("no task #" + gone.getId(), form.problem());
        }
    }
}
