package taskboard.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.TaskManager;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The switch: the current storage closed, the picked one opened, the pick remembered. */
class OpenReplacingPinTest {

    @Test
    void openReplacingClosesCurrentOpensPickedAndRemembers(@TempDir final Path home) {
        final Path a = home.resolve("a");
        final Path b = home.resolve("b");

        final TaskManager first = TaskManager.open(a);
        assertEquals(a, first.folder());

        final TaskManager second = MainWindow.openReplacing(first, b, home);

        assertEquals(b, second.folder(), "the new manager serves the picked folder");
        assertEquals(List.of(b), Databases.load(home), "the pick is remembered");
        // the current storage is CLOSED: its folder can be opened again right away (the lock released)
        final TaskManager reopened = TaskManager.open(a);
        assertEquals(a, reopened.folder());
        reopened.close();
        second.close();
        first.close(); // the second close of an already-closed manager must be safe
    }
}
