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

/** Negation of a sub-criterion: passes exactly when the wrapped criterion fails. */
public class XdStorageCriterionNot implements IXdStorageCriterion {

    private final IXdStorageCriterion criterion;

    /**
     * Builds the negation.
     *
     * @param criterion the criterion to negate (never {@code null})
     *
     * <p>Negation never converts failures into passes: a criterion that fails loudly
     * still fails loudly under NOT.
     */
    public XdStorageCriterionNot(final IXdStorageCriterion criterion) {
        this.criterion = criterion;
    }

    @Override
    public boolean passed(XdStorageSearchIndexRecord record) {
        return !criterion.passed(record);
    }

    /**
     * QPOLISH (docs/tasks/2.3.0/22): the readable render for the explain text.
     */
    @Override
    public String toString() {
        return "NOT (" + criterion + ")";
    }
}