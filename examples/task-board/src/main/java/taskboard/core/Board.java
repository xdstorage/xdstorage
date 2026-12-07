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

import taskboard.model.Project;
import taskboard.model.Task;
import taskboard.model.TaskLink;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The board: the shown tasks lined up, and the links between them.
 * <p>
 * A link is drawn only between two tasks that are both on the board — an arrow to a task the
 * filter hid would point at nothing. The tasks carry their links anyway ({@link Task#getLinks()}),
 * so what a link points at outside the board can still be read.
 *
 * @param by      what makes a line
 * @param lines   the lines, top to bottom; a line stands there even when it is empty
 * @param links   the links between the shown tasks
 * @param blocked the shown tasks that wait for a task that is not done — a {@code blocks} link
 *                points at them from a task whose status is not {@code DONE}
 * @param today   the day the board was built — what "overdue" counts from
 */
public record Board(BoardGrouping by, List<BoardLine> lines, List<TaskLinkView> links, Set<Long> blocked,
                    LocalDate today) {

    public Board {
        lines = List.copyOf(lines);
        links = List.copyOf(links);
        blocked = Set.copyOf(blocked);
    }

    /**
     * Lines the tasks up.
     *
     * @param by       what makes a line
     * @param shown    the tasks that passed the filter — in any order
     * @param every    every task of the storage, the hidden ones too: what decides which shown
     *                 task is blocked
     * @param projects every project, by name — the lines of {@link BoardGrouping#PROJECT}
     * @param today    the day the board is built
     * @return the board
     */
    public static Board build(final BoardGrouping by, final Collection<Task> shown, final Collection<Task> every,
                              final List<Project> projects, final LocalDate today) {
        final List<Task> ordered = new ArrayList<>(shown);
        ordered.sort(TaskSort.DUE.comparator(false));

        final List<BoardLine> lines = new ArrayList<>();
        switch (by) {
            case PRIORITY -> {
                for (int priority = Task.MIN_PRIORITY; priority <= Task.MAX_PRIORITY; priority++) {
                    final int line = priority;
                    lines.add(new BoardLine("P" + priority, lineTitle(priority),
                            ordered.stream().filter(task -> lineOf(task) == line).toList()));
                }
            }
            case STATUS -> {
                for (final TaskStatus status : TaskStatus.values()) {
                    lines.add(new BoardLine(status.name(), statusTitle(status),
                            ordered.stream().filter(task -> statusOf(task) == status).toList()));
                }
            }
            default -> {
                for (final Project project : projects) {
                    lines.add(new BoardLine("project " + project.getId(), project.getName(), ordered.stream()
                            .filter(task -> task.getParent() != null && project.getId() != null
                                    && project.getId().equals(task.getParent().getId())).toList()));
                }
                final List<Task> loose = ordered.stream().filter(task -> task.getParent() == null).toList();
                if (!loose.isEmpty()) {
                    lines.add(new BoardLine("none", "No project", loose));
                }
            }
        }

        final Set<Long> onBoard = new HashSet<>();
        for (final Task task : ordered) {
            onBoard.add(task.getId());
        }
        final List<TaskLinkView> links = new ArrayList<>();
        final Set<Long> blocked = new HashSet<>();
        for (final Task task : every) {
            for (final TaskLink link : task.getLinks()) {
                if (link.getTaskId() == null || !onBoard.contains(link.getTaskId())) {
                    continue;
                }
                if (link.getKind() == TaskLinkKind.BLOCKS && !isFinished(task)) {
                    blocked.add(link.getTaskId());
                }
                if (onBoard.contains(task.getId())) {
                    links.add(new TaskLinkView(task.getId(), link.getTaskId(), link.getKind()));
                }
            }
        }
        links.sort(Comparator.comparing(TaskLinkView::from).thenComparing(TaskLinkView::to));
        return new Board(by, lines, links, blocked, today);
    }

    /** Every task on the board, line by line. */
    public List<Task> shown() {
        final List<Task> tasks = new ArrayList<>();
        for (final BoardLine line : lines) {
            tasks.addAll(line.tasks());
        }
        return tasks;
    }

    /** A task on the board by id, or {@code null} when it is not on the board. */
    public Task task(final Long taskId) {
        for (final BoardLine line : lines) {
            for (final Task task : line.tasks()) {
                if (taskId != null && taskId.equals(task.getId())) {
                    return task;
                }
            }
        }
        return null;
    }

    /** The links a task on the board holds — to tasks on the board. */
    public List<TaskLinkView> outgoing(final Long taskId) {
        return links.stream().filter(link -> taskId.equals(link.from())).toList();
    }

    /** The links that point at a task on the board — from tasks on the board. */
    public List<TaskLinkView> incoming(final Long taskId) {
        return links.stream().filter(link -> taskId.equals(link.to())).toList();
    }

    /** Whether a task on the board waits for a task that is not done. */
    public boolean isBlocked(final Long taskId) {
        return blocked.contains(taskId);
    }

    /** The line a task is drawn as standing on when a priority is out of range: the lowest. */
    private static int lineOf(final Task task) {
        return task.getPriority() < Task.MIN_PRIORITY ? Task.MAX_PRIORITY : task.getPriority();
    }

    /** A missing status sorts first — the same convention the list's sort uses. */
    private static TaskStatus statusOf(final Task task) {
        return task.getStatus() == null ? TaskStatus.DRAFT : task.getStatus();
    }

    private static boolean isFinished(final Task task) {
        return task.getStatus() != null && task.getStatus().isFinished();
    }

    private static String lineTitle(final int priority) {
        return priority == Task.MIN_PRIORITY ? "Priority 1 — the highest" : "Priority " + priority;
    }

    private static String statusTitle(final TaskStatus status) {
        return switch (status) {
            case DRAFT -> "Draft";
            case OPEN -> "Open";
            case WIP -> "In progress";
            case DONE -> "Done";
        };
    }
}
