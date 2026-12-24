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

/** The comparison operators of the search-query criteria (FP-1a/FP-1b semantics,
 * pinned by the range/shaping suites).
 *
 * <p>Range-operator contract ({@code GT}, {@code GTE}, {@code LT}, {@code LTE},
 * {@code BETWEEN}, {@code IN}):
 * <ul>
 *   <li>{@code null} field values NEVER satisfy a range operator — {@code IS_NULL} /
 *       {@code IS_NOT_NULL} are the null tests;</li>
 *   <li>comparisons are per field type: numbers numerically, strings lexicographically,
 *       otherwise the {@code Comparable} contract;</li>
 *   <li>a comparable-type mismatch or a {@code null} criterion bound fails LOUDLY
 *       ({@code XdStorageRuntimeException}) — never a silently-empty result;</li>
 *   <li>on the ordered search-index tree the range family evaluates as a bounded ordered
 *       walk (early termination); on non-ordered surfaces it degrades to the scan with
 *       identical result semantics.</li>
 * </ul> */
public interface IXdStorageCriterionOperator {

    /**
     * QPOLISH (docs/tasks/2.3.0/22): the human operator name for the explain text and
     * the criterion {@code toString()} renders — the constants are anonymous classes
     * (their JVM toString is useless), so the name resolves by the constant identity.
     *
     * @param operator the constant to name
     * @return the human-readable operator name
     */
    static String humanName(final IXdStorageCriterionOperator operator) {
        if (operator == EQUALS) return "EQUALS";
        if (operator == NOT_EQUALS) return "NOT_EQUALS";
        if (operator == CONTAINS) return "CONTAINS";
        if (operator == GT) return "GT";
        if (operator == GTE) return "GTE";
        if (operator == LT) return "LT";
        if (operator == LTE) return "LTE";
        if (operator == BETWEEN) return "BETWEEN";
        if (operator == IN) return "IN";
        if (operator == IS_NULL) return "IS_NULL";
        if (operator == IS_NOT_NULL) return "IS_NOT_NULL";
        return String.valueOf(operator);
    }

