/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package taskboard.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.model.Project;
import taskboard.model.Task;
import taskboard.model.TaskLink;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The links between tasks and the board on the real engine, in a temporary folder: what survives
 * a reopen, what is refused, and that a refusal changes nothing.
 */
class TaskManagerLinkTest {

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

    private long task(final String title) {
        return tm.createTask(input(title)).getId();
    }

    private void reopen() {
        tm.close();
        tm = TaskManager.open(folder);
    }

    private static List<String> titles(final BoardLine line) {
        return line.tasks().stream().map(Task::getTitle).toList();
    }

    @Test
    @DisplayName("links: a link is stored on the task that holds it and survives the reopen")
    void aLinkSurvivesTheReopen() {
        final long first = task("First");
        final long second = task("Second");
        final long third = task("Third");

        tm.linkTasks(first, second, TaskLinkKind.BLOCKS);
        tm.linkTasks(first, third, TaskLinkKind.RELATES);

        assertEquals(List.of(new TaskLink(second, TaskLinkKind.BLOCKS), new TaskLink(third, TaskLinkKind.RELATES)),
                tm.task(first).getLinks(), "both links are read back in the open instance");
        assertTrue(tm.task(second).getLinks().isEmpty(), "a link is stored on one side only");

        reopen();

        assertEquals(List.of(new TaskLink(second, TaskLinkKind.BLOCKS), new TaskLink(third, TaskLinkKind.RELATES)),
                tm.task(first).getLinks(), "the links come back from the files");
        assertTrue(tm.task(third).getLinks().isEmpty());
    }

    @Test
    @DisplayName("links: two tasks are linked at most once — linking again changes what the link means")
    void linkingAgainChangesWhatTheLinkMeans() {
        final long a = task("A");
        final long b = task("B");

        tm.linkTasks(a, b, TaskLinkKind.BLOCKS);
        final Task relinked = tm.linkTasks(a, b, TaskLinkKind.RELATES);

        assertEquals(List.of(new TaskLink(b, TaskLinkKind.RELATES)), relinked.getLinks());
        assertEquals(List.of(new TaskLink(b, TaskLinkKind.RELATES)), tm.task(a).getLinks());
    }

    @Test
    @DisplayName("links: a self link, a missing task, a missing kind and an empty batch are refused — nothing is written")
    void whatIsRefused() {
        final long a = task("A");
        final long b = task("B");

        final AppException.Validation self = assertThrows(AppException.Validation.class,
                () -> tm.linkTasks(a, a, TaskLinkKind.BLOCKS));
        assertEquals(AppException.Code.VALIDATION, self.code());

        final AppException.NotFound missing = assertThrows(AppException.NotFound.class,
                () -> tm.linkTasks(a, 999L, TaskLinkKind.BLOCKS));
        assertEquals(AppException.Code.NOT_FOUND, missing.code());

        assertThrows(AppException.Validation.class, () -> tm.linkTasks(a, b, null));
        assertThrows(AppException.Usage.class, () -> tm.linkTasks(a, List.of(), TaskLinkKind.BLOCKS));

        // a batch with one missing target writes none of its links
        final AppException.NotFound batch = assertThrows(AppException.NotFound.class,
                () -> tm.linkTasks(a, List.of(b, 999L), TaskLinkKind.BLOCKS));
        assertEquals(AppException.Code.NOT_FOUND, batch.code());

        assertTrue(tm.task(a).getLinks().isEmpty(), "a refused link writes nothing — the batch too");
    }

    @Test
    @DisplayName("links: a batch links one task to many in one transaction")
    void aBatchLinksInOneTransaction() {
        final long a = task("A");
        final long b = task("B");
        final long c = task("C");

        tm.linkTasks(a, List.of(b, c, b), TaskLinkKind.RELATES);

        assertEquals(List.of(new TaskLink(b, TaskLinkKind.RELATES), new TaskLink(c, TaskLinkKind.RELATES)),
                tm.task(a).getLinks(), "a target named twice is linked once");
    }

