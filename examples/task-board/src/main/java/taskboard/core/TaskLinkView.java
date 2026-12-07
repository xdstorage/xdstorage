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

import taskboard.model.TaskLinkKind;

/**
 * A link as the commands and the board hand it out: from which task, to which, and what it means.
 *
 * @param from the id of the task that holds the link
 * @param to   the id of the task it points to
 * @param kind what the link means
 */
public record TaskLinkView(Long from, Long to, TaskLinkKind kind) {

    /** {@code #7 → #12 (blocks)} */
    @Override
    public String toString() {
        return "#" + from + " → #" + to + " (" + (kind == null ? "?" : kind.word()) + ")";
    }
}
