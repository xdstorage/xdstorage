package taskboard.json;

import org.junit.jupiter.api.Test;
import taskboard.core.AppException;
import taskboard.core.Dashboard;
import taskboard.core.TaskInput;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonCodecTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 6, 9, 30, 0, 250_000_000);

    // ---------------------------------------------------------------- output

    @Test
    void writesATaskWithEveryFieldInAFixedOrder() {
        final Project project = new Project("Docs");
        project.setId(3L);
        final Task task = new Task("Write the release notes");
        task.setId(7L);
        task.setDescription("Cover 2.2.0");
        task.setStatus(TaskStatus.WIP);
        task.setPriority(1);
        task.setDueDate(TODAY.plusDays(2));
        task.setCreatedAt(CREATED);
        task.setUpdatedAt(CREATED.plusHours(1));
        task.setParent(project);
        task.setTagNames(List.of("docs", "urgent"));
        task.carryTags(List.of(tag(11L, "docs", "#112233"), tag(12L, "urgent", null)));
        task.addLink(9L, TaskLinkKind.BLOCKS);
        task.addLink(12L, TaskLinkKind.RELATES);

        assertEquals("{\"id\":7,\"title\":\"Write the release notes\",\"description\":\"Cover 2.2.0\","
                + "\"status\":\"WIP\",\"priority\":1,\"dueDate\":\"2026-12-08\","
                + "\"createdAt\":\"2026-12-06T09:30:00.250000\",\"updatedAt\":\"2026-12-06T10:30:00.250000\","
                + "\"project\":{\"id\":3,\"name\":\"Docs\"},"
                + "\"tags\":[{\"id\":11,\"name\":\"docs\",\"color\":\"#112233\"},"
                + "{\"id\":12,\"name\":\"urgent\",\"color\":null}],"
                + "\"links\":[{\"to\":9,\"kind\":\"blocks\"},{\"to\":12,\"kind\":\"relates\"}]}", Json.write(JsonCodec.task(task)));
    }

    @Test
    void writesABareTask() {
        assertEquals("{\"id\":null,\"title\":\"New\",\"description\":null,\"status\":\"OPEN\",\"priority\":3,"
                + "\"dueDate\":null,\"createdAt\":null,\"updatedAt\":null,\"project\":null,\"tags\":[],\"links\":[]}",
                Json.write(JsonCodec.task(new Task("New"))));
    }

    @Test
    void writesAProjectWithItsTaskIds() {
        final Project project = new Project("Engine");
        project.setId(2L);
        project.setDescription("The store");
        project.setCreatedAt(CREATED);
        project.addTask(task(5L, "a"));
        project.addTask(task(6L, "b"));

        assertEquals("[{\"id\":2,\"name\":\"Engine\",\"description\":\"The store\","
                + "\"createdAt\":\"2026-12-06T09:30:00.250000\",\"tasks\":[5,6]}]",
                Json.write(JsonCodec.projects(List.of(project))));
    }

    @Test
    void writesTagsWithTheirUsage() {
        final Tag used = tag(1L, "docs", "#112233");
        final Tag free = tag(2L, "urgent", null);

        assertEquals("[{\"id\":1,\"name\":\"docs\",\"color\":\"#112233\",\"tasks\":2},"
                + "{\"id\":2,\"name\":\"urgent\",\"color\":null,\"tasks\":0}]",
                Json.write(JsonCodec.tags(List.of(used, free), Map.of(1L, 2L))));
        assertEquals("{\"id\":1,\"name\":\"docs\",\"color\":\"#112233\",\"tasks\":2}",
                Json.write(JsonCodec.tag(used, 2L)));
    }

    @Test
    void writesTheDashboard() {
        final Task late = task(1L, "Late");
        final Task today = task(2L, "Today");
        final Task soon = task(3L, "Soon");
        final Dashboard dashboard = new Dashboard(TODAY, 1, 2, 3, 4, List.of(late), List.of(today), List.of(soon));

        final Map<String, Object> json = JsonCodec.dashboard(dashboard);

        assertEquals(List.of("today", "counts", "overdue", "dueToday", "upcoming"), new ArrayList<>(json.keySet()));
        assertEquals("2026-12-06", json.get("today"));
        assertEquals("{\"DRAFT\":1,\"OPEN\":2,\"WIP\":3,\"DONE\":4,\"ACTIVE\":6,\"TOTAL\":10}",
                Json.write(json.get("counts")));
        assertEquals(JsonCodec.task(late), ((List<?>) json.get("overdue")).get(0));
        assertEquals(JsonCodec.task(soon), ((List<?>) json.get("upcoming")).get(0));
    }

    @Test
    void wrapsTheAnswerAndTheError() {
        assertEquals("{\"ok\":true,\"command\":\"list\",\"data\":[{\"id\":7}]}",
                Json.write(JsonCodec.success("list", List.of(Map.of("id", 7L)))));
        assertEquals("{\"ok\":false,\"command\":\"edit\",\"error\":{\"code\":\"NOT_FOUND\",\"message\":\"no task #7\"}}",
                Json.write(JsonCodec.failure("edit", new AppException.NotFound("no task #7"))));
    }

    // ---------------------------------------------------------------- input

    @Test
    void readsAnObjectIntoOneInput() {
        final TaskInput input = JsonCodec.input(object("{\"title\":\"Fix\",\"description\":\"d\",\"status\":\"doing\","
                + "\"priority\":1,\"dueDate\":\"+2d\",\"project\":\"web\",\"tags\":[\"bug\",\"ui\"]}"), true, TODAY);

        assertEquals("Fix", input.getTitle());
        assertEquals("d", input.getDescription());
        assertEquals(TaskStatus.WIP, input.getStatus());
        assertEquals(1, input.getPriority());
        assertEquals(TODAY.plusDays(2), input.getDueDate());
        assertEquals("web", input.getProject());
        assertEquals(List.of("bug", "ui"), new ArrayList<>(input.getAddTags()));
        assertTrue(input.isDueDateSet());
        assertTrue(input.isProjectSet());
    }

    @Test
    void leavesWhatIsAbsentUnset() {
        final TaskInput input = JsonCodec.input(object("{\"title\":\"x\"}"), false, TODAY);

        assertEquals("x", input.getTitle());
        assertNull(input.getDescription());
        assertNull(input.getStatus());
        assertNull(input.getPriority());
        assertFalse(input.isDueDateSet());
        assertFalse(input.isProjectSet());
        assertTrue(input.getAddTags().isEmpty());
        assertTrue(input.getRemoveTags().isEmpty());
    }

    @Test
    void readsNullAsClearingOrAsUnset() {
        final TaskInput input = JsonCodec.input(object("{\"description\":null,\"dueDate\":null,\"project\":null,"
                + "\"status\":null,\"priority\":null}"), false, TODAY);

        assertEquals("", input.getDescription());
        assertTrue(input.isDueDateSet());
        assertNull(input.getDueDate());
        assertTrue(input.isProjectSet());
        assertNull(input.getProject());
        assertNull(input.getStatus());
        assertNull(input.getPriority());
        assertTrue(input.getAddTags().isEmpty());
    }

    @Test
    void namesAProjectByIdOrByNameAndDatesRelativeToToday() {
        assertEquals("7", JsonCodec.input(object("{\"project\":7}"), true, TODAY).getProject());
        assertEquals("engine", JsonCodec.input(object("{\"project\":\"engine\"}"), true, TODAY).getProject());
        assertEquals(TODAY, JsonCodec.input(object("{\"dueDate\":\"today\"}"), true, TODAY).getDueDate());
        assertEquals(TODAY.plusWeeks(2), JsonCodec.input(object("{\"dueDate\":\"+2w\"}"), true, TODAY).getDueDate());
        assertEquals(LocalDate.of(2027, 1, 15),
                JsonCodec.input(object("{\"dueDate\":\"2027-01-15\"}"), true, TODAY).getDueDate());
        assertNull(JsonCodec.input(object("{\"dueDate\":\"none\"}"), true, TODAY).getDueDate());
    }

    @Test
    void mergesTheTagsToAttachAndToDetach() {
        final TaskInput input = JsonCodec.input(object("{\"tags\":[\"a\"],\"addTags\":[\"b\"],\"removeTags\":[\"c\"]}"),
                true, TODAY);

        assertEquals(List.of("a", "b"), new ArrayList<>(input.getAddTags()));
        assertEquals(List.of("c"), new ArrayList<>(input.getRemoveTags()));
    }

    @Test
    void readsAnArrayIntoManyInputs() {
        final List<TaskInput> inputs = JsonCodec.inputs(
                Json.parse("[{\"title\":\"a\"},{\"title\":\"b\",\"addTags\":[\"t\"]}]"), true, TODAY);

        assertEquals(List.of("a", "b"), inputs.stream().map(TaskInput::getTitle).toList());
        assertEquals(List.of("t"), new ArrayList<>(inputs.get(1).getAddTags()));
    }

    @Test
    void refusesAnInputOfTheWrongShape() {
        assertEquals("item 1 of the input array is a number, not an object",
                usage(() -> JsonCodec.inputs(Json.parse("[{\"title\":\"a\"},5]"), true, TODAY)));
        assertEquals("the input array is empty", usage(() -> JsonCodec.inputs(Json.parse("[]"), true, TODAY)));
        assertEquals("an edit takes one JSON object, not an array",
                usage(() -> JsonCodec.inputs(Json.parse("[{\"title\":\"a\"}]"), false, TODAY)));
        assertEquals("the input is a string — expected one JSON object or an array of them",
                usage(() -> JsonCodec.inputs(Json.parse("\"x\""), true, TODAY)));
    }

    @Test
    void refusesAFieldTheInputDoesNotTake() {
        assertEquals("unknown field 'titel' in the task input — the fields are: title, description, status,"
                + " priority, dueDate, project, tags, addTags, removeTags",
                usage(() -> JsonCodec.input(object("{\"titel\":\"x\"}"), true, TODAY)));
        assertEquals("field 'tags' gives a new task its tags — an edit takes 'addTags' and 'removeTags'",
                usage(() -> JsonCodec.input(object("{\"tags\":[\"a\"]}"), false, TODAY)));
    }

    @Test
    void refusesAValueOfTheWrongKind() {
        assertEquals("field 'title' must be a string, got a number",
                usage(() -> JsonCodec.input(object("{\"title\":7}"), true, TODAY)));
        assertEquals("field 'title' must be a string, got null",
                usage(() -> JsonCodec.input(object("{\"title\":null}"), true, TODAY)));
        assertEquals("field 'description' must be a string, got a boolean",
                usage(() -> JsonCodec.input(object("{\"description\":true}"), true, TODAY)));
        assertEquals("field 'priority' must be a whole number, got a string",
                usage(() -> JsonCodec.input(object("{\"priority\":\"1\"}"), true, TODAY)));
        assertEquals("field 'priority' must be a whole number, got a number",
                usage(() -> JsonCodec.input(object("{\"priority\":1.5}"), true, TODAY)));
        assertEquals("field 'priority' is out of range: 99999999999",
                usage(() -> JsonCodec.input(object("{\"priority\":99999999999}"), true, TODAY)));
        assertEquals("field 'status': unknown status 'nope' — expected one of: DRAFT, OPEN, WIP, DONE",
                usage(() -> JsonCodec.input(object("{\"status\":\"nope\"}"), true, TODAY)));
        assertEquals("field 'dueDate': due date 'soon' — expected YYYY-MM-DD, today, tomorrow, +N[d|w|m] or none",
                usage(() -> JsonCodec.input(object("{\"dueDate\":\"soon\"}"), true, TODAY)));
        assertEquals("field 'project' must be a whole number, got a number",
                usage(() -> JsonCodec.input(object("{\"project\":1.5}"), true, TODAY)));
        assertEquals("field 'project' must be a string, got a boolean",
                usage(() -> JsonCodec.input(object("{\"project\":true}"), true, TODAY)));
        assertEquals("field 'tags' must be an array of strings, got a string",
                usage(() -> JsonCodec.input(object("{\"tags\":\"a\"}"), true, TODAY)));
        assertEquals("field 'tags' must hold strings, got a number",
                usage(() -> JsonCodec.input(object("{\"tags\":[\"a\",2]}"), true, TODAY)));
        assertEquals("field 'removeTags' must be an array of strings, got an object",
                usage(() -> JsonCodec.input(object("{\"removeTags\":{}}"), false, TODAY)));
    }

    // ---------------------------------------------------------------- helpers

    /** Runs the action, insists on a usage error, and returns its message. */
    private static String usage(final Runnable action) {
        final AppException error = assertThrows(AppException.class, action::run);
        assertEquals(AppException.Code.USAGE, error.code(), "the code of: " + error.getMessage());
        return error.getMessage();
    }

    private static Map<String, Object> object(final String json) {
        return Json.castMap(Json.parse(json));
    }

    private static Tag tag(final long id, final String name, final String color) {
        final Tag tag = new Tag(name);
        tag.setId(id);
        tag.setColor(color);
        return tag;
    }

    private static Task task(final long id, final String title) {
        final Task task = new Task(title);
        task.setId(id);
        return task;
    }
}
