package taskboard.gui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taskboard.core.AppException;
import taskboard.core.TaskManager;
import taskboard.model.Task;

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
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * The window: the {@linkplain Screens five screens} over one {@link TaskManager} — the board
 * first — opened once and shared, behind a row of buttons. Every storage call runs on the event
 * thread and goes through {@link #guarded}: an error becomes a dialog, never a closed window.
 */
final class MainWindow extends JFrame implements Host {

    private static final long serialVersionUID = 1L;

    private static final Logger LOG = LoggerFactory.getLogger(MainWindow.class);

    /** The content of the window at the least: four cards in a row. */
    private static final int LEAST_WIDTH = 1280;
    /** The content of the window at the most: six cards in a row. */
    private static final int WIDEST = 1920;
    /** What the five lines of one row of cards each take, with the parts of the window around them. */
    private static final int HEIGHT = 860;

    private final TaskManager manager;
    private final Runnable onClose;
    private final Screens screens;
    private final JPanel body;
    private final JLabel status = new JLabel();
    /** The remembered window size — what the window opens at and closes by saving. */
    private final Settings settings = Settings.load(Databases.home());

    MainWindow(final TaskManager manager, final Runnable onClose) {
        super("Task Board — " + manager.folder());
        this.manager = manager;
        this.onClose = onClose;
        screens = new Screens(manager, this, Databases.home());
        body = body(screens, status);
        // The size is the content's, not the frame's: what the decorations take is left to the window
        // manager, and the content keeps the size it was given.
        final Rectangle room = screen();
        body.setPreferredSize(contentSize(room.width, room.height));
        setLayout(new BorderLayout());
        add(body, BorderLayout.CENTER);
        pack();
        // the size the window was last closed at, when it still fits the screen
        final int rememberedWidth = settings.getInt("window.width", 0);
        final int rememberedHeight = settings.getInt("window.height", 0);
        if (rememberedWidth > 0 && rememberedHeight > 0
                && rememberedWidth <= room.width && rememberedHeight <= room.height) {
            setSize(rememberedWidth, rememberedHeight);
        }
        if (getWidth() > room.width || getHeight() > room.height) {
            setSize(Math.min(getWidth(), room.width), Math.min(getHeight(), room.height));
        }
        setLocationByPlatform(true);
        setJMenuBar(menu());
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                close();
            }
        });
        changed();
    }

    /**
     * The size of the window's content on a screen: half of the screen's width — not less than
     * {@code 1280}, four cards in a row, and not more than {@code 1920}, six — and {@code 860} high,
     * what the five lines of one row of cards each take with the parts of the window around them.
     * A screen that has less gives what it has; the board scrolls then.
     */
    static Dimension contentSize(final int screenWidth, final int screenHeight) {
        final int width = Math.min(screenWidth, Math.max(LEAST_WIDTH, Math.min(WIDEST, screenWidth / 2)));
        return new Dimension(width, Math.min(HEIGHT, screenHeight));
    }

    /** The part of the screen a window may take: the task bar is left out. */
    private static Rectangle screen() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    }

    /**
     * What the frame shows: the row of the screen buttons over the screens, and the status line
     * under them. It is built apart from the frame, so it takes no display to build it.
     */
    static JPanel body(final Screens screens, final JLabel status) {
        final CardLayout cards = new CardLayout();
        final JPanel content = new JPanel(cards);
        for (final Screens.Screen screen : Screens.Screen.values()) {
            content.add(panel(screens, screen), screen.name());
        }

        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        final ButtonGroup group = new ButtonGroup();
        final JToggleButton first = screenButton(screens, cards, content, bar, group, "Board", Screens.Screen.BOARD);
        screenButton(screens, cards, content, bar, group, "Tasks", Screens.Screen.TASKS);
        screenButton(screens, cards, content, bar, group, "Dashboard", Screens.Screen.DASHBOARD);
        screenButton(screens, cards, content, bar, group, "Projects", Screens.Screen.PROJECTS);
        screenButton(screens, cards, content, bar, group, "Tags", Screens.Screen.TAGS);
        first.setSelected(true);

        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
        final JPanel body = new JPanel(new BorderLayout());
        body.add(bar, BorderLayout.NORTH);
        body.add(content, BorderLayout.CENTER);
        body.add(status, BorderLayout.SOUTH);
        return body;
    }

    private static Component panel(final Screens screens, final Screens.Screen screen) {
        return switch (screen) {
            case BOARD -> screens.board();
            case TASKS -> screens.tasks();
            case DASHBOARD -> screens.dashboard();
            case PROJECTS -> screens.projects();
            case TAGS -> screens.tags();
        };
    }

    private static JToggleButton screenButton(final Screens screens, final CardLayout cards, final JPanel content,
                                              final JPanel bar, final ButtonGroup group, final String label,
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

    /** Closes the storage, then the window — remembering the size on the way out. */
    private void close() {
        settings.setInt("window.width", getWidth());
        settings.setInt("window.height", getHeight());
        settings.save(Databases.home());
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
                        + "\nThe window closes — `task-board inspect` looks at the folder without opening it.",
                        "Task Board", JOptionPane.ERROR_MESSAGE);
                close();
                return;
            }
            JOptionPane.showMessageDialog(this, failureText(what, e, !manager.isClosed()), "Task Board",
                    JOptionPane.ERROR_MESSAGE);
        } catch (final RuntimeException e) {
            LOG.error(what, e);
            JOptionPane.showMessageDialog(this, what + ":\n" + e, "Task Board — internal error",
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

    @Override
    public void showTask(final Task task) {
        if (task == null) {
            return;
        }
        TaskCard.show(this, task, () -> {
            if (editTask(task)) {
                changed();
            }
        });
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
