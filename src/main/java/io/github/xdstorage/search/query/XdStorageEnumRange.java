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

/**
 * ENUMRANGE (docs/tasks/2.3.0/01): criterion value of the {@code BETWEEN} operator
 * over an ENUM-typed indexed field — the inclusive {@code [lower..upper]} interval
 * with the order NAMED IN THE API. The search tree orders the enum keys by NAME
 * alphabetically (the shared ladder's string fallback) while the enum's natural
 * {@code compareTo} orders by the declaration ordinal — a range answer depends on
 * which order the caller expects, so the caller names it and the ambiguous
 * plain-form bounds (a bare {@link XdStorageRange} over an enum tree) refuse loudly
 * naming these API forms.
 *
 * <p>Usage, over the existing {@code BETWEEN} operator on the primary criterion:</p>
 *
 * <pre>{@code
 * new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
 *         IXdStorageCriterionOperator.BETWEEN, XdStorageEnumRange.byName(Stage.DRAFT, Stage.OPEN)), null)
 * }</pre>
 *
 * <p>Two orders:</p>
 * <ul>
 *   <li>{@link #byName} — the NAME-alphabetical order, the tree's own order: a pure
 *       bounded walk (the fastest form; both bounds may be two constants of one enum
 *       class or two name strings — ONE form per range).</li>
 *   <li>{@link #byOrdinal} — the DECLARATION-ordinal order: a per-record fetch-filter
 *       over the name-ordered walk (the whole index is walked, each record's value is
 *       resolved to its ordinal and compared inclusively) — the scan-shaped plan,
 *       labeled honestly by {@code explain()}. Both bounds must be two constants of
 *       ONE enum class.</li>
 * </ul>
 *
 * <p>The mixed bound forms (a constant on one end, a string on the other), the
 * cross-class bounds and the numeric bounds refuse at construction — never a silent
 * ladder guess. The numeric bounds over an enum tree keep the 2.2.0 loud refusal
 * (ENUMBOUNDS 73 — the genuinely foreign types).</p>
 */
public class XdStorageEnumRange extends XdStorageRange {

    /** The order contract of an enum range — the question 2.2.0 refused to guess. */
    public enum Order {
        /** The NAME-alphabetical order — the tree's own order; the pure bounded walk. */
        BY_NAME,
        /** The DECLARATION-ordinal order — the fetch-filter over the name-ordered walk. */
        BY_ORDINAL
    }

    private final Order order;
    private final Class<? extends Enum<?>> enumClass;
    private final String nameFrom;
    private final String nameTo;
    private final int ordinalFrom;
    private final int ordinalTo;

    private XdStorageEnumRange(final Order order, final Object from, final Object to,
            final Class<? extends Enum<?>> enumClass, final String nameFrom, final String nameTo,
            final int ordinalFrom, final int ordinalTo) {
        super(from, to);
        this.order = order;
        this.enumClass = enumClass;
        this.nameFrom = nameFrom;
        this.nameTo = nameTo;
        this.ordinalFrom = ordinalFrom;
        this.ordinalTo = ordinalTo;
    }

    /**
     * The NAME-alphabetical range — the tree's own order, the pure bounded walk.
     * Both bounds must be ONE form: two constants of one enum class, or two name
     * strings (anything else — a mixed pair, a cross-class pair, a numeric bound —
     * refuses loudly here, never a silent normalization guess).
     *
     * @param from the inclusive lower bound (a constant or its name string)
     * @param to   the inclusive upper bound (the same form as {@code from})
     * @return the named-order range for the {@code BETWEEN} operator
     * @throws XdStorageRuntimeException when the forms are mixed, the classes differ,
     *         a bound is numeric or {@code null}
     */
    public static XdStorageEnumRange byName(final Object from, final Object to) {
        if (from instanceof String && to instanceof String) {
            return new XdStorageEnumRange(Order.BY_NAME, from, to, null, (String) from, (String) to, -1, -1);
        }
        if (from instanceof Enum && to instanceof Enum) {
            final Enum<?> lower = (Enum<?>) from;
            final Enum<?> upper = (Enum<?>) to;
            if (!lower.getDeclaringClass().equals(upper.getDeclaringClass())) {
                throw new XdStorageRuntimeException("XdStorageEnumRange.byName requires the bounds of ONE enum "
                        + "class, got " + lower.getDeclaringClass().getName() + " and "
                        + upper.getDeclaringClass().getName() + " — the mixed-class bounds would guess a "
                        + "normalization; pass two constants of the indexed field's own enum (or two name "
                        + "strings). The order contract: byName = the name-alphabetical walk, "
                        + "byOrdinal = the declaration-ordinal fetch-filter");
            }
            return new XdStorageEnumRange(Order.BY_NAME, from, to, lower.getDeclaringClass(), lower.name(),
                    upper.name(), lower.ordinal(), upper.ordinal());
        }
        throw new XdStorageRuntimeException("XdStorageEnumRange.byName requires the SAME bound form — two "
                + "constants of one enum class or two name strings; got "
                + typeName(from) + " and " + typeName(to) + ". The mixed bounds would guess a "
                + "normalization; for the declaration-ordinal order use byOrdinal(lower, upper) "
                + "(two constants of one class), for the name-alphabetical order keep byName with "
                + "one form per range");
    }

