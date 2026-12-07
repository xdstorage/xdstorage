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

import java.util.Arrays;
import java.util.Locale;

/**
 * What makes a line of the board. Inside a line the tasks stand by due date, the most urgent
 * first; a task without a due date stands after them.
 */
public enum BoardGrouping {

    /** One line per priority — {@code P1} on top, {@code P5} at the bottom. The board's default. */
    PRIORITY("priority"),

    /** One line per project, by name; a last line for the tasks of no project. */
    PROJECT("project"),

    /** One line per status — draft, open, in progress, done. */
    STATUS("status");

    private final String option;

    BoardGrouping(final String option) {
        this.option = option;
    }

    /** The name as {@code --by} takes it. */
    public String option() {
        return option;
    }

    /**
     * Resolves a {@code --by} value.
     *
     * @param text the value as typed
     * @return the grouping
     * @throws IllegalArgumentException when the value names no grouping
     */
    public static BoardGrouping parse(final String text) {
        for (final BoardGrouping grouping : values()) {
            if (grouping.option.equalsIgnoreCase(text.trim())) {
                return grouping;
            }
        }
        throw new IllegalArgumentException("unknown grouping '" + text + "' — expected one of: "
                + String.join(", ", Arrays.stream(values()).map(BoardGrouping::option).toList()));
    }

    /** What the option and the JSON spell. */
    public String word() {
        return option.toLowerCase(Locale.ROOT);
    }
}