    @Test
    @DisplayName("links: a circle of blocking is refused; a relate closes no circle")
    void aCircleOfBlockingIsRefused() {
        final long a = task("A");
        final long b = task("B");
        final long c = task("C");
        final long d = task("D");
        tm.linkTasks(a, b, TaskLinkKind.BLOCKS);
        tm.linkTasks(b, c, TaskLinkKind.BLOCKS);
        tm.linkTasks(a, d, TaskLinkKind.BLOCKS);

        // C blocks A: A blocks B blocks C — a circle three long
        final AppException.Conflict circle = assertThrows(AppException.Conflict.class,
                () -> tm.linkTasks(c, a, TaskLinkKind.BLOCKS));
        assertEquals(AppException.Code.CONFLICT, circle.code());
        assertTrue(circle.getMessage().contains("circle"), circle.getMessage());
        assertTrue(tm.task(c).getLinks().isEmpty(), "the refused link is not written");

        tm.linkTasks(c, a, TaskLinkKind.RELATES);
        assertEquals(List.of(new TaskLink(a, TaskLinkKind.RELATES)), tm.task(c).getLinks(),
                "a relate makes no one wait");

        tm.linkTasks(d, c, TaskLinkKind.BLOCKS);

        // B blocks A: A waits for B, B for C, C for D, D for A — a circle four long
        final AppException.Conflict four = assertThrows(AppException.Conflict.class,
                () -> tm.linkTasks(b, a, TaskLinkKind.BLOCKS));
        assertTrue(four.getMessage().contains("circle"), four.getMessage());

        // C blocks B: B blocks C already — the shortest circle there is
        assertThrows(AppException.Conflict.class, () -> tm.linkTasks(c, b, TaskLinkKind.BLOCKS));

        // A blocks C: C only relates to A, so nobody would wait for himself
        tm.linkTasks(a, c, TaskLinkKind.BLOCKS);

        // C blocks A instead of relating to it: A, that blocks C, would wait for C
        tm.unlinkTasks(c, a);
        final AppException.Conflict pair = assertThrows(AppException.Conflict.class,
                () -> tm.linkTasks(c, a, TaskLinkKind.BLOCKS));
        assertTrue(pair.getMessage().contains("circle"), pair.getMessage());
    }

    @Test
    @DisplayName("links: unlink removes the link whatever it means; a missing link is refused")
    void unlinkRemovesTheLink() {
        final long a = task("A");
        final long b = task("B");
        tm.linkTasks(a, b, TaskLinkKind.RELATES);

        assertEquals(new TaskLinkView(a, b, TaskLinkKind.RELATES), tm.unlinkTasks(a, b));
        assertTrue(tm.task(a).getLinks().isEmpty());

        assertThrows(AppException.NotFound.class, () -> tm.unlinkTasks(a, b));
        assertThrows(AppException.NotFound.class, () -> tm.unlinkTasks(a, 999L));
    }

    @Test
    @DisplayName("links: deleting a task removes every link to it, in the same transaction")
    void deletingATaskRemovesEveryLinkToIt() {
        final long a = task("A");
        final long b = task("B");
        final long c = task("C");
        tm.linkTasks(a, b, TaskLinkKind.BLOCKS);
        tm.linkTasks(c, a, TaskLinkKind.RELATES);
        tm.linkTasks(c, b, TaskLinkKind.BLOCKS);

        tm.deleteTasks(List.of(a));

        assertEquals(List.of(new TaskLink(b, TaskLinkKind.BLOCKS)), tm.task(c).getLinks(),
                "the link to the deleted task is gone, the other stays");
        assertEquals(List.of(new TaskLinkView(c, b, TaskLinkKind.BLOCKS)), tm.links(null));

        reopen();

        assertEquals(List.of(new TaskLink(b, TaskLinkKind.BLOCKS)), tm.task(c).getLinks(),
                "it is gone from the files too");
        assertThrows(AppException.NotFound.class, () -> tm.task(a));
    }

    @Test
    @DisplayName("links: deleting a project with its tasks removes the links to them")
    void deletingAProjectWithItsTasksRemovesTheLinksToo() {
        final Project project = tm.createProject("P", null);
        final long held = tm.createTask(new TaskInput().setTitle("T").setProject("P")).getId();
        final long other = task("X");
        tm.linkTasks(other, held, TaskLinkKind.BLOCKS);

        tm.deleteProject(project.getId(), true);

        assertTrue(tm.task(other).getLinks().isEmpty());
    }

    @Test
    @DisplayName("board: one line per priority, P1 on top, the empty lines there too")
    void theBoardLinesTheTasksUpByPriority() {
        final long third = tm.createTask(input("C").setPriority(3)).getId();
        final long first = tm.createTask(input("A").setPriority(1)).getId();
        final long second = tm.createTask(input("B").setPriority(2)).getId();

        final Board board = tm.board(TaskFilter.ALL, null);

        assertEquals(BoardGrouping.PRIORITY, board.by(), "the priorities when nothing is asked");
        assertEquals(List.of("P1", "P2", "P3", "P4", "P5"),
                board.lines().stream().map(BoardLine::key).toList());
        assertEquals(List.of(1, 1, 1, 0, 0), board.lines().stream().map(line -> line.tasks().size()).toList());
        assertEquals("Priority 1 — the highest", board.lines().get(0).title());
        assertEquals(List.of(first, second, third), board.shown().stream().map(Task::getId).toList());
        assertEquals(LocalDate.now(), board.today());
    }

