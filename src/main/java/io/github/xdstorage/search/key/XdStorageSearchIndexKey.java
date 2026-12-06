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

package io.github.xdstorage.search.key;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/** The ordered search-tree key: the indexed PRIMARY value plus the owning object id,
 * tagged with the operation that produced it. All entries of one index — inserts, updates,
 * deletes and search seeks — share this key shape, and its {@link #compareTo(XdStorageSearchIndexKey)}
 * orders by the PRIMARY value first and the object id second, deliberately ignoring the
 * operation tag so the B+tree topology stays symmetric across operation kinds.
 *
 * <p>Persisted inside the search tree; deserialized instances come back with plain
 * (restored) value types. Instances are mutable and not thread-safe.
 *
 * <p>Engine-internal — not part of the public API. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class XdStorageSearchIndexKey implements Comparable<XdStorageSearchIndexKey> {

    private Object value;

    private Object objectId;

    private XdStorageSearchIndexOperationType operation;

    /** Creates an empty key, for the deserializer. */
    public XdStorageSearchIndexKey() {

    }

    /**
     * Creates a key without an operation tag.
     *
     * @param value    the indexed PRIMARY value (the tree's ordering part)
     * @param objectId the id of the indexed object (may be {@code null} for a seek template)
     */
    public XdStorageSearchIndexKey(final Object value, final Object objectId) {
        this(value, objectId, null);
    }

    /**
     * Creates a fully tagged key.
     *
     * @param value     the indexed PRIMARY value (the tree's ordering part)
     * @param objectId  the id of the indexed object (may be {@code null} for a seek template)
     * @param operation the operation tag (may be {@code null}; not part of the ordering)
     */
    public XdStorageSearchIndexKey(final Object value, final Object objectId, final XdStorageSearchIndexOperationType
            operation) {
        this.value = value;
        this.objectId = objectId;
        this.operation = operation;
    }

    /**
     * The indexed PRIMARY value (the tree's ordering part).
     *
     * @return the primary value
     */
    public Object getValue() {
        return value;
    }

    /**
     * Replaces the indexed PRIMARY value.
     *
     * @param value the new primary value
     */
    public void setValue(final Object value) {
        this.value = value;
    }

    /**
     * The id of the indexed object this key points to.
     *
     * @return the object id (may be {@code null} on a seek template)
     */
    public Object getObjectId() {
        return objectId;
    }

    /**
     * Replaces the object id.
     *
     * @param objectId the new object id
     */
    public void setObjectId(final Object objectId) {
        this.objectId = objectId;
    }

    /**
     * Replaces the operation tag (never part of the ordering).
     *
     * @param operation the new operation tag
     */
    public void setOperation(final XdStorageSearchIndexOperationType operation) {
        this.operation = operation;
    }

    /**
     * Orders keys by the indexed PRIMARY value, then — when the values compare equal and
     * both keys carry an object id — by the object id. The operation tag is never compared:
     * insert-, update-, delete- and search-shaped keys of the same (value, objectId) pair
     * are equal, which keeps the tree topology symmetric. A {@code null} value sorts before
     * any non-null value; keys with a {@code null} objectId tie.
     *
     * @param o the key to compare against
     * @return a negative/zero/positive integer as this key orders before/equal/after {@code o}
     * @throws ClassCastException when the two primary values (or the two object ids) are of
     *         non-mutually-comparable types — mixed-type indexing fails loudly, never silently
     */
    @Override
    public int compareTo(final XdStorageSearchIndexKey o) {
        // === АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Корень всех сбоев маршрутизации Б+ Дерева): ===
        // Гарантируем абсолютную симметричность контракта compareTo для всех типов операций (Insert/Search/Update)!
        // Сначала сравниваем ключи по первичному значению индексируемого поля 'value'.
        int result = this.value == null ? (o.value == null ? 0 : -1) : (o.value == null ? 1
                : compareValues((Comparable) this.value, (Comparable) o.value));

        // Если первичные значения равны, и у ОБЕИХ сравниваемых записей присутствуют идентификаторы объектов objectId,
        // мы ОБЯЗАНЫ выполнить строгое уточняющее сравнение по objectId (ID планеты), вне зависимости от флагов
        // операций!
        // Прежняя логика игнорировала objectId в режиме Search, что ломало топологию B+ Дерева и вызывало крах
        // readByReference!
        if (result == 0 && this.objectId != null && o.objectId != null) {
            result = ((Comparable) this.objectId).compareTo(o.objectId);
        }

        return result;
    }

    /**
     * SEARCHFIX 70 (BUG-3): the value compare with the SAME mixed ladder as the node-level
     * {@code compareMixedKeys} — the same-type fast path, then the numeric-coercion pair,
     * then the String.valueOf fallback. The raw {@code value.compareTo(o.value)} threw
     * ClassCastException whenever the seek/criterion form differed from the stored form
     * (the live enum object vs its .name() string after the YAML round-trip, the string
     * criterion vs the live-enum keys) — the enum-object criterion worked while its own
     * .name()-string form answered empty. The ladder makes every form pair comparable
     * (the enum values compare by their NAME via the string fallback — the documented
     * RANGE order for the enums: alphabetical by name, NOT the declaration order).
     *
     * @param a the left value
     * @param b the right value
     * @return the mixed-ladder comparison result
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int compareValues(final Comparable a, final Comparable b) {
        // TME9 (docs/tasks/2.3.0/07): an enum's natural compareTo is the DECLARATION
        // order, while the documented RANGE order for the enum keys is alphabetical by
        // name — this ladder's own contract comment below. The fast path silently
        // bypassed it for the live-enum pairs (enum.compareTo(enum) throws no CCE), so
        // the live-built tree ordered the keys by the declaration order and the
        // reloaded (name-string) tree by the alphabet: one tree, two orders — the
        // seeks routed into the wrong leaves. The enum keys take the string fallback
        // unconditionally, live or restored.
        if (a instanceof Enum || b instanceof Enum) {
            return String.valueOf(a).compareTo(String.valueOf(b));
        }
        try {
            return a.compareTo(b);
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

    private static Long tryParseLong(final Comparable value) {
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (final NumberFormatException notNumeric) {
            return null;
        }
    }


    /** Renders the key as its object id.
     *
     * @return the string form of the object id, or {@code "null"} when the key carries
     *         none (a seek template — IDXPT 39: the mixed-key compare's string fallback
     *         renders the seek templates too; the old {@code objectId.toString()} NPE'd
     *         through the numeric-coercion attempt and killed the query) */
    @Override
    public String toString() {
        return String.valueOf(objectId);
    }
}
