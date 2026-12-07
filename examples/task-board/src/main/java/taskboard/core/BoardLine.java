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

import taskboard.model.Task;

import java.util.List;

/**
 * One line of the board: its tasks in the order they stand.
 *
 * @param key   what the JSON and the option spell — {@code P1}, a status name, a project id
 * @param title what the board writes on the line
 * @param tasks the tasks on the line, by due date
 */
public record BoardLine(String key, String title, List<Task> tasks) {

    public BoardLine {
        tasks = List.copyOf(tasks);
    }

    /** Whether the line holds no task. */
    public boolean isEmpty() {
        return tasks.isEmpty();
    }
}
