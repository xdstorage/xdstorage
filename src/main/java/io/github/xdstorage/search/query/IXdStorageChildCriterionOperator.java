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

import io.github.xdstorage.exceptions.XdStorageRuntimeException;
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
 * String} gate that silently emptied every non-String cell is gone.</p>
 *
 * <p>CHILDRANGE (docs/tasks/2.3.0/02): the operator set expands beyond EQUALS with
 * the primary path's membership/range family — {@link #IN}, {@link #GT}, {@link #GTE},
 * {@link #LT}, {@link #LTE}, {@link #BETWEEN}. The child copies live INSIDE the
 * parent's index record (the flattened-copy model): there is no child-side tree to
 * walk, so the whole family evaluates as the PER-RECORD FILTER over the copies —
 * the scan-shaped semantics, labeled honestly by {@code explain()}. The contracts
 * mirror the primary range family exactly: a {@code null} copy never passes (the
 * null tests are the primary path's IS_NULL/IS_NOT_NULL), a {@code null} bound and
 * a foreign-type pair fail LOUDLY, {@code BETWEEN} is inclusive on both ends and
 * demands an {@link XdStorageRange} value, {@code IN} demands a Collection/array.
 * An enum pair orders by NAME (the copies' stored shape — the TME9 law; the
 * byOrdinal explicit-order API is the primary-path feature).</p> */
public interface IXdStorageChildCriterionOperator {

    /**
     * The human operator name for the explain text and the criterion renders — the
     * constants are anonymous classes (their JVM toString is useless), so the name
     * resolves by the constant identity (the QPOLISH dictionary style).
     *
     * @param operator the constant to name
     * @return the human-readable operator name
     */
    static String humanName(final IXdStorageChildCriterionOperator operator) {
        if (operator == EQUALS) return "EQUALS";
        if (operator == IN) return "IN";
        if (operator == GT) return "GT";
        if (operator == GTE) return "GTE";
        if (operator == LT) return "LT";
        if (operator == LTE) return "LTE";
        if (operator == BETWEEN) return "BETWEEN";
        if (operator == IS_NULL) return "IS_NULL";
        if (operator == IS_NOT_NULL) return "IS_NOT_NULL";
        if (operator == CONTAINS) return "CONTAINS";
        return String.valueOf(operator);
    }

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

    /** CHILDRANGE: ladder-membership against a Collection/array criterion value — the
     * union of the per-value EQUALS over the copies; a {@code null} copy never passes;
     * a non-Collection value fails loudly (the primary IN contract mirrored). */
    IXdStorageChildCriterionOperator IN = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            final Iterable<?> candidates = IXdStorageCriterionOperator.valuesOf(value);
            final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
            for (final Object objectValue : indexValue) {
                if (objectValue == null) {
                    continue; // the null copies never pass — the range-family contract
                }
                for (final Object candidate : candidates) {
                    if (candidate == null) {
                        continue;
                    }
                    if (compareValues(objectValue, candidate) == 0) {
                        return true;
                    }
                }
            }
            return false;
        }
    };

    /** CHILDRANGE: strictly greater than the bound on some child copy; a {@code null}
     * copy never passes; a foreign-type pair fails loudly. */
    IXdStorageChildCriterionOperator GT = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            return anyCopyPasses(record, childFieldName, cl, fieldName, value, "GT", 1);
        }
    };

    /** CHILDRANGE: greater than or equal to the bound on some child copy. */
    IXdStorageChildCriterionOperator GTE = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            return anyCopyPasses(record, childFieldName, cl, fieldName, value, "GTE", 2);
        }
    };

    /** CHILDRANGE: strictly less than the bound on some child copy. */
    IXdStorageChildCriterionOperator LT = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            return anyCopyPasses(record, childFieldName, cl, fieldName, value, "LT", 3);
        }
    };

    /** CHILDRANGE: less than or equal to the bound on some child copy. */
    IXdStorageChildCriterionOperator LTE = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            return anyCopyPasses(record, childFieldName, cl, fieldName, value, "LTE", 4);
        }
    };

    /** CHILDRANGE: the inclusive {@code [from, to]} interval on some child copy — the
     * criterion value must be an {@link XdStorageRange} (anything else fails loudly);
     * both ends INCLUSIVE (the pinned primary contract mirrored); a {@code null} copy
     * never passes. */
    IXdStorageChildCriterionOperator BETWEEN = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            if (!(value instanceof XdStorageRange)) {
                throw new XdStorageRuntimeException("child BETWEEN requires an " + XdStorageRange.class.getSimpleName()
                        + " (from, to) criterion value, got "
                        + (value == null ? "null" : value.getClass().getName()));
            }
            final XdStorageRange range = (XdStorageRange) value;
            final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
            for (final Object objectValue : indexValue) {
                if (objectValue == null) {
                    continue; // the null copies never pass
                }
                if (compareForRange(objectValue, range.getFrom(), "BETWEEN lower") >= 0
                        && compareForRange(objectValue, range.getTo(), "BETWEEN upper") <= 0) {
                    return true;
                }
            }
            return false;
        }
    };

    /** APPASKS A-5: passes when the child field is ABSENT for this record — no copies
     * at all (the records without this child = the back-reference null) or every copy
     * carries a null value. The honest null: {@code null} to {@code null}, never a
     * string form. */
    IXdStorageChildCriterionOperator IS_NULL = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
            if (indexValue == null || indexValue.isEmpty()) {
                return true; // the absence of the copies IS the null
            }
            for (final Object objectValue : indexValue) {
                if (objectValue != null) {
                    return false;
                }
            }
            return true;
        }
    };

    /** APPASKS A-5: passes when at least one child copy carries a non-null value for
     * the field (the copies exist AND the field is present in at least one of them). */
    IXdStorageChildCriterionOperator IS_NOT_NULL = new IXdStorageChildCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String childFieldName, final Class<?> cl,
                final String fieldName, final Object value) {
            final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
            if (indexValue == null) {
                return false;
            }
            for (final Object objectValue : indexValue) {
                if (objectValue != null) {
                    return true;
                }
            }
            return false;
        }
    };

    /**
     * The shared per-copy range evaluation of GT/GTE/LT/LTE (the release=8 constraint
     * makes it a public static — part of the interface's surface, documented as the
     * family's helper): the comparison kind is encoded by {@code kind}
     * (1 = &gt;0, 2 = &ge;0, 3 = &lt;0, 4 = &le;0).
     *
     * @param record         the index record being filtered
     * @param childFieldName the parent's child-collection field
     * @param cl             the child class
     * @param fieldName      the child's field to compare
     * @param bound          the criterion bound
     * @param operator       the operator name, for the loud-failure message
     * @param kind           the comparison shape (1 = &gt;0, 2 = &ge;0, 3 = &lt;0, 4 = &le;0)
     * @return {@code true} when at least one non-null copy satisfies the comparison
     */
    static boolean anyCopyPasses(final XdStorageSearchIndexRecord record, final String childFieldName,
            final Class<?> cl, final String fieldName, final Object bound, final String operator, final int kind) {
        final Collection<Object> indexValue = record.getChildFieldValue(childFieldName, cl, fieldName);
        for (final Object objectValue : indexValue) {
            if (objectValue == null) {
                continue; // the null copies never pass
            }
            final int cmp = compareForRange(objectValue, bound, operator);
            final boolean passes;
            if (kind == 1) {
                passes = cmp > 0;
            } else if (kind == 2) {
                passes = cmp >= 0;
            } else if (kind == 3) {
                passes = cmp < 0;
            } else {
                passes = cmp <= 0;
            }
            if (passes) {
                return true;
            }
        }
        return false;
    }

    /**
     * CHILDRANGE: the comparison core of the child range family — the primary
     * {@code compareForRange} contract mirrored for the copies. An enum pair orders
     * by NAME (the copies' stored shape — the TME9 law; the copies' YAML round-trip
     * makes the name string the reopen form, so the name order is the only order the
     * copies can honestly serve). A {@code null} bound, a non-Comparable copy or a
     * foreign-type pair fail LOUDLY — never a silently-empty answer.
     *
     * @param copyValue the child copy's field value (non-null — the caller skips the nulls)
     * @param bound     the criterion bound (must be non-null and comparable with the copy)
     * @param operator  the operator name, for the failure message
     * @return a negative/zero/positive integer as the compare answers
     * @throws XdStorageRuntimeException when the bound is {@code null}, the copy is not
     *         {@code Comparable}, or the two types are not comparable with each other
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static int compareForRange(final Object copyValue, final Object bound, final String operator) {
        if (bound == null) {
            throw new XdStorageRuntimeException("child range operator " + operator
                    + " requires a non-null criterion bound — the null copies never pass, and a null "
                    + "bound is a query bug, not a filter");
        }
        if (copyValue instanceof Enum || bound instanceof Enum) {
            return String.valueOf(copyValue).compareTo(String.valueOf(bound));
        }
        if (!(copyValue instanceof Comparable)) {
            throw new XdStorageRuntimeException("child range operator " + operator + ": child copy value of type "
                    + copyValue.getClass().getName() + " is not Comparable — mixed-type comparison fails loudly");
        }
        try {
            return ((Comparable) copyValue).compareTo(bound);
        } catch (final ClassCastException e) {
            throw new XdStorageRuntimeException("child range operator " + operator + ": child copy value of type "
                    + copyValue.getClass().getName() + " is not comparable with the criterion bound of type "
                    + bound.getClass().getName() + " — mixed-type comparison fails loudly", e);
        }
    }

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
