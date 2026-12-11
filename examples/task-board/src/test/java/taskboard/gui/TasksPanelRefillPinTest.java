package taskboard.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.TaskManager;

import javax.swing.JComboBox;
import java.lang.reflect.Field;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The filter combos must REPLACE their entries on every refresh — never append (the manager's fix carried here). */
class TasksPanelRefillPinTest {

    @TempDir
    Path temp;

    @Test
    void tasksPanelFilterCombosDoNotDuplicateOnRepeatedRefresh() throws Exception {
        final TaskManager manager = TaskManager.open(temp);
        final taskboard.gui.TasksPanel panel = new taskboard.gui.TasksPanel(manager, stubHost());
        final JComboBox<?> statuses = combo(panel, "statuses");
        invoke(panel, "refresh");
        final int before = statuses.getItemCount();
        assertTrue(before > 0, "the statuses combo is filled by the first refresh");

        statuses.setSelectedIndex(before - 1); // the user picks a status — a refresh fires
        statuses.setSelectedIndex(0);          // and picks back — another refresh

        assertEquals(before, statuses.getItemCount(),
                "the refill must REPLACE the entries — the grown count means the stale removeAll()");
    }

    @Test
    void boardPanelFilterCombosDoNotDuplicateOnRepeatedRefresh() throws Exception {
        final TaskManager manager = TaskManager.open(temp);
        final BoardPanel panel = new BoardPanel(manager, stubHost());
        final JComboBox<?> tags = combo(panel, "tags");
        invoke(panel, "refresh");
        final int before = tags.getItemCount();
        assertTrue(before > 0, "the tags combo is filled by the first refresh");

        tags.setSelectedIndex(before - 1); // the user picks a tag — a refresh fires
        tags.setSelectedIndex(0);          // and picks back — another refresh

        assertEquals(before, tags.getItemCount(),
                "the refill must REPLACE the entries — the grown count means the stale removeAll()");
    }

    private static Host stubHost() {
        return new Host() {
            @Override
            public void guarded(final String what, final Runnable action) {
                action.run();
            }

            @Override
            public void changed() {
                // no window to refresh in the test
            }

            @Override
            public String[] ask(final String title, final String[] labels, final String[] initial,
                                final String problem) {
                return null;
            }

            @Override
            public int choose(final String title, final String message, final String[] options) {
                return 0;
            }

            @Override
            public boolean editTask(final taskboard.model.Task task) {
                return false;
            }

            @Override
            public void showTask(final taskboard.model.Task task) {
                // the card is not under test here
            }
        };
    }

    private static JComboBox<?> combo(final Object panel, final String field) throws Exception {
        final Field f = panel.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return (JComboBox<?>) f.get(panel);
    }

    private static void invoke(final Object panel, final String method) throws Exception {
        final var m = panel.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(panel);
    }
}