    /**
     * The DECLARATION-ordinal range — the enum's natural {@code compareTo} order,
     * served as a per-record fetch-filter over the name-ordered walk (the scan-shaped
     * plan; {@code explain()} labels it honestly). Both bounds must be two constants
     * of ONE enum class — a string bound has no ordinal.
     *
     * @param from the inclusive lower constant
     * @param to   the inclusive upper constant of the same enum class
     * @return the named-order range for the {@code BETWEEN} operator
     * @throws XdStorageRuntimeException when the bounds are not two constants of one
     *         enum class (a string/numeric/mixed pair)
     */
    public static XdStorageEnumRange byOrdinal(final Object from, final Object to) {
        if (from instanceof Enum && to instanceof Enum) {
            final Enum<?> lower = (Enum<?>) from;
            final Enum<?> upper = (Enum<?>) to;
            if (!lower.getDeclaringClass().equals(upper.getDeclaringClass())) {
                throw new XdStorageRuntimeException("XdStorageEnumRange.byOrdinal requires the bounds of ONE "
                        + "enum class (the ordinal is defined within one declaration), got "
                        + lower.getDeclaringClass().getName() + " and " + upper.getDeclaringClass().getName()
                        + "; for the name-alphabetical order use byName(lower, upper)");
            }
            return new XdStorageEnumRange(Order.BY_ORDINAL, from, to, lower.getDeclaringClass(), lower.name(),
                    upper.name(), lower.ordinal(), upper.ordinal());
        }
        throw new XdStorageRuntimeException("XdStorageEnumRange.byOrdinal requires two enum constants of ONE "
                + "class (the declaration-ordinal order is defined on constants); got "
                + typeName(from) + " and " + typeName(to) + ". A string bound has no ordinal — "
                + "use byName(lower, upper) for the name-alphabetical order (two name strings or "
                + "two constants of one class)");
    }

    private static String typeName(final Object value) {
        return value == null ? "null" : value instanceof Enum
                ? "the constant " + ((Enum<?>) value).getDeclaringClass().getSimpleName() + "." + value
                : "the " + value.getClass().getSimpleName() + " " + value;
    }

    /** The named order of this range.
     * @return the order
     */
    public Order getOrder() {
        return order;
    }

    /** The lower bound's name (the normalized walk key for {@code byName}).
     * @return the name from
     */
    public String getNameFrom() {
        return nameFrom;
    }

    /** The upper bound's name (the normalized walk key for {@code byName}).
     * @return the name to
     */
    public String getNameTo() {
        return nameTo;
    }

    /**
     * The per-record test of the named-order range. The record value arrives as the
     * enum constant (live) or its name string (the YAML round-trip shape) — both
     * resolve through this range's order.
     *
     * @param recordValue the record's primary value ({@code null} never passes —
     *                    the range-operator contract)
     * @return {@code true} when the value is inside the inclusive interval in the
     *         named order
     */
    public boolean recordPasses(final Object recordValue) {
        if (recordValue == null) {
            return false;
        }
        if (order == Order.BY_NAME) {
            final String name = nameOf(recordValue);
            return name != null && name.compareTo(nameFrom) >= 0 && name.compareTo(nameTo) <= 0;
        }
        final Integer ordinal = ordinalOf(recordValue);
        return ordinal != null && ordinal >= ordinalFrom && ordinal <= ordinalTo;
    }

    private static String nameOf(final Object value) {
        if (value instanceof Enum) {
            return ((Enum<?>) value).name();
        }
        if (value instanceof String) {
            return (String) value;
        }
        return null;
    }

    private Integer ordinalOf(final Object value) {
        if (value instanceof Enum) {
            return ((Enum<?>) value).ordinal();
        }
        if (value instanceof String && enumClass != null) {
            try {
                return Enum.valueOf(enumClass.asSubclass(Enum.class), (String) value).ordinal();
            } catch (final IllegalArgumentException unknownName) {
                // a stored name outside the declared constants — the ordinal is
                // undefined, the record cannot sit inside any ordinal range
                return null;
            }
        }
        return null;
    }

    /** {@code "[DRAFT..OPEN byName]"} — the interval with the named order. */
    @Override
    public String toString() {
        return "[" + getFrom() + ".." + getTo() + " " + (order == Order.BY_NAME ? "byName" : "byOrdinal") + "]";
    }
}
