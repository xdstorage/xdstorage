package taskboard.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.AppException;
import taskboard.core.DueWindow;
import taskboard.core.TaskInput;
import taskboard.core.TaskManager;
import taskboard.core.TaskSort;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The screens over a real storage, built without a display: what each one shows after a change,
 * and what its actions do. The dialogs are scripted through {@link RecordingHost}.
 */
class ScreensTest {

    @TempDir
    Path temp;

    private TaskManager manager;
    private RecordingHost host;
    private Screens screens;

    @BeforeEach
    void open() {
        manager = TaskManager.open(temp.resolve("data"));
        host = new RecordingHost();
        screens = new Screens(manager, host);
    }

    @AfterEach
    void close() {
        manager.close();
    }

    private static List<String> titles(final List<Task> tasks) {
        return tasks.stream().map(Task::getTitle).toList();
    }

    private List<String> taskTitles() {
        return titles(screens.tasks().rows());
    }

    private List<String> projectNames() {
        return screens.projects().rows().stream().map(Project::getName).toList();
    }

    private List<String> tagNames() {
        return screens.tags().rows().stream().map(Tag::getName).toList();
    }

    /** Late (overdue, Engine, bug, priority 1), Today, Soon, Done — in this order of creation. */
    private void fill() {
        manager.createProject("Engine", null);
        manager.createTask(new TaskInput().setTitle("Late").setProject("Engine").setAddTags("bug")
                .setPriority(1).setDueDate(LocalDate.of(2000, 1, 1)));
        manager.createTask(new TaskInput().setTitle("Today").setDueDate(LocalDate.now()));
        manager.createTask(new TaskInput().setTitle("Soon").setDueDate(LocalDate.now().plusDays(3)));
        manager.createTask(new TaskInput().setTitle("Done").setStatus(TaskStatus.DONE));
    }

    @Test
    @DisplayName("after a storage failure the dialog says when to start the application again")
    void theDialogOfAStorageFailureNamesTheWayOut() {
        final AppException storage = new AppException.Storage("save failed: Index: -1, Size: 1");
        final AppException refusal = new AppException.NotFound("no task #7");

        final String text = MainWindow.failureText("The task could not be saved", storage, true);
        assertTrue(text.startsWith("The task could not be saved:\n" + storage.getMessage()), text);
        assertTrue(text.contains("start the application again"), text);
        assertFalse(MainWindow.failureText("The task could not be saved", storage, false)
                .contains("start the application again"), "a closed storage closes the window instead");
        assertEquals("The task could not be saved:\n" + refusal.getMessage(),
                MainWindow.failureText("The task could not be saved", refusal, true),
                "a refusal is a sentence, not a storage failure");
    }

    @Test
    @DisplayName("a long project name does not push the search field off the filter row")
    void aLongProjectNameLeavesTheSearchFieldOnTheRow() {
        manager.createProject("A project whose name goes on and on, and on, and does not really stop", null);
        final TasksPanel tasks = screens.tasks();
        tasks.refresh();

        final JPanel row = (JPanel) tasks.getComponent(0);
        row.setSize(1108, 200);
        row.doLayout();
        final JTextField search = find(row, JTextField.class);
        final JLabel first = find(row, JLabel.class);
        assertTrue(search.getWidth() >= 120, "the search field keeps a width: " + search.getWidth());
        // on the row of the first label — a flow layout wraps it onto a second line, out of sight
        assertTrue(search.getY() <= first.getY() && search.getY() + search.getHeight() >= first.getY() + first.getHeight(),
                "the search field is at y " + search.getY() + ".." + (search.getY() + search.getHeight())
                        + ", the first label at y " + first.getY() + ".." + (first.getY() + first.getHeight()));
        assertEquals(10, row.getComponents().length, "four labels and boxes, the search label and its field");
    }

