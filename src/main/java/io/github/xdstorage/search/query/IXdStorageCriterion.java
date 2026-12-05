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

/** One node of a search query's criteria tree: answers whether an index record passes. */
public interface IXdStorageCriterion {

    /**
     * Evaluates this criterion against an index record.
     *
     * @param record the index record being filtered
     * @return {@code true} when the record passes
     */
    boolean passed(XdStorageSearchIndexRecord record);
}
