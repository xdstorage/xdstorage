package taskboard.gui;

import taskboard.core.Dashboard;
import taskboard.core.TaskManager;

/**
 * The five screens over one storage and what ties them together: showing a screen refreshes it,
 * a change refreshes every one. A plain object, so it builds and tests without a display — the
 * {@link MainWindow} is the frame around it.
 */
final class Screens {

    private final TaskManager manager;
    private final Host host;
    private final BoardPanel board;
    private final TasksPanel tasks;
    private final DashboardPanel dashboard;
    private final ProjectsPanel projects;
    private final TagsPanel tags;

    Screens(final TaskManager manager, final Host host) {
        this(manager, host, null);
    }

    Screens(final TaskManager manager, final Host host, final java.nio.file.Path settingsHome) {
        this.manager = manager;
        this.host = host;
        board = new BoardPanel(manager, host, settingsHome);
        tasks = new TasksPanel(manager, host);
        dashboard = new DashboardPanel(manager, host);
        projects = new ProjectsPanel(manager, host);
        tags = new TagsPanel(manager, host);
    }

    BoardPanel board() {
        return board;
    }

    TasksPanel tasks() {
        return tasks;
    }

    DashboardPanel dashboard() {
        return dashboard;
    }

    ProjectsPanel projects() {
        return projects;
    }

    TagsPanel tags() {
        return tags;
    }

    /** Reads the storage for the screen that is shown. */
    void show(final Screen screen) {
        switch (screen) {
            case BOARD -> board.refresh();
            case TASKS -> tasks.refresh();
            case DASHBOARD -> dashboard.refresh();
            case PROJECTS -> projects.refresh();
            case TAGS -> tags.refresh();
        }
    }

    /**
     * Something changed: every screen reads the storage again. When the first read found the
     * storage closed (it closes after a failure it could not recover from), the rest is skipped —
     * one error dialog, not five.
     */
    void changed() {
        board.refresh();
        if (manager.isClosed()) {
            return;
        }
        tasks.refresh();
        dashboard.refresh();
        projects.refresh();
        tags.refresh();
    }

    /** The line under the screens: how many tasks, how many of them not done, where they live. */
    String status() {
        final Dashboard counts = dashboard.last();
        if (counts == null) {
            return "";
        }
        return counts.total() + " tasks — not done: " + counts.active() + " — " + manager.folder();
    }

    /** The screens of the window, the first one the one the window opens on. */
    enum Screen {
        BOARD, TASKS, DASHBOARD, PROJECTS, TAGS
    }
}
