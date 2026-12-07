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

package taskboard.model;

import java.util.Objects;

/**
 * One link of a task to another: the other task's id and what the link means.
 * <p>
 * A link is an id, not an object reference — the same choice the tags made ({@link Task}). So the
 * link is the application's to keep in step: deleting a task removes every link to it in the same
 * transaction ({@code TaskManager.deleteTasks}), and a link never reaches the engine's
 * foreign-key rules.
 */
public class TaskLink {

    private Long taskId;

    private TaskLinkKind kind;

    public TaskLink() {
    }

    /**
     * A link to a task.
     *
     * @param taskId the other task's id
     * @param kind   what the link means
     */
    public TaskLink(final Long taskId, final TaskLinkKind kind) {
        this.taskId = taskId;
        this.kind = kind;
    }

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(final Long taskId) {
        this.taskId = taskId;
    }

    public TaskLinkKind getKind() {
        return kind;
    }

    public void setKind(final TaskLinkKind kind) {
        this.kind = kind;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TaskLink)) {
            return false;
        }
        final TaskLink link = (TaskLink) other;
        return Objects.equals(taskId, link.taskId) && kind == link.kind;
    }

    @Override
    public int hashCode() {
        return Objects.hash(taskId, kind);
    }

    @Override
    public String toString() {
        return "#" + taskId + " (" + (kind == null ? "?" : kind.word()) + ")";
    }
}
