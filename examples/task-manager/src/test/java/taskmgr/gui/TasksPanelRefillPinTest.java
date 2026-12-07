package taskmgr.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskmgr.core.TaskManager;

import javax.swing.JComboBox;
import java.lang.reflect.Field;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The filter combos must REPLACE their entries on every refresh — the user saw the duplicates grow. */
class TasksPanelRefillPinTest {

    @TempDir
    Path temp;

    @Test
    void filterCombosDoNotDuplicateOnRepeatedRefresh() throws Exception {
        final TaskManager manager = TaskManager.open(temp);
        final TasksPanel panel = new TasksPanel(manager, stubHost());
        final JComboBox<?> statuses = combo(panel, "statuses");
        invoke(panel, "refresh");
        final int before = statuses.getItemCount();
        assertTrue(before > 0, "the statuses combo is filled by the first refresh");

        statuses.setSelectedIndex(before - 1); // the user picks a status — a refresh fires
        statuses.setSelectedIndex(0);          // and picks back — another refresh

        assertEquals(before, statuses.getItemCount(),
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
            public boolean editTask(final taskmgr.model.Task task) {
                return false;
            }
        };
    }

    private static JComboBox<?> combo(final TasksPanel panel, final String field) throws Exception {
        final Field f = TasksPanel.class.getDeclaredField(field);
        f.setAccessible(true);
        return (JComboBox<?>) f.get(panel);
    }

    private static void invoke(final TasksPanel panel, final String method) throws Exception {
        final var m = TasksPanel.class.getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(panel);
    }
}
