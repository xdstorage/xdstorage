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

package io.github.xdstorage.search.query;

import io.github.xdstorage.search.data.XdStorageSearchIndexRecord;

import java.util.Collection;

/** A criterion operator that reaches through a child field: the record's child
 * collection (declared via {@code @XdStorageObjectChildSearchIndex}) is consulted and
 * the operator passes when at least one child satisfies it.
 *
 * <p>CHILDGAPS 76: the child compare runs through the engine's normalization ladder
 * ({@link #compareValues}) — the same contract as the primary path (the task-70
 * fix) — so an enum child field answers both forms (the constant and its name
 * string), a numeric child field answers numerically, and a numeric-typed criterion
 * value coerces against a numeric-looking String copy. The raw {@code instanceof
 * String} gate that silently emptied every non-String cell is gone.</p> */
public interface IXdStorageChildCriterionOperator {

    /**
     * Passes when some child copy of the record's child field equals the criterion
     * value through {@link #compareValues} — exact equality with the engine's
     * normalization (per-child; a {@code null} on either side never matches).
     */
    IXdStorageChildCriterionOperator EQUALS = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            boolean result = false;

            final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
            for (final Object objectValue : indexValue) {
                if (objectValue == null || value == null) {
                    result = false;
                } else {
                    result = compareValues(objectValue, value) == 0;
                }
                if (result) {
                    break;
                }
            }
            return result;
        }
    };

    /**
     * The pre-76 name. Despite the name it never was substring containment — the
     * operator is exact equality, now under its honest name {@link #EQUALS}.
     *
     * @deprecated use {@link #EQUALS}; the CONTAINS name suggested containment
     *     semantics the operator never had (the API-clarification pass of CHILDGAPS
     *     76 — the behavior is unchanged, the constant keeps working)
     */
    @Deprecated
    IXdStorageChildCriterionOperator CONTAINS = EQUALS;

    /**
     * CHILDGAPS 76: the normalization ladder of the child-criterion compare — the
     * SAME contract as the primary path's task-70 compareValues
     * ({@code XdStorageSearchIndexKey}) and the node-level {@code compareMixedKeys}:
     * the natural compare first (a {@link ClassCastException} from a foreign-type
     * pair falls through), then the numeric-coercion pair (both sides parse as
     * {@code long} — a numeric-typed criterion coerces against a numeric-looking
     * String copy), then the {@code String.valueOf} fallback (an enum's string form
     * is its constant name — the enum child field answers both forms; the stored
     * copy's YAML round-trip makes the string form the reopen shape). One comparison
     * contract across all three surfaces: the tree nodes, the search keys, the child
     * copies.
     *
     * @param a the left value (non-null)
     * @param b the right value (non-null)
     * @return a negative/zero/positive integer as {@code a} orders before/equal/after {@code b}
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static int compareValues(final Object a, final Object b) {
        // TME9 (docs/tasks/2.3.0/07): an enum's natural compareTo is the DECLARATION
        // order; the documented search order for the enum keys is alphabetical by name.
        // The fast path silently served the declaration order for the live-enum pairs —
        // the same tree compared by two orders across the reload. The enum keys take
        // the string fallback unconditionally, live or restored.
        if (a instanceof Enum || b instanceof Enum) {
            return String.valueOf(a).compareTo(String.valueOf(b));
        }
        try {
            return ((Comparable) a).compareTo(b);
        } catch (final ClassCastException ignored) {
            // the different runtime types — fall through to the ladders
        }
        final Long aLong = tryParseLong(a);
        final Long bLong = tryParseLong(b);
        if (aLong != null && bLong != null) {
            return aLong.compareTo(bLong);
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    /**
     * The numeric-coercion probe of {@link #compareValues}.
     *
     * @param value the value to probe (non-null)
     * @return the parsed {@code long}, or {@code null} when the value is not numeric-looking
     */
    static Long tryParseLong(final Object value) {
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (final NumberFormatException notNumeric) {
            return null;
        }
    }

    /**
     * Evaluates the operator against the record's child collection.
     *
     * @param record         the index record being filtered
     * @param childFieldName the parent's child-collection field to look through
     * @param cl             the child class
     * @param fieldName      the child's field to compare
     * @param value          the criterion value
     * @return {@code true} when at least one child satisfies the operator
     */
    boolean passed(XdStorageSearchIndexRecord record, final String childFieldName, Class<?> cl, String fieldName, Object
            value);
}
