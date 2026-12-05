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

/**
 * The search-query model behind {@code IXdFileStorage.load(cl, indexName, query)}:
 * criteria ({@link io.github.xdstorage.search.query.XdStoragePrimaryCriterion} against
 * the index key, {@link io.github.xdstorage.search.query.XdStorageCriterion} against
 * any indexed field, child/complex/not composites) and the
 * {@link io.github.xdstorage.search.query.IXdStorageCriterionOperator} set with its
 * pinned semantics — inclusive BETWEEN ({@link io.github.xdstorage.search.query.XdStorageRange}),
 * nulls never satisfy range operators, mixed types fail loudly — plus the OR-of-pairs
 * {@link io.github.xdstorage.search.query.XdStorageSearchQuery} with ORDER BY / LIMIT /
 * OFFSET shaping.
 */
package io.github.xdstorage.search.query;
