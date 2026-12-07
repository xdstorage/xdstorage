package taskboard.gui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taskboard.core.TaskManager;

import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/**
 * The window of the application: {@code task-board gui}. Opens the data folder, shows the
 * {@link MainWindow}, and returns when the window closes — the thread of the command waits for
 * that, so the process lives as long as the window.
 */
public final class Gui {

    private static final Logger LOG = LoggerFactory.getLogger(Gui.class);

    /** The exit status when the window could not be shown. */
    private static final int FAILED = 4;

    private Gui() {
    }

    /**
     * Opens the window on the data folder.
     *
     * @param folder the data folder; created when it does not exist
     * @return the exit status: 0, or {@code 4} when the window could not be shown
     * @throws taskboard.core.AppException.InUse   when another process holds the folder
     * @throws taskboard.core.AppException.Storage when the folder cannot be opened
     */
    public static int launch(final Path folder) {
        try (TaskManager manager = TaskManager.open(folder)) {
            final CountDownLatch closed = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> new MainWindow(manager, closed::countDown).setVisible(true));
            closed.await();
            return 0;
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return FAILED;
        } catch (final InvocationTargetException e) {
            LOG.error("the window could not be opened", e.getTargetException());
            return FAILED;
        }
    }
}
