package taskboard.gui;

import org.junit.jupiter.api.Test;
import taskboard.core.AppException;
import taskboard.core.TaskInput;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fields of a task and the input they make — without a screen or a storage. */
class TaskFormTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    private final TaskForm form = new TaskForm(
            List.of(project(3L, "Engine"), project(4L, "Docs")), List.of(tag(11L, "bug"), tag(12L, "docs")));

    @Test
    void aLongProjectNameDoesNotWidenTheForm() {
        final TaskForm shortNames = new TaskForm(List.of(project(3L, "Engine")), List.of());
        final TaskForm longNames = new TaskForm(List.of(project(3L, "Engine"),
                project(4L, "A project whose name goes on and on, and on, and does not really stop")), List.of());

        assertEquals(shortNames.getPreferredSize().width, longNames.getPreferredSize().width,
                "the project list is as wide as a name of a reasonable length, not of the longest one");
    }

    @Test
    void aNewTaskStartsWithTheDefaults() {
        form.show(null);
        form.titleText("  Fix  ");

        final TaskInput input = form.input(true, TODAY);

        assertEquals("Fix", input.getTitle());
        assertEquals(TaskStatus.OPEN, input.getStatus());
        assertEquals(Task.DEFAULT_PRIORITY, input.getPriority());
        assertFalse(input.isDueDateSet(), "no due date is the default, not a cleared one");
        assertFalse(input.isProjectSet(), "no project is the default, not a removed one");
        assertNull(input.getDescription());
        assertTrue(input.getAddTags().isEmpty());
        assertTrue(input.getRemoveTags().isEmpty());
    }

    @Test
    void aTaskNeedsATitle() {
        form.show(null);
        form.titleText("   ");

        final AppException error = assertThrows(AppException.Validation.class, () -> form.input(true, TODAY));

        assertEquals("a task needs a title", error.getMessage());
    }

    @Test
    void theFieldsBecomeTheInput() {
        form.show(null);
        form.titleText("Fix");
        form.status(TaskStatus.WIP);
        form.dueText("+3d");
        form.tag("bug", true);
        form.project(3L);

        final TaskInput input = form.input(true, TODAY);

        assertEquals(TaskStatus.WIP, input.getStatus());
        assertEquals(TODAY.plusDays(3), input.getDueDate());
        assertEquals(List.of("bug"), new ArrayList<>(input.getAddTags()));
        assertEquals("3", input.getProject(), "the project goes to the storage by id");
    }

    @Test
    void aDueDateThatIsNotADateIsRefused() {
        form.show(null);
        form.titleText("Fix");
        form.dueText("soon");

        final AppException error = assertThrows(AppException.Validation.class, () -> form.input(true, TODAY));

        assertEquals("due date 'soon' — expected YYYY-MM-DD, today, tomorrow, +N[d|w|m], or empty for none",
                error.getMessage());
    }

    @Test
    void anEditDescribesTheWholeTask() {
        final Task task = new Task("Old");
        task.setId(7L);
        task.setDescription("keep");
        task.setStatus(TaskStatus.WIP);
        task.setDueDate(TODAY);
        task.setParent(project(3L, "Engine"));
        task.setTagNames(List.of("bug"));
        task.carryTags(List.of(tag(11L, "bug")));
        form.show(task);
        assertEquals("Old", form.titleText());
        assertEquals("2026-12-06", form.dueText());

        final TaskInput untouched = form.input(false, TODAY);
        assertEquals("Old", untouched.getTitle());
        assertEquals(TaskStatus.WIP, untouched.getStatus());
        assertEquals("keep", untouched.getDescription());
        assertTrue(untouched.isDueDateSet(), "an edit says what the due date is, even when it stays");
        assertEquals(TODAY, untouched.getDueDate());
        assertTrue(untouched.isProjectSet());
        assertEquals("3", untouched.getProject());
        assertTrue(untouched.getAddTags().isEmpty(), "a tag left ticked is not attached again");
        assertTrue(untouched.getRemoveTags().isEmpty());

        form.tag("bug", false);
        form.tag("docs", true);
        form.dueText("");
        form.project(null);
        form.titleText("New");
        final TaskInput changed = form.input(false, TODAY);
        assertEquals("New", changed.getTitle());
        assertTrue(changed.isDueDateSet(), "an empty date on an edit clears it");
        assertNull(changed.getDueDate());
        assertTrue(changed.isProjectSet(), "\"No project\" on an edit removes it");
        assertNull(changed.getProject());
        assertEquals(List.of("docs"), new ArrayList<>(changed.getAddTags()));
        assertEquals(List.of("bug"), new ArrayList<>(changed.getRemoveTags()));
    }

    @Test
    void aPriorityOutOfTheScaleFallsBackToTheDefault() {
        final Task odd = new Task("odd");
        odd.setPriority(9);
        form.show(odd);

        assertEquals(Task.DEFAULT_PRIORITY, form.input(false, TODAY).getPriority());
    }

    @Test
    void theProblemOfTheLastAnswerIsShownAndForgottenOnTheNextTask() {
        form.problem("a task needs a title");
        assertEquals("a task needs a title", form.problem());

        form.show(null);

        assertNull(form.problem());
    }

    private static Project project(final long id, final String name) {
        final Project project = new Project(name);
        project.setId(id);
        return project;
    }

    private static Tag tag(final long id, final String name) {
        final Tag tag = new Tag(name);
        tag.setId(id);
        return tag;
    }
}
