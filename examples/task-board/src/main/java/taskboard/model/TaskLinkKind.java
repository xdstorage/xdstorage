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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What a link between two tasks means. A link is stored on the task it starts from
 * ({@link Task#getLinks()}) and names the task it points to.
 * <p>
 * The names are what the storage holds (an enum is stored as its constant name) and what every
 * command accepts; {@link #parse(String)} also takes a few lower-case aliases.
 */
public enum TaskLinkKind {

    /** The task holding the link must be done before the task it points to can start. */
    BLOCKS,

    /** Related work — a reference from one task to another; neither task blocks the other. */
    RELATES;

    /** The aliases by their lower-case spelling. */
    private static final Map<String, TaskLinkKind> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("block", BLOCKS);
        ALIASES.put("before", BLOCKS);
        ALIASES.put("relate", RELATES);
        ALIASES.put("related", RELATES);
        ALIASES.put("ref", RELATES);
        ALIASES.put("reference", RELATES);
    }

    /** The kind in lower case — how the JSON and the text spell it. */
    public String word() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * The aliases {@link #parse(String)} takes besides the constant names, by lower-case spelling.
     *
     * @return the aliases in the order the help lists them
     */
    public static Map<String, TaskLinkKind> aliases() {
        return Collections.unmodifiableMap(ALIASES);
    }

    /**
     * Resolves a kind from a command-line or JSON value: the constant name in any case, or one of
     * the aliases {@code block} / {@code before} ({@code BLOCKS}) and {@code relate} /
     * {@code related} / {@code ref} / {@code reference} ({@code RELATES}).
     *
     * @param value the text to resolve; blank values are refused
     * @return the resolved kind
     * @throws IllegalArgumentException when the value matches no kind (the message names them all)
     */
    public static TaskLinkKind parse(final String value) {
        if (value != null) {
            final String text = value.trim();
            for (final TaskLinkKind kind : values()) {
                if (kind.name().equalsIgnoreCase(text)) {
                    return kind;
                }
            }
            final TaskLinkKind alias = ALIASES.get(text.toLowerCase(Locale.ROOT));
            if (alias != null) {
                return alias;
            }
        }
        throw new IllegalArgumentException(
                "unknown link kind '" + value + "' — expected one of: blocks, relates");
    }
}
