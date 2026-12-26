package taskboard.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The storage layer against the real engine, in a temporary folder: every operation, every
 * foreign-key sequence, and the rule that a refusal changes nothing.
 */
class TaskManagerTest {

    @TempDir
    Path tmp;

    private Path folder;
    private TaskManager tm;

    @BeforeEach
    void open() {
        folder = tmp.resolve("data");
        tm = TaskManager.open(folder);
    }

    @AfterEach
    void close() {
        tm.close();
    }

    private static TaskInput input(final String title) {
        return new TaskInput().setTitle(title);
    }

    private static List<Long> ids(final List<Task> tasks) {
        return tasks.stream().map(Task::getId).toList();
    }

    private static List<String> tagNames(final Task task) {
        return task.getTags().stream().map(Tag::getName).sorted().toList();
    }

    private void reopen() {
        tm.close();
        tm = TaskManager.open(folder);
    }

    @Test
    @DisplayName("projects: created, found by name, renamed, listed by name, refused on a duplicate name")
    void projects() {
        final Project zeta = tm.createProject("Zeta", "last");
        final Project alpha = tm.createProject("alpha", "  ");
        assertNull(alpha.getDescription(), "a blank description is no description");
        assertNotNull(alpha.getCreatedAt());

        assertEquals(List.of("alpha", "Zeta"), tm.projects().stream().map(Project::getName).toList(),
                "projects are listed by name, ignoring case");
        assertEquals("last", tm.project(zeta.getId()).getDescription());

        final AppException.Conflict duplicate = assertThrows(AppException.Conflict.class,
                () -> tm.createProject("Zeta", null));
        assertEquals(AppException.Code.CONFLICT, duplicate.code());
        assertEquals(3, duplicate.exitCode());

        final Project renamed = tm.updateProject(alpha.getId(), "Alpha", "first");
        assertEquals("Alpha", renamed.getName());
        assertEquals("first", renamed.getDescription());
        assertEquals(2, tm.projects().size(), "a rename is not a new project");

        assertThrows(AppException.Conflict.class, () -> tm.updateProject(alpha.getId(), "Zeta", null));
        assertEquals("Alpha", tm.project(alpha.getId()).getName(), "the refused rename changed nothing");
        assertThrows(AppException.Validation.class, () -> tm.createProject("   ", null));
        assertThrows(AppException.NotFound.class, () -> tm.project(999L));
    }

