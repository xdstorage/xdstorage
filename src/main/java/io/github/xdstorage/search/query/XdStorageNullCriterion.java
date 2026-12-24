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

/**
 * APPASKS A-5 (docs/tasks/2.3.0/12): the standalone null criterion — the query form
 * the index could never answer. The null-valued records are NOT in the index (the
 * write side skips the null keys), so {@code IS NULL} evaluates as the HONEST
 * CLASS SCAN (the class data read + the field filter; {@code explain()} labels it
 * {@code NULL_SCAN}); {@code IS NOT NULL} over a DECLARED index field evaluates as
 * the full index walk (every indexed record carries a value — the explain marks
 * the walk), over an undeclared field as the same honest scan. The honest null:
 * the criterion compares {@code null} to {@code null} — never the {@code "null"}
 * string.
 *
 * <p>Usage, as the standalone criterion (the primary stays null):</p>
 *
 * <pre>{@code
 * new XdStorageSearchQuery(null, new XdStorageNullCriterion("star", false))      // IS NULL
 * new XdStorageSearchQuery(null, new XdStorageNullCriterion("star", true))       // IS NOT NULL
 * }</pre>
 *
 * <p>The secondary-field null tests over an ALREADY-MATCHED record keep using the
 * {@link io.github.xdstorage.search.query.IXdStorageCriterionOperator} constants IS_NULL / IS_NOT_NULL operators
 * (the index-record form); this class is the query driver that reaches the records
 * the index does not hold.</p>
 */
public class XdStorageNullCriterion implements IXdStorageCriterion {

    /** The tested field's name (the model field; the unknown name refuses at the query entries). */
    private final String fieldName;

    /** {@code false} = IS NULL; {@code true} = IS NOT NULL. */
    private final boolean inverted;

    /**
     * Builds the null criterion.
     *
     * @param fieldName the tested field's name
     * @param inverted  {@code false} = IS NULL (the null-valued records pass);
     *                  {@code true} = IS NOT NULL (the non-null-valued records pass)
     */
    public XdStorageNullCriterion(final String fieldName, final boolean inverted) {
        this.fieldName = fieldName;
        this.inverted = inverted;
    }

    /** The tested field's name.
     *
     * @return the field name
     */
    public String getFieldName() {
        return fieldName;
    }

    /** {@code true} = IS NOT NULL; {@code false} = IS NULL.
     *
     * @return the inversion flag
     */
    public boolean isInverted() {
        return inverted;
    }

    /** The honest null compare: {@code null} to {@code null}, never a string form.
     *
     * @param value the record's field value to test
     * @return whether the record passes this criterion
     */
    public boolean passedValue(final Object value) {
        return inverted ? value != null : value == null;
    }

    /** The index-record form (the record carries the field's value — the walk branch). */
    @Override
    public boolean passed(final XdStorageSearchIndexRecord record) {
        return passedValue(record.getFieldValue(fieldName));
    }

    /** {@code "name IS NULL"} / {@code "name IS NOT NULL"} — the explain render. */
    @Override
    public String toString() {
        return fieldName + (inverted ? " IS NOT NULL" : " IS NULL");
    }
}