    @Test
    @DisplayName("board: inside a line the tasks stand by due date, the overdue first, the tasks without one last")
    void insideALineTheTasksStandByDueDate() {
        final LocalDate today = LocalDate.now();
        tm.createTask(input("late").setPriority(2).setDueDate(today.plusDays(10)));
        tm.createTask(input("none").setPriority(2));
        tm.createTask(input("soon").setPriority(2).setDueDate(today.plusDays(1)));
        tm.createTask(input("overdue").setPriority(2).setDueDate(today.minusDays(1)));

        final Board board = tm.board(TaskFilter.ALL, BoardGrouping.PRIORITY);

        assertEquals(List.of("overdue", "soon", "late", "none"), titles(board.lines().get(1)));
    }

    @Test
    @DisplayName("board: a link is listed only between two tasks that are both on the board")
    void theBoardListsOnlyTheLinksBetweenShownTasks() {
        final long open1 = task("open 1");
        final long open2 = task("open 2");
        final long done = tm.createTask(new TaskInput().setTitle("done").setStatus(TaskStatus.DONE)).getId();
        tm.linkTasks(open1, open2, TaskLinkKind.BLOCKS);
        tm.linkTasks(open1, done, TaskLinkKind.BLOCKS);
        tm.linkTasks(done, open2, TaskLinkKind.BLOCKS);

        final Board every = tm.board(TaskFilter.ALL, null);
        assertEquals(3, every.links().size());

        final TaskFilter active = new TaskFilter(EnumSet.copyOf(TaskStatus.active()), null, null, null, DueWindow.ANY,
                null);
        final Board open = tm.board(active, null);
        assertEquals(List.of(new TaskLinkView(open1, open2, TaskLinkKind.BLOCKS)), open.links(),
                "the links to and from the hidden task are not listed");
        assertEquals(List.of(open1, open2), open.shown().stream().map(Task::getId).toList());
    }

    @Test
    @DisplayName("board: a task is blocked by a task that is not done — also one the filter hides; a relate blocks nobody")
    void aTaskIsBlockedByAnOpenTaskOnly() {
        final long blocker = task("blocker");
        final long victim = task("victim");
        final long finished = tm.createTask(new TaskInput().setTitle("finished").setStatus(TaskStatus.DONE)).getId();
        final long victimOfDone = task("victim of done");
        final long relater = task("relater");
        final long victimOfRelate = task("victim of relate");
        tm.linkTasks(blocker, victim, TaskLinkKind.BLOCKS);
        tm.linkTasks(finished, victimOfDone, TaskLinkKind.BLOCKS);
        tm.linkTasks(relater, victimOfRelate, TaskLinkKind.RELATES);

        final Board board = tm.board(TaskFilter.ALL, null);
        assertEquals(Set.of(victim), board.blocked());
        assertTrue(board.isBlocked(victim));
        assertFalse(board.isBlocked(victimOfDone), "a finished task blocks nobody");
        assertFalse(board.isBlocked(victimOfRelate), "a relate blocks nobody");
        assertEquals(List.of(new TaskLinkView(blocker, victim, TaskLinkKind.BLOCKS)), board.incoming(victim));
        assertEquals(List.of(new TaskLinkView(relater, victimOfRelate, TaskLinkKind.RELATES)), board.outgoing(relater));

        // the blocker hidden by the filter: no link to draw, the task still waits
        final Board narrowed = tm.board(new TaskFilter(Set.of(), null, null, null, DueWindow.ANY, "victim"), null);
        assertEquals(List.of(victim, victimOfDone, victimOfRelate),
                narrowed.shown().stream().map(Task::getId).toList());
        assertTrue(narrowed.links().isEmpty());
        assertTrue(narrowed.isBlocked(victim), "what a hidden task does still counts");
    }

    @Test
    @DisplayName("board: by project (by name, the tasks of no project last) and by status")
    void theBoardByProjectAndByStatus() {
        final Project zeta = tm.createProject("Zeta", null);
        final Project alpha = tm.createProject("alpha", null);
        tm.createTask(new TaskInput().setTitle("in Zeta").setProject("Zeta"));
        tm.createTask(new TaskInput().setTitle("in alpha").setProject("alpha"));
        tm.createTask(new TaskInput().setTitle("loose"));

        final Board byProject = tm.board(TaskFilter.ALL, BoardGrouping.PROJECT);
        assertEquals(List.of("project " + alpha.getId(), "project " + zeta.getId(), "none"),
                byProject.lines().stream().map(BoardLine::key).toList());
        assertEquals(List.of("alpha", "Zeta", "No project"),
                byProject.lines().stream().map(BoardLine::title).toList());
        assertEquals(List.of("in alpha"), titles(byProject.lines().get(0)));
        assertEquals(List.of("loose"), titles(byProject.lines().get(2)));

        final Board byStatus = tm.board(TaskFilter.ALL, BoardGrouping.STATUS);
        assertEquals(List.of("DRAFT", "OPEN", "WIP", "DONE"),
                byStatus.lines().stream().map(BoardLine::key).toList());
        assertEquals(List.of(0, 3, 0, 0), byStatus.lines().stream().map(line -> line.tasks().size()).toList());

        assertThrows(IllegalArgumentException.class, () -> BoardGrouping.parse("owner"));
    }
}