    @Test
    @DisplayName("a task joins its project through the project's collection and survives a reopen")
    void taskJoinsProject() {
        final Project project = tm.createProject("xdstorage", null);
        final Task task = tm.createTask(input("write the guide").setProject("xdstorage"));

        assertNotNull(task.getId(), "the id is assigned by the cascade through the project");
        assertEquals("xdstorage", task.getParent().getName(), "the snapshot is hydrated");
        assertEquals(TaskStatus.OPEN, task.getStatus());
        assertEquals(Task.DEFAULT_PRIORITY, task.getPriority());
        assertNotNull(task.getCreatedAt());

        reopen();

        final Task loaded = tm.task(task.getId());
        assertEquals("write the guide", loaded.getTitle());
        assertEquals("xdstorage", loaded.getParent().getName(), "the parent is filled in after the reopen");
        assertEquals(List.of(task.getId()), ids(tm.project(project.getId()).getTasks()),
                "the project holds the task after the reopen");
        assertEquals(List.of(task.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), project.getId(), null, null, null, null), TaskSort.ID, false)));
    }

    @Test
    @DisplayName("a task is found by the project's id as well as by its name; an unknown project refuses")
    void projectReferenceByIdOrName() {
        final Project project = tm.createProject("xdstorage", null);
        final Task byId = tm.createTask(input("a").setProject(String.valueOf(project.getId())));
        assertEquals(project.getId(), byId.getParent().getId());

        final AppException.NotFound unknown = assertThrows(AppException.NotFound.class,
                () -> tm.createTask(input("b").setProject("no such project")));
        assertEquals(AppException.Code.NOT_FOUND, unknown.code());
        assertEquals(1, tm.tasks(TaskFilter.ALL, TaskSort.ID, false).size(), "the refused task was not created");
    }

    @Test
    @DisplayName("tasks are created in one transaction: one bad input, nothing created")
    void bulkCreateIsAtomic() {
        tm.createProject("xdstorage", null);
        final TaskInput bad = input("orphan").setProject("nowhere");
        assertThrows(AppException.NotFound.class,
                () -> tm.createTasks(List.of(input("first"), input("second").setProject("xdstorage"), bad)));
        assertTrue(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).isEmpty());

        final List<Task> created = tm.createTasks(List.of(
                input("first").setPriority(1),
                input("second").setProject("xdstorage").setDueDate(LocalDate.of(2030, 1, 5)),
                input("third").setStatus(TaskStatus.DRAFT)));
        assertEquals(List.of("first", "second", "third"), created.stream().map(Task::getTitle).toList());
        assertEquals(TaskStatus.DRAFT, created.get(2).getStatus());
        assertEquals(TaskStatus.OPEN, created.get(0).getStatus(), "the default status");
        assertThrows(AppException.Validation.class, () -> tm.createTask(input(" ")));
        assertThrows(AppException.Validation.class, () -> tm.createTask(input("x").setPriority(6)));
        assertThrows(AppException.Usage.class, () -> tm.createTasks(List.of()));
    }

    @Test
    @DisplayName("a task moves to another project and can be detached — both sides stay in step")
    void taskMovesAndDetaches() {
        final Project from = tm.createProject("from", null);
        final Project to = tm.createProject("to", null);
        final Task task = tm.createTask(input("movable").setProject("from").setAddTags("keep"));
        tm.createTask(input("stays").setProject("from"));

        final Task moved = tm.updateTask(task.getId(), new TaskInput().setProject("to"));
        assertEquals("to", moved.getParent().getName());
        assertEquals(List.of("keep"), tagNames(moved), "a move keeps the tags");

        reopen();

        assertEquals("to", tm.task(task.getId()).getParent().getName(), "the move survives the reopen");
        assertEquals(List.of("stays"), tm.project(from.getId()).getTasks().stream().map(Task::getTitle).toList(),
                "the old project no longer holds the task");
        assertEquals("movable", tm.project(to.getId()).getTasks().get(0).getTitle(), "the new one does");

        final Task detached = tm.updateTask(task.getId(), new TaskInput().setProject(null));
        assertNull(detached.getParent());
        reopen();
        assertNull(tm.task(task.getId()).getParent());
        assertTrue(tm.project(to.getId()).getTasks().isEmpty());

        final Task rejoined = tm.updateTask(task.getId(), new TaskInput().setProject("from"));
        assertEquals("from", rejoined.getParent().getName(), "a detached task joins again");
        assertEquals(Set.of("stays", "movable"), tm.project(from.getId()).getTasks().stream()
                .map(Task::getTitle).collect(Collectors.toSet()), "the old project takes it back");
    }

    @Test
    @DisplayName("a project a task moved into and then out of can be deleted — the move-made pair does not outlive the detach")
    void deleteProjectAfterATaskMovedOut() {
        final Project p = tm.createProject("p", null);
        // the task is created without a project — as a bulk creation leaves it
        final Task task = tm.createTasks(List.of(input("movable"))).get(0);
        reopen();

        // the task moves into p, then out of it — each its own transaction, as the CLI runs them
        tm.updateTask(task.getId(), new TaskInput().setProject("p"));
        reopen();
        tm.updateTask(task.getId(), new TaskInput().setProject(null));
        reopen();

        // p holds nothing now; deleting it must not be refused by the pair the move made
        tm.deleteProject(p.getId(), false);

        reopen();
        assertTrue(tm.projects().isEmpty());
        assertNull(tm.task(task.getId()).getParent(), "the task stays where the detach left it");
    }

    @Test
    @DisplayName("tasks created together share one new tag — in a project too, where nothing is saved until the end")
    void bulkCreateSharesANewTag() {
        tm.createProject("p", null);

        final List<Task> inProject = tm.createTasks(List.of(
                input("e").setProject("p").setAddTags("two"),
                input("f").setProject("p").setAddTags("two")));
        final Task loose = tm.createTask(input("g").setAddTags("two"));

        assertEquals(List.of("two"), tm.tags().stream().map(Tag::getName).toList(), "one tag, not one per task");
        assertEquals(1, tm.tags().size());
        assertEquals(Map.of(tm.tags().get(0).getId(), 3L), tm.tagUsage());
        assertEquals(List.of(tm.tags().get(0).getId()), loose.getTags().stream().map(Tag::getId).toList());
        assertThrows(AppException.Conflict.class, () -> tm.createTag("two", null));
        reopen();
        assertEquals(1, tm.tags().size(), "still one after a reopen");
    }

    @Test
    @DisplayName("the first tag of a storage can be created through a task after a reopen")
    void theFirstTagAfterAReopen() {
        tm.createTask(input("a"));

        reopen();
        final Task task = tm.createTask(input("b").setAddTags("bug"));

        reopen();
        assertEquals(1, tm.tags().size(), "one tag after a reopen");
        assertEquals("bug", tm.task(task.getId()).getTags().get(0).getName());
        assertEquals(Map.of(tm.tags().get(0).getId(), 1L), tm.tagUsage());
    }

    @Test
    @DisplayName("every operation works as the first one after a reopen — the way one process per command runs")
    void everyOperationAsTheFirstAfterAReopen() {
        final Project project = tm.createProject("p", "keep");
        final Tag bug = tm.createTag("bug", null);
        final Task first = tm.createTask(input("a").setProject("p").setAddTags("docs"));

        reopen();
        assertEquals(project.getId(), tm.projectNamed("p").getId());
        final Task second = tm.createTask(input("b").setProject("p").setAddTags("docs", "bug"));

        reopen();
        tm.updateTask(second.getId(), new TaskInput().setTitle("B").setStatus(TaskStatus.WIP)
                .setPriority(1).setAddTags("late").setRemoveTags("bug"));

        reopen();
        tm.setTasksStatus(List.of(first.getId(), second.getId()), TaskStatus.DONE);

        reopen();
        tm.createTasks(List.of(input("c").setProject("p").setAddTags("fresh"),
                input("d").setProject("p").setAddTags("fresh")));

        reopen();
        tm.updateProject(project.getId(), "Prod", "renamed");
        tm.updateTag(bug.getId(), "defect", "#FF0000");

        reopen();
        tm.deleteTasks(List.of(first.getId()));
        tm.deleteTag(tm.tags().stream().filter(t -> t.getName().equals("late")).findFirst().orElseThrow().getId());

        reopen();
        tm.deleteProject(project.getId(), true);

        reopen();
        assertTrue(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).isEmpty());
        assertTrue(tm.projects().isEmpty());
        assertEquals(List.of("defect", "docs", "fresh"), tm.tags().stream().map(Tag::getName).toList(),
                "the tags outlive their tasks; none was created twice");
    }

    @Test
    @DisplayName("a task is edited field by field; a field that is not set keeps its value")
    void taskIsEdited() {
        final Task task = tm.createTask(input("old title").setDescription("old description")
                .setDueDate(LocalDate.of(2030, 1, 1)));

        final Task renamed = tm.updateTask(task.getId(), new TaskInput().setTitle("new title"));
        assertEquals("new title", renamed.getTitle());
        assertEquals("old description", renamed.getDescription(), "not set, not changed");
        assertEquals(TaskStatus.OPEN, renamed.getStatus(), "not set, not changed");
        assertEquals(LocalDate.of(2030, 1, 1), renamed.getDueDate(), "not set, not changed");

        final Task edited = tm.updateTask(task.getId(), new TaskInput()
                .setDescription("")
                .setStatus(TaskStatus.WIP)
                .setPriority(1)
                .setDueDate(null));
        assertNull(edited.getDescription(), "a blank description clears it");
        assertEquals(TaskStatus.WIP, edited.getStatus());
        assertEquals(1, edited.getPriority());
        assertNull(edited.getDueDate(), "a null due date clears it");
        assertFalse(edited.getUpdatedAt().isBefore(edited.getCreatedAt()), "the change is stamped");

        reopen();
        final Task loaded = tm.task(task.getId());
        assertEquals("new title", loaded.getTitle());
        assertNull(loaded.getDescription());
        assertNull(loaded.getDueDate());
        assertEquals(TaskStatus.WIP, loaded.getStatus());

        assertThrows(AppException.Usage.class, () -> tm.updateTask(task.getId(), new TaskInput()));
        assertThrows(AppException.Validation.class,
                () -> tm.updateTask(task.getId(), new TaskInput().setTitle("  ")));
        assertThrows(AppException.NotFound.class, () -> tm.updateTask(999L, new TaskInput().setTitle("x")));
        assertThrows(AppException.NotFound.class, () -> tm.task(999L));
    }

    @Test
    @DisplayName("tags: created on demand, attached once, detached by name, renamed")
    void tags() {
        final Project project = tm.createProject("p", null);
        tm.createTag("bug", "#FF0000");

        final Task task = tm.createTask(input("a").setProject("p").setAddTags("bug", "docs", "docs"));
        assertEquals(List.of("bug", "docs"), tagNames(task), "a tag is attached once");
        assertEquals("#FF0000", task.getTags().stream().filter(t -> t.getName().equals("bug")).findFirst()
                .orElseThrow().getColor(), "the snapshot carries the tag's fields");

        final Task detached = tm.updateTask(task.getId(), new TaskInput().setAddTags("urgent").setRemoveTags("bug"));
        assertEquals(List.of("docs", "urgent"), tagNames(detached));

        final Tag docs = tm.tags().get(1);
        assertEquals("docs", docs.getName());
        tm.updateTag(docs.getId(), "documentation", "#00AA00");
        reopen();

        final Task loaded = tm.task(task.getId());
        assertEquals(List.of("documentation", "urgent"), tagNames(loaded), "the rename reaches the tasks");
        assertEquals("#00AA00", loaded.getTags().stream().filter(t -> t.getName().equals("documentation"))
                .findFirst().orElseThrow().getColor());
        assertEquals(List.of("bug", "documentation", "urgent"), tm.tags().stream().map(Tag::getName).toList(),
                "the detached tag still exists — it was detached, not deleted");

        assertThrows(AppException.Conflict.class, () -> tm.createTag("urgent", null));
        assertThrows(AppException.Conflict.class, () -> tm.updateTag(docs.getId(), "urgent", null));
        assertThrows(AppException.Validation.class, () -> tm.createTag("red", "red"));
        assertThrows(AppException.Validation.class, () -> tm.createTag(" ", null));
        assertThrows(AppException.NotFound.class, () -> tm.deleteTag(999L));
        assertEquals(project.getId(), loaded.getParent().getId());
    }

    @Test
    @DisplayName("deleting a tag detaches it from every task first")
    void deleteTag() {
        tm.createTask(input("a").setAddTags("bug", "docs"));
        tm.createTask(input("b").setAddTags("bug"));
        tm.createTask(input("c"));

        final long bug = tm.tags().stream().filter(t -> t.getName().equals("bug")).findFirst().orElseThrow().getId();
        tm.deleteTag(bug);

        reopen();
        assertEquals(List.of("docs"), tm.tags().stream().map(Tag::getName).toList());
        assertEquals(List.of("docs"), tagNames(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).get(0)));
        assertTrue(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).get(1).getTags().isEmpty());
    }

    @Test
    @DisplayName("deleting tasks detaches them from their tags and their project first")
    void deleteTasks() {
        final Project project = tm.createProject("p", null);
        final Task first = tm.createTask(input("a").setProject("p").setAddTags("bug"));
        final Task second = tm.createTask(input("b").setProject("p"));
        final Task third = tm.createTask(input("c").setAddTags("bug"));

        tm.deleteTasks(List.of(first.getId(), third.getId()));

        reopen();
        assertEquals(List.of(second.getId()), ids(tm.project(project.getId()).getTasks()));
        assertEquals(List.of(second.getId()), ids(tm.tasks(TaskFilter.ALL, TaskSort.ID, false)));
        assertEquals(1, tm.tags().size(), "the tag stays — nothing refers to it now");
        assertEquals(Map.of(1L, 0L), tm.tagUsage());

        tm.deleteTag(tm.tags().get(0).getId());
        assertTrue(tm.tags().isEmpty(), "an unreferenced tag deletes cleanly");

        final AppException.NotFound missing = assertThrows(AppException.NotFound.class,
                () -> tm.deleteTasks(List.of(second.getId(), 999L)));
        assertEquals(AppException.Code.NOT_FOUND, missing.code());
        assertEquals(List.of(second.getId()), ids(tm.tasks(TaskFilter.ALL, TaskSort.ID, false)),
                "the refused bulk delete deleted nothing");
        assertThrows(AppException.Usage.class, () -> tm.deleteTasks(List.of()));
    }

    @Test
    @DisplayName("a project that holds tasks is not deleted without --delete-tasks; the refusal changes nothing")
    void deleteProject() {
        final Project project = tm.createProject("p", "keep me");
        final Task task = tm.createTask(input("a").setProject("p").setAddTags("bug"));
        final Project empty = tm.createProject("empty", null);

        final AppException.Conflict refused = assertThrows(AppException.Conflict.class,
                () -> tm.deleteProject(project.getId(), false));
        assertTrue(refused.getMessage().contains("--delete-tasks"), refused.getMessage());

        // the refusal came before the first write: the storage is exactly as it was
        assertEquals("p", tm.project(project.getId()).getName());
        assertEquals(List.of(task.getId()), ids(tm.project(project.getId()).getTasks()));
        assertEquals(List.of("a"), tm.tasks(TaskFilter.ALL, TaskSort.ID, false).stream()
                .map(Task::getTitle).toList());
        assertEquals(List.of("p"), tm.projects().stream().filter(p -> !p.getName().equals("empty"))
                .map(Project::getName).toList(), "the project is still found");

        tm.deleteProject(empty.getId(), false);
        tm.deleteProject(project.getId(), true);

        reopen();
        assertTrue(tm.projects().isEmpty());
        assertTrue(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).isEmpty());
        assertEquals(1, tm.tags().size(), "the task's tag outlives the task");
        assertThrows(AppException.NotFound.class, () -> tm.deleteProject(project.getId(), true));
    }

    @Test
    @DisplayName("a task that was moved or detached is deleted like any other; so are its former and its new project")
    void deleteAfterAMove() {
        final Project a = tm.createProject("a", null);
        final Project b = tm.createProject("b", null);
        final Task moved = tm.createTask(input("moved").setProject("a"));
        tm.updateTask(moved.getId(), new TaskInput().setProject("b"));
        final Task detached = tm.createTask(input("detached").setProject("a"));
        tm.updateTask(detached.getId(), new TaskInput().setProject(null));
        final Task movedAgain = tm.createTask(input("moved again").setProject("a").setAddTags("bug"));
        tm.updateTask(movedAgain.getId(), new TaskInput().setProject("b"));

        reopen();
        tm.deleteTasks(List.of(moved.getId()));
        reopen();
        tm.deleteTasks(List.of(detached.getId()));
        reopen();
        tm.deleteProject(b.getId(), true);
        reopen();
        tm.deleteProject(a.getId(), false);

        reopen();
        assertTrue(tm.projects().isEmpty());
        assertTrue(tm.tasks(TaskFilter.ALL, TaskSort.ID, false).isEmpty());
        assertEquals(1, tm.tags().size());
    }

    @Test
    @DisplayName("tasks move to a status together or not at all")
    void setStatusIsAtomic() {
        final Task first = tm.createTask(input("a"));
        final Task second = tm.createTask(input("b"));

        final List<Task> done = tm.setTasksStatus(List.of(first.getId(), second.getId()), TaskStatus.DONE);
        assertEquals(List.of(TaskStatus.DONE, TaskStatus.DONE), done.stream().map(Task::getStatus).toList());

        final AppException.NotFound missing = assertThrows(AppException.NotFound.class,
                () -> tm.setTasksStatus(List.of(first.getId(), 999L), TaskStatus.OPEN));
        assertEquals(AppException.Code.NOT_FOUND, missing.code());
        assertEquals(TaskStatus.DONE, tm.task(first.getId()).getStatus(), "the refused bulk change"
                + " changed nothing");
    }

    @Test
    @DisplayName("listings: the statuses through the index, everything else in memory")
    void filters() {
        final Project x = tm.createProject("xd", null);
        final Project other = tm.createProject("other", null);
        final LocalDate today = LocalDate.now();
        final Task overdue = tm.createTask(input("Fix parser").setProject("xd").setAddTags("bug")
                .setDueDate(today.minusDays(3)));
        final Task todayTask = tm.createTask(input("Write DOCS").setProject("xd").setAddTags("docs")
                .setDescription("the guide").setDueDate(today));
        final Task week = tm.createTask(input("later").setPriority(1).setDueDate(today.plusDays(6)));
        final Task undated = tm.createTask(input("someday").setStatus(TaskStatus.DRAFT));
        final Task done = tm.createTask(input("closed").setStatus(TaskStatus.DONE).setDueDate(today));

        assertEquals(List.of(overdue.getId(), todayTask.getId(), week.getId(), undated.getId(), done.getId()),
                ids(tm.tasks(TaskFilter.ALL, TaskSort.ID, false)), "the default listing is every task");

        final TaskFilter byStatus = new TaskFilter(Set.of(TaskStatus.DRAFT, TaskStatus.DONE), null, null, null,
                null, null);
        assertEquals(List.of(undated.getId(), done.getId()), ids(tm.tasks(byStatus, TaskSort.ID, false)),
                "IN over two statuses");
        assertEquals(List.of(done.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(TaskStatus.DONE), null, null, null, null, null), TaskSort.ID, false)),
                "EQUALS on one status");
        assertEquals(List.of(overdue.getId(), todayTask.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), x.getId(), null, null, null, null), TaskSort.ID, false)));
        assertTrue(tm.tasks(new TaskFilter(Set.of(), other.getId(), null, null, null, null), TaskSort.ID, false)
                .isEmpty());
        assertEquals(List.of(week.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, 1, null, null, null), TaskSort.ID, false)));
        assertEquals(List.of(todayTask.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, tagId("docs"), null, null), TaskSort.ID, false)));

        assertEquals(List.of(overdue.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("overdue"), null), TaskSort.ID, false)));
        assertEquals(List.of(todayTask.getId(), done.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("today"), null), TaskSort.ID, false)),
                "a due window on its own includes done tasks");
        assertEquals(List.of(todayTask.getId(), week.getId(), done.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("week"), null), TaskSort.ID, false)));
        assertEquals(List.of(undated.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("none"), null), TaskSort.ID, false)));
        assertEquals(List.of(overdue.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("before:" + today), null),
                TaskSort.ID, false)), "before: a date");
        assertEquals(List.of(week.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("after:" + today), null),
                TaskSort.ID, false)), "after: a date");
        assertEquals(List.of(todayTask.getId(), done.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("on:" + today), null),
                TaskSort.ID, false)), "on: a date");
        assertEquals(List.of(todayTask.getId()), ids(tm.tasks(
                new TaskFilter(TaskStatus.active(), null, null, null, DueWindow.parse("today"), null),
                TaskSort.ID, false)), "combined with the open statuses, the done task drops out");
        assertEquals(List.of(overdue.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, DueWindow.parse("on:" + today.minusDays(3)), null),
                TaskSort.ID, false)));

        assertEquals(List.of(overdue.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, null, "fix".toUpperCase(java.util.Locale.ROOT)),
                TaskSort.ID, false)), "the text filter ignores case and looks at the title");
        assertEquals(List.of(todayTask.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(), null, null, null, null, "The GUIDE"), TaskSort.ID, false)),
                "...at the description, in any case");
        assertEquals(5, tm.tasks(new TaskFilter(Set.of(), null, null, null, null, "   "), TaskSort.ID, false).size(),
                "a blank query is no filter");
        assertEquals(List.of(overdue.getId(), todayTask.getId(), week.getId(), undated.getId()), ids(tm.tasks(
                new TaskFilter(TaskStatus.active(), null, null, null, null, null), TaskSort.ID, false)),
                "the open statuses");
        assertEquals(List.of(todayTask.getId()), ids(tm.tasks(
                new TaskFilter(TaskStatus.active(), x.getId(), 3, tagId("docs"), DueWindow.parse("week"), "write"),
                TaskSort.ID, false)), "every criterion at once");
    }

    private long tagId(final String name) {
        return tm.tags().stream().filter(tag -> tag.getName().equals(name)).findFirst().orElseThrow().getId();
    }

    @Test
    @DisplayName("sorting: every field, both directions, missing values last")
    void sorting() {
        final LocalDate today = LocalDate.now();
        tm.createTask(input("b no date").setStatus(TaskStatus.DONE).setPriority(5));
        tm.createTask(input("a far").setDueDate(today.plusDays(30)).setPriority(1));
        tm.createTask(input("c soon").setDueDate(today.plusDays(1)).setPriority(2));
        tm.createTask(input("A near").setDueDate(today.plusDays(1)).setPriority(1));

        assertEquals(List.of("A near", "c soon", "a far", "b no date"), titles(TaskSort.DUE, false));
        assertEquals(List.of("a far", "A near", "c soon", "b no date"), titles(TaskSort.DUE, true),
                "descending keeps the undated task last; ties go by priority");
        assertEquals(List.of("a far", "A near", "c soon", "b no date"), titles(TaskSort.PRIORITY, false),
                "1 is the top priority; an equal priority goes by id");
        assertEquals(List.of("b no date", "c soon", "a far", "A near"), titles(TaskSort.PRIORITY, true));
        assertEquals(List.of("a far", "A near", "c soon", "b no date"), titles(TaskSort.STATUS, false),
                "in workflow order: the open tasks, then the done one");
        assertEquals(List.of("b no date", "a far", "A near", "c soon"), titles(TaskSort.STATUS, true));
        assertEquals(List.of("a far", "A near", "b no date", "c soon"), titles(TaskSort.TITLE, false),
                "titles ignore case");
        assertEquals(List.of("c soon", "b no date", "A near", "a far"), titles(TaskSort.TITLE, true));
        assertEquals(List.of("b no date", "a far", "c soon", "A near"), titles(TaskSort.UPDATED, false),
                "nothing changed since the creation: the creation order");
        assertEquals(List.of("A near", "c soon", "a far", "b no date"), titles(TaskSort.UPDATED, true));
    }

    private List<String> titles(final TaskSort sort, final boolean descending) {
        return tm.tasks(TaskFilter.ALL, sort, descending).stream().map(Task::getTitle).toList();
    }

    @Test
    @DisplayName("the dashboard: counts by status through the index, and the dated work that is not done")
    void dashboard() {
        final LocalDate today = LocalDate.now();
        tm.createTask(input("overdue").setDueDate(today.minusDays(1)));
        tm.createTask(input("today").setDueDate(today).setStatus(TaskStatus.WIP));
        tm.createTask(input("next week").setDueDate(today.plusDays(6)));
        tm.createTask(input("later").setDueDate(today.plusDays(7)));
        tm.createTask(input("undated").setStatus(TaskStatus.DRAFT));
        tm.createTask(input("done yesterday").setStatus(TaskStatus.DONE).setDueDate(today.minusDays(1)));

        final Dashboard dashboard = tm.dashboard();
        assertEquals(1, dashboard.draft());
        assertEquals(3, dashboard.open());
        assertEquals(1, dashboard.inProgress());
        assertEquals(1, dashboard.done());
        assertEquals(6, dashboard.total());
        assertEquals(List.of("overdue"), dashboard.overdue().stream().map(Task::getTitle).toList());
        assertEquals(List.of("today"), dashboard.dueToday().stream().map(Task::getTitle).toList());
        assertEquals(List.of("next week"), dashboard.upcoming().stream().map(Task::getTitle).toList(),
                "the week after today; done tasks are not listed");
        assertEquals(dashboard.total(), tm.tasks(TaskFilter.ALL, TaskSort.ID, false).size(),
                "the index counts agree with the data");
    }

    @Test
    @DisplayName("snapshots are whole after the call returned: the project and the tags are filled in")
    void snapshotsAreHydrated() {
        final Project project = tm.createProject("xd", "the project");
        tm.createTask(input("first").setProject("xd").setAddTags("bug"));
        tm.createTask(input("second").setProject("xd"));

        final List<Project> projects = tm.projects();
        assertEquals(1, projects.size());
        assertEquals("first", projects.get(0).getTasks().get(0).getTitle(), "a project's tasks are filled in");
        assertEquals(2, projects.get(0).getTasks().size());

        final Task task = tm.tasks(TaskFilter.ALL, TaskSort.ID, false).get(0);
        assertEquals("the project", task.getParent().getDescription());
        assertEquals("bug", task.getTags().get(0).getName());
        assertEquals(Map.of(tagId("bug"), 1L), tm.tagUsage());
    }

    @Test
    @DisplayName("the folder is locked while open; the lock-free inspection works either way")
    void folderLockAndInspection() {
        final AppException.InUse inUse = assertThrows(AppException.InUse.class,
                () -> TaskManager.open(folder));
        assertEquals(3, inUse.exitCode());

        @SuppressWarnings("unchecked")
        final List<String> findings = (List<String>) Inspector.inspect(folder).get("findings");
        assertTrue(findings.stream().anyMatch(f -> f.startsWith("IN USE")),
                "while open the inspection says so: " + findings);

        tm.createTask(input("a"));
        tm.close();
        tm.close();

        assertEquals("OK", Inspector.inspect(folder).get("verdict"), "a cleanly closed folder is OK");
        assertTrue(Inspector.recipe(folder).isEmpty());
        tm = TaskManager.open(folder);
        assertEquals(1, tm.tasks(TaskFilter.ALL, TaskSort.ID, false).size());
    }

    @Test
    @DisplayName("without --data the folder is TASK_BOARD_DATA, else storage/ under the application's home")
    void theDefaultFolderReadsTheVariablesInOrder() {
        assertEquals(Path.of("/by-variable"), TaskManager.defaultFolder(" /by-variable ", "/home", "/users/x"),
                "the variable wins over everything");
        assertEquals(Path.of("/home/storage"), TaskManager.defaultFolder("  ", " /home ", "/users/x"),
                "a blank variable is no variable");
        assertEquals(Path.of("/users/x/.task-board/storage"), TaskManager.defaultFolder(null, "", "/users/x"));
    }

    @Test
    @DisplayName("a path that is not a folder is refused in words and holds nothing afterwards")
    void aFileIsNotAFolder() throws IOException {
        final Path file = tmp.resolve("not-a-folder");
        Files.writeString(file, "x");

        final AppException.Storage refused = assertThrows(AppException.Storage.class,
                () -> TaskManager.open(file));
        assertEquals(4, refused.exitCode());
        assertEquals("cannot open the data folder " + file + ": it is not a folder", refused.getMessage());

        Files.delete(file);
        try (TaskManager opened = TaskManager.open(file)) {
            assertEquals(file, opened.folder(), "the refused path was released");
        }
    }

    @Test
    @DisplayName("a folder that may not be read says so, not just its path")
    void aFolderWithoutPermissionSaysSo() throws IOException {
        final Path locked = tmp.resolve("locked");
        Files.createDirectory(locked);
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "file permissions are POSIX here");
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"));
        try {
            assumeTrue(!lists(locked), "this user reads a folder whatever its permissions (root)");

            final AppException.Storage refused = assertThrows(AppException.Storage.class,
                    () -> TaskManager.open(locked));
            assertEquals("cannot open the data folder " + locked + ": permission denied",
                    refused.getMessage());
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }

    /** Whether the folder lets itself be listed. */
    private static boolean lists(final Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return true;
        } catch (final AccessDeniedException e) {
            return false;
        }
    }

    @Test
    @DisplayName("an unknown data folder inspects as corrupt without being created")
    void inspectionOfAMissingFolder() {
        final Path nowhere = tmp.resolve("nowhere");
        @SuppressWarnings("unchecked")
        final Map<String, Object> report = Inspector.inspect(nowhere);
        assertEquals("CORRUPT", report.get("verdict"));
        assertFalse(java.nio.file.Files.exists(nowhere), "the inspection never creates the folder");
        assertFalse(Inspector.recipe(nowhere).isEmpty());
    }

    @Test
    @DisplayName("everything survives a reopen")
    void everythingSurvivesAReopen() {
        final Project project = tm.createProject("xd", "desc");
        final Task task = tm.createTask(input("a").setProject("xd").setAddTags("bug")
                .setDueDate(LocalDate.of(2030, 1, 1)).setPriority(2).setStatus(TaskStatus.WIP));
        tm.updateProject(project.getId(), "xdstorage", "new desc");

        reopen();

        final Project loadedProject = tm.project(project.getId());
        assertEquals("xdstorage", loadedProject.getName());
        assertEquals("new desc", loadedProject.getDescription());
        final Task loaded = tm.task(task.getId());
        assertEquals("xdstorage", loaded.getParent().getName());
        assertEquals(LocalDate.of(2030, 1, 1), loaded.getDueDate());
        assertEquals(2, loaded.getPriority());
        assertEquals(TaskStatus.WIP, loaded.getStatus());
        assertEquals(List.of("bug"), tagNames(loaded));
        assertEquals(List.of(task.getId()), ids(tm.tasks(
                new TaskFilter(Set.of(TaskStatus.WIP), null, null, null, null, null), TaskSort.ID, false)),
                "the status index is back with the data");
        assertNotNull(loaded.getCreatedAt());
        assertNotNull(loaded.getUpdatedAt());
        assertFalse(tm.isClosed());
    }
}