    /** The first component of that type under the container. */
    private static <T extends Component> T find(final Container root, final Class<T> type) {
        for (final Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container) {
                final T deeper = find((Container) component, type);
                if (deeper != null) {
                    return deeper;
                }
            }
        }
        return null;
    }

    @Test
    @DisplayName("a change reads every screen again, and the status line counts")
    void everyScreenReadsTheSameStorage() {
        fill();

        screens.changed();

        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());
        assertEquals(List.of("Late"), titles(screens.dashboard().overdue()));
        assertEquals(List.of("Today"), titles(screens.dashboard().dueToday()));
        assertEquals(List.of("Soon"), titles(screens.dashboard().upcoming()));
        assertEquals(List.of("Engine"), projectNames());
        assertEquals(List.of("bug"), tagNames());
        assertEquals("4 tasks — not done: 3 — " + manager.folder(), screens.status());
        assertTrue(host.failures.isEmpty(), String.valueOf(host.failures));

        manager.setTasksStatus(List.of(screens.tasks().rows().get(0).getId()), TaskStatus.DONE);
        screens.changed();
        assertEquals("4 tasks — not done: 2 — " + manager.folder(), screens.status());
        assertEquals(List.of(), titles(screens.dashboard().overdue()));
    }

    @Test
    @DisplayName("the filter lists, the due window, the search and the sort select the same tasks the commands do")
    void theFiltersSortAndSearch() {
        fill();
        final TasksPanel tasks = screens.tasks();
        tasks.refresh();

        assertTrue(tasks.choose("done"));
        assertEquals(List.of("Done"), taskTitles());
        tasks.clearFilters();
        assertTrue(tasks.choose("not done"));
        assertEquals(List.of("Late", "Today", "Soon"), taskTitles());
        tasks.clearFilters();
        assertTrue(tasks.choose("Engine"));
        assertEquals(List.of("Late"), taskTitles());
        tasks.clearFilters();
        assertTrue(tasks.choose("no project"));
        assertEquals(List.of("Today", "Soon", "Done"), taskTitles());
        tasks.clearFilters();
        assertTrue(tasks.choose("bug"));
        assertEquals(List.of("Late"), taskTitles());
        tasks.clearFilters();
        assertFalse(tasks.choose("no such entry"));
        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());

        tasks.chooseDue(DueWindow.OVERDUE);
        assertEquals(List.of("Late"), taskTitles());
        tasks.chooseDue(DueWindow.NONE);
        assertEquals(List.of("Done"), taskTitles());
        tasks.chooseDue(DueWindow.ANY);

        tasks.search("SOON");
        assertEquals(List.of("Soon"), taskTitles());
        tasks.search("");
        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());

        tasks.sortBy(TaskSort.TITLE, false);
        assertEquals(List.of("Done", "Late", "Soon", "Today"), taskTitles());
        tasks.sortBy(TaskSort.TITLE, true);
        assertEquals(List.of("Today", "Soon", "Late", "Done"), taskTitles());
        tasks.sortBy(TaskSort.PRIORITY, false);
        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());
        tasks.sortBy(TaskSort.STATUS, false);
        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());
        assertEquals(TaskSort.STATUS, tasks.sort());
    }

    @Test
    @DisplayName("done and delete act on the selected rows; delete asks first")
    void theActionsActOnTheSelection() {
        fill();
        final TasksPanel tasks = screens.tasks();
        tasks.refresh();

        tasks.done();
        assertTrue(host.failures.isEmpty(), "nothing selected is not an error: " + host.failures);
        assertEquals(TaskStatus.OPEN, manager.tasks(taskboard.core.TaskFilter.ALL, TaskSort.ID, false).get(0).getStatus());

        final RowTable<Task> table = tableOf(tasks);
        table.setRowSelectionInterval(0, 1);
        tasks.done();
        assertEquals(List.of(TaskStatus.DONE, TaskStatus.DONE), manager.tasks(taskboard.core.TaskFilter.ALL,
                TaskSort.ID, false).stream().map(Task::getStatus).toList().subList(0, 2));
        assertEquals(1, host.changes);

        table.setRowSelectionInterval(0, 0);
        host.answer = 0;
        tasks.delete();
        assertEquals(4, manager.tasks(taskboard.core.TaskFilter.ALL, TaskSort.ID, false).size(), "cancelled");
        host.answer = 1;
        tasks.delete();
        assertEquals(3, manager.tasks(taskboard.core.TaskFilter.ALL, TaskSort.ID, false).size());
        assertTrue(host.questions.get(1).contains("Delete \""), host.questions.get(1));
        assertEquals(2, host.changes);
    }

    @Test
    @DisplayName("the search bar speaks the query grammar: the status buckets, the negation, the labels; "
            + "a text it cannot parse stays a plain text search")
    void theSearchBarSpeaksTheQueryGrammar() {
        fill();
        final TasksPanel tasks = screens.tasks();
        tasks.refresh();

        tasks.search("is:done");
        assertEquals(List.of("Done"), taskTitles());
        tasks.search("is:open");
        assertEquals(List.of("Late", "Today", "Soon"), taskTitles());
        tasks.search("is:open -today");
        assertEquals(List.of("Late", "Soon"), taskTitles());
        tasks.search("is:open label:bug");
        assertEquals(List.of("Late"), taskTitles());
        tasks.search("");
        assertEquals(List.of("Late", "Today", "Soon", "Done"), taskTitles());
        tasks.search("unknown:key");
        assertTrue(host.failures.isEmpty(), String.valueOf(host.failures));
    }

    @Test
    @DisplayName("a double-click on a task opens the card — the read view; the editor stays on Edit")
    void theDoubleClickOpensTheCardNotTheEditor() {
        fill();
        final TasksPanel tasks = screens.tasks();
        tasks.refresh();

        final RowTable<Task> table = tableOf(tasks);
        table.setRowSelectionInterval(0, 0);
        tasks.openSelected();
        assertEquals(1, host.shown.size(), "the card saw the selected task");
        assertEquals(table.selected().getId(), host.shown.get(0).getId());
    }

    /** The table inside a screen: the view of its scroll pane. */
    @SuppressWarnings("unchecked")
    private static <T> RowTable<T> tableOf(final java.awt.Container screen) {
        for (final java.awt.Component component : screen.getComponents()) {
            if (component instanceof javax.swing.JScrollPane scroll) {
                return (RowTable<T>) scroll.getViewport().getView();
            }
        }
        throw new AssertionError("no table in " + screen.getClass().getSimpleName());
    }

    @Test
    @DisplayName("a project is created, asked for again when its name is taken, renamed, deleted when confirmed")
    void aProjectsLife() {
        host.answers.add(new String[] {"Engine", "The engine"});
        screens.projects().create();
        screens.projects().refresh();
        assertEquals(List.of("Engine"), projectNames());
        assertEquals(1, host.changes);

        host.answers.add(new String[] {"Engine", ""});
        host.answers.add(new String[] {"Docs", "Second"});
        screens.projects().create();
        screens.projects().refresh();
        final long engine = manager.projectNamed("Engine").getId();
        assertEquals(List.of("Docs", "Engine"), projectNames());
        assertEquals("a project named 'Engine' exists already (#" + engine + ")", host.problemsShown.get(2));
        assertEquals(2, host.changes, "the refused attempt announced no change");

        host.answers.add(null);
        screens.projects().create();
        assertEquals(2, manager.projects().size(), "a cancelled dialog creates nothing");

        screens.projects().select(1);
        host.answers.add(new String[] {"Engine 2", "renamed"});
        screens.projects().edit();
        assertEquals("Engine 2", manager.project(engine).getName());
        assertEquals("renamed", manager.project(engine).getDescription());
        // what a change does in the window: every screen reads the storage again, and a
        // refreshed table selects nothing — the user clicks the row again
        screens.projects().refresh();
        assertNull(tableOf(screens.projects()).selected());
        screens.projects().select(1);

        host.answer = 0;
        screens.projects().delete();
        assertEquals(2, manager.projects().size(), "cancelled");
        host.answer = 1;
        screens.projects().delete();
        assertNull(manager.projectNamed("Engine 2"));
        assertEquals(4, host.changes);
        assertTrue(host.questions.get(1).contains("Delete project \"Engine 2\"? This cannot be undone."),
                host.questions.get(1));
    }

    @Test
    @DisplayName("a project that holds tasks says so before it takes them along")
    void aProjectWithTasksAsks() {
        final Project project = manager.createProject("Engine", null);
        final Task task = manager.createTask(new TaskInput().setTitle("a").setProject("Engine"));
        screens.projects().refresh();
        screens.projects().select(0);

        host.answer = 1;
        screens.projects().delete();

        assertTrue(host.questions.get(0).contains("and its 1 task(s)?"), host.questions.get(0));
        assertNull(manager.projectNamed("Engine"));
        assertThrows(AppException.NotFound.class, () -> manager.task(task.getId()));
    }

    @Test
    @DisplayName("a tag is created, renamed with its color, and deleted saying how many tasks carried it")
    void aTagsLife() {
        manager.createTask(new TaskInput().setTitle("a").setAddTags("bug"));
        host.answers.add(new String[] {"docs", "#112233"});
        screens.tags().create();
        screens.tags().refresh();
        assertEquals(List.of("bug", "docs"), tagNames());
        assertEquals("#112233", manager.tag("docs").getColor());

        screens.tags().select(1);
        host.answers.add(new String[] {"documentation", "#00AA00"});
        screens.tags().edit();
        screens.tags().refresh();
        assertEquals(List.of("bug", "documentation"), tagNames());
        assertEquals("#00AA00", manager.tag("documentation").getColor());

        screens.tags().select(0);
        host.answer = 1;
        screens.tags().delete();
        screens.tags().refresh();
        assertTrue(host.questions.get(0).contains("It is removed from 1 task(s); the tasks stay."), host.questions.get(0));
        assertEquals(List.of("documentation"), tagNames());
        assertEquals(3, host.changes);
    }

    @Test
    @DisplayName("when the storage is closed, the refresh stops after one failure")
    void aClosedStorageStopsTheRefresh() {
        manager.close();

        screens.changed();

        assertEquals(1, host.failures.size(), String.valueOf(host.failures));
        assertTrue(host.failures.get(0).startsWith("The board could not be read: the storage is closed"),
                host.failures.get(0));
        assertEquals("", screens.status());
    }
}
