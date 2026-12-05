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

/** The logical function joining two adjacent sub-criteria of a
 * {@link XdStorageComplexCriterion}. */
public enum XdStorageCriterionLogicalFunction {

    /** Conjunctive join: the chain result is false unless this sub-criterion passes. */
    AND,
    /** Disjunctive join: the chain result is true once this sub-criterion passes. */
    OR;
}
