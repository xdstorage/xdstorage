package taskmgr.gui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taskmgr.core.AppException;
import taskmgr.core.TaskManager;
import taskmgr.model.Task;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * The window: the {@linkplain Screens four screens} over one {@link TaskManager}, opened once
 * and shared, behind a row of buttons. Every storage call runs on the event thread and goes
 * through {@link #guarded}: an error becomes a dialog, never a closed window.
 */
final class MainWindow extends JFrame implements Host {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = LoggerFactory.getLogger(MainWindow.class);

    private final TaskManager manager;
    private final Runnable onClose;
    private final Screens screens;
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JLabel status = new JLabel();

    MainWindow(final TaskManager manager, final Runnable onClose) {
        super("Task Manager — " + manager.folder());
        this.manager = manager;
        this.onClose = onClose;
        screens = new Screens(manager, this);
        for (final Screens.Screen screen : Screens.Screen.values()) {
            content.add(panel(screen), screen.name());
        }

        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        final ButtonGroup group = new ButtonGroup();
        final JToggleButton first = screenButton(bar, group, "Tasks", Screens.Screen.TASKS);
        screenButton(bar, group, "Dashboard", Screens.Screen.DASHBOARD);
        screenButton(bar, group, "Projects", Screens.Screen.PROJECTS);
        screenButton(bar, group, "Tags", Screens.Screen.TAGS);

        setLayout(new BorderLayout());
        add(bar, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
        add(status, BorderLayout.SOUTH);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                close();
            }
        });
        setSize(1120, 720);
        setLocationByPlatform(true);
        setJMenuBar(menu());
        first.setSelected(true);
        changed();
    }

    private Component panel(final Screens.Screen screen) {
        return switch (screen) {
            case TASKS -> screens.tasks();
            case DASHBOARD -> screens.dashboard();
            case PROJECTS -> screens.projects();
            case TAGS -> screens.tags();
        };
    }

    private JToggleButton screenButton(final JPanel bar, final ButtonGroup group, final String label,
                                       final Screens.Screen screen) {
        final JToggleButton button = new JToggleButton(label);
        group.add(button);
        button.addActionListener(event -> {
            cards.show(content, screen.name());
            screens.show(screen);
        });
        bar.add(button);
        return button;
    }

    /** Closes the storage, then the window. */
    private void close() {
        try {
            manager.close();
        } catch (final RuntimeException e) {
            LOG.error("the storage could not be closed", e);
        } finally {
            onClose.run();
            dispose();
        }
    }

    // ---------------------------------------------------------------- Host

    @Override
    public void guarded(final String what, final Runnable action) {
        try {
            action.run();
        } catch (final AppException e) {
            if (e.code() == AppException.Code.STORAGE && manager.isClosed()) {
                JOptionPane.showMessageDialog(this, what + ":\n" + e.getMessage()
                        + "\nThe window closes — `task-manager inspect` looks at the folder without opening it.",
                        "Task Manager", JOptionPane.ERROR_MESSAGE);
                close();
                return;
            }
            JOptionPane.showMessageDialog(this, failureText(what, e, !manager.isClosed()), "Task Manager",
                    JOptionPane.ERROR_MESSAGE);
        } catch (final RuntimeException e) {
            LOG.error(what, e);
            JOptionPane.showMessageDialog(this, what + ":\n" + e, "Task Manager — internal error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * What the error dialog of a failure says. After a storage failure the service has reopened
     * the storage — but an instance living in the process the failure happened in may keep
     * answering from what it held (docs/tasks/2.3.0/05, the findings), while a new process reads
     * the folder from its files. The dialog says so.
     *
     * @param storageOpen whether the storage could be reopened — {@code false} when the window
     *                    closes instead
     */
    static String failureText(final String what, final AppException failure, final boolean storageOpen) {
        final String text = what + ":\n" + failure.getMessage();
        if (failure.code() != AppException.Code.STORAGE || !storageOpen) {
            return text;
        }
        return text + "\nThe storage was reopened. When an error repeats, close the window and"
                + " start the application again — a new process reads the folder from its files.";
    }

    @Override
    public void changed() {
        screens.changed();
        status.setText(screens.status());
    }

    @Override
    public String[] ask(final String title, final String[] labels, final String[] initial, final String problem) {
        return ItemDialog.show(this, title, labels, initial, problem);
    }

    @Override
    public int choose(final String title, final String message, final String[] options) {
        return JOptionPane.showOptionDialog(this, message, title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
    }

    @Override
    public boolean editTask(final Task task) {
        return TaskDialog.show(this, manager, task);
    }

    /** The database menu: switching to another folder without leaving the application. */
    private javax.swing.JMenuBar menu() {
        final javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
        final javax.swing.JMenu database = new javax.swing.JMenu("Database");
        final javax.swing.JMenuItem switchItem = new javax.swing.JMenuItem("Switch database\u2026");
        switchItem.addActionListener(event -> switchDatabase());
        database.add(switchItem);
        bar.add(database);
        return bar;
    }

    /** The pick, the close of the current storage, the open of the picked one, the new window. */
    private void switchDatabase() {
        final java.nio.file.Path picked = DatabasePicker.pick(Databases.home(), manager.folder());
        if (picked == null || picked.equals(manager.folder())) {
            return;
        }
        final TaskManager next;
        try {
            next = openReplacing(manager, picked, Databases.home());
        } catch (final RuntimeException e) {
            javax.swing.JOptionPane.showMessageDialog(this,
                    "Cannot open " + picked + ": " + e.getMessage() + "\nThe current database was closed \u2014 the application exits; start it again to pick another database.",
                    "Switch failed", javax.swing.JOptionPane.ERROR_MESSAGE);
            onClose.run();
            dispose();
            return;
        }
        javax.swing.SwingUtilities.invokeLater(() -> new MainWindow(next, onClose).setVisible(true));
        dispose();
    }

    /** Closes the current storage, opens the picked folder, remembers the pick. */
    static TaskManager openReplacing(final TaskManager current, final java.nio.file.Path picked,
                                     final java.nio.file.Path home) {
        current.close();
        final TaskManager next = TaskManager.open(picked);
        Databases.remember(home, picked);
        return next;
    }
}