    /** Passes when the indexed field value is {@code null}. The criterion value is ignored. */
    IXdStorageCriterionOperator IS_NULL = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return record.getFieldValue(fieldName) == null;
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue == null;
        }
    };

    /** Passes when the indexed field value is not {@code null}. The criterion value is ignored. */
    IXdStorageCriterionOperator IS_NOT_NULL = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return record.getFieldValue(fieldName) != null;
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue != null;
        }
    };

    /** Equality ({@code equals} semantics; {@code null} matches only {@code null}). */
    /**
     * Exact equality. The secondary-field EQUALS accepts both the enum constant and
     * its name string (EQIN, docs/tasks/2.3.0/21): the criterion enum normalizes to
     * its name before the comparison — the same normalization the IN ladder uses
     * (the javadoc's "the same normalization as the EQUALS seek" now holds on the
     * secondary field too). A collection-valued field equals the ELEMENT.
     */
    IXdStorageCriterionOperator EQUALS = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            // SECINDEX (docs/tasks/2.3.0/20): the COLLECTION secondary field (the
            // List<String> etc. admitted by the index gate) EQUALS the ELEMENT — the
            // multi-valued field matches when any element equals the criterion value
            if (objectValue instanceof java.util.Collection<?>) {
                if (criterionValue instanceof Enum) {
                    // EQIN (docs/tasks/2.3.0/21): the enum-constant criterion normalizes
                    // to its name string (the same ladder IN uses)
                    return ((java.util.Collection<?>) objectValue)
                            .contains(((Enum<?>) criterionValue).name());
                }
                return ((java.util.Collection<?>) objectValue).contains(criterionValue);
            }
            // EQIN (docs/tasks/2.3.0/21): the enum-constant criterion normalizes to its
            // name string BEFORE the comparison — the secondary-field EQUALS accepts both
            // the enum constant and its name string (the SEARCH-GUIDE both-forms contract;
            // the record values are the name strings by the build normalization)
            final Object normalizedCriterion = criterionValue instanceof Enum
                    ? ((Enum<?>) criterionValue).name() : criterionValue;
            boolean result;

            if (objectValue == null) {
                if (normalizedCriterion == null) {
                    result = true;
                } else {
                    result = false;
                }
            } else {
                result = objectValue.equals(normalizedCriterion);
            }

            return result;
        }
    };

    /** Negated equality: passes when the values differ, including a non-null field against a {@code null} criterion. */
    IXdStorageCriterionOperator NOT_EQUALS = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            boolean result;

            if (objectValue == null) {
                if (criterionValue == null) {
                    result = false;
                } else {
                    result = true;
                }
            } else {
                result = !objectValue.equals(criterionValue);
            }

            return result;
        }
    };

    /** Substring test for String fields: passes when the field value contains the criterion String (both must be
     * Strings). */
    IXdStorageCriterionOperator CONTAINS = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            boolean result;

            if (objectValue == null || !(objectValue instanceof String)) {
                result = false;
            } else if (criterionValue == null || !(criterionValue instanceof String)) {
                result = false;
            } else {
                result = ((String) objectValue).contains((String) criterionValue);
            }

            return result;
        }
    };

    // =========================================================================
    // FP-1a (docs/tasks/2.1.0/09): range operators. Comparison contract:
    //   - nulls NEVER satisfy a range operator (IS_NULL / IS_NOT_NULL are the null tests);
    //   - comparisons are per-field-type (numbers numerically, strings lexicographically,
    //     Comparable contract otherwise);
    //   - a comparable-type mismatch fails LOUDLY, never silently-empty;
    //   - a null/absent criterion bound fails loudly too — it is a query bug, not a filter.
    // On the ordered search-index tree GT/GTE/LT/LTE/BETWEEN evaluate as a bounded ordered
    // walk (early termination at the upper bound) and IN as one membership-filtered walk;
    // on any non-ordered surface they degrade to the scan with identical result semantics.
    // =========================================================================

    /** Strictly greater than the bound; {@code null} never passes; mixed types fail loudly. */
    IXdStorageCriterionOperator GT = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue != null && compareForRange(objectValue, criterionValue, "GT") > 0;
        }
    };

    /** Greater than or equal to the bound; {@code null} never passes; mixed types fail loudly. */
    IXdStorageCriterionOperator GTE = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue != null && compareForRange(objectValue, criterionValue, "GTE") >= 0;
        }
    };

    /** Strictly less than the bound; {@code null} never passes; mixed types fail loudly. */
    IXdStorageCriterionOperator LT = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue != null && compareForRange(objectValue, criterionValue, "LT") < 0;
        }
    };

    /** Less than or equal to the bound; {@code null} never passes; mixed types fail loudly. */
    IXdStorageCriterionOperator LTE = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            return objectValue != null && compareForRange(objectValue, criterionValue, "LTE") <= 0;
        }
    };

    /** Inside the inclusive {@code [from, to]} interval — the criterion value must be an
     * {@link XdStorageRange} (anything else fails loudly); {@code null} never passes. */
    IXdStorageCriterionOperator BETWEEN = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            if (!(criterionValue instanceof XdStorageRange)) {
                throw new XdStorageRuntimeException("BETWEEN requires an " + XdStorageRange.class.getSimpleName()
                        + " (from, to) criterion value, got "
                        + (criterionValue == null ? "null" : criterionValue.getClass().getName()));
            }
            if (objectValue == null) {
                return false;
            }
            final XdStorageRange range = (XdStorageRange) criterionValue;
            // both bounds INCLUSIVE (pinned contract, docs/tasks/2.1.0/09)
            return compareForRange(objectValue, range.getFrom(), "BETWEEN lower") >= 0
                    && compareForRange(objectValue, range.getTo(), "BETWEEN upper") <= 0;
        }
    };

    /** Ladder-membership against a Collection or array criterion value (anything else
     * fails loudly); {@code null} field values never pass. ENUMBOUNDS 73: the
     * membership compare runs through {@link #compareValues} — the same normalization
     * as the EQUALS seek (the task-70 fix) — so an enum field answers BOTH the
     * constant list and the name-string list (the raw {@code equals} answered the
     * string list silently empty: the restored enum value never equals a String). */
    IXdStorageCriterionOperator IN = new IXdStorageCriterionOperator() {
        @Override
        public boolean passed(final XdStorageSearchIndexRecord record, final String fieldName, final Object value) {
            return passed(record.getFieldValue(fieldName), value);
        }

        @Override
        public boolean passed(final Object objectValue, final Object criterionValue) {
            // nulls never satisfy the range-operator family (IN included)
            if (objectValue == null) {
                return false;
            }
            for (final Object candidate : valuesOf(criterionValue)) {
                if (candidate == null) {
                    continue;
                }
                if (compareValues(objectValue, candidate) == 0) {
                    return true;
                }
            }
            return false;
        }
    };

    /**
     * ENUMBOUNDS 73: the normalization ladder of the IN membership compare — the SAME
     * contract as the EQUALS seek's {@code XdStorageSearchIndexKey.compareValues} and
     * the child path's ladder (CHILDGAPS 76): the natural compare first (a
     * {@link ClassCastException} from a foreign-type pair falls through), then the
     * numeric-coercion pair, then the {@code String.valueOf} fallback (an enum's
     * string form is its constant name — the name-string IN list answers the same
     * records as the constant list). One comparison contract across all surfaces.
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
     * Comparison core of the range family: the caller guarantees a non-null
     * {@code objectValue} (null never satisfies — the operators short-circuit).
     *
     * @param objectValue the indexed field value (non-null)
     * @param bound       the criterion bound (must be non-null and comparable with the value)
     * @param operator    the operator name, for the failure message
     * @return a negative/zero/positive integer as {@code compareTo} answers
     * @throws XdStorageRuntimeException when the bound is {@code null}, the value is not
     *         {@code Comparable}, or the two types are not comparable with each other
     */
    static int compareForRange(final Object objectValue, final Object bound, final String operator) {
        if (bound == null) {
            throw new XdStorageRuntimeException("range operator " + operator
                    + " requires a non-null criterion bound — IS_NULL / IS_NOT_NULL are the null tests");
        }
        if (!(objectValue instanceof Comparable)) {
            throw new XdStorageRuntimeException("range operator " + operator + ": indexed value of type "
                    + objectValue.getClass().getName() + " is not Comparable — mixed-type comparison fails loudly");
        }
        try {
            return ((Comparable) objectValue).compareTo(bound);
        } catch (final ClassCastException e) {
            throw new XdStorageRuntimeException("range operator " + operator + ": indexed value of type "
                    + objectValue.getClass().getName() + " is not comparable with the criterion bound of type "
                    + bound.getClass().getName() + " — mixed-type comparison fails loudly", e);
        }
    }

    /**
     * Normalizes the {@code IN} criterion value to an iterable of candidates.
     *
     * @param criterionValue a {@link java.util.Collection} or an array
     * @return the candidates to test membership against
     * @throws XdStorageRuntimeException for any other type (and for {@code null})
     */
    static Iterable<?> valuesOf(final Object criterionValue) {
        if (criterionValue instanceof Collection) {
            return (Collection<?>) criterionValue;
        }
        if (criterionValue instanceof Object[]) {
            return java.util.Arrays.asList((Object[]) criterionValue);
        }
        throw new XdStorageRuntimeException("IN requires a Collection or an array criterion value, got "
                + (criterionValue == null ? "null" : criterionValue.getClass().getName()));
    }

    /**
     * Evaluates the operator against a record's indexed field.
     *
     * @param record    the index record being filtered
     * @param fieldName the indexed field to read
     * @param value     the criterion value (semantics per operator; ignored by the null tests)
     * @return {@code true} when the record passes
     */
    boolean passed(XdStorageSearchIndexRecord record, String fieldName, Object value);

    /**
     * Evaluates the operator against a raw value pair (the in-memory comparison form,
     * used for secondary criteria and for checks outside the index tree).
     *
     * @param objectValue    the indexed value (a {@code null} field value)
     * @param criterionValue the criterion value
     * @return {@code true} when the pair satisfies the operator
     */
    boolean passed(Object objectValue, Object criterionValue);
}
