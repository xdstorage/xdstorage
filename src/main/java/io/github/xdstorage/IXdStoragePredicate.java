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

package io.github.xdstorage;

/** A filter callback for {@code IXdFileStorage.load(cl, predicate, ...)}: runs per
 * materialized record inside the read (an in-snapshot scan — no index involved).
 *
 * @param <T> the entity class being filtered */
public interface IXdStoragePredicate<T> {

    /**
     * Tests the record against the filter.
     *
     * @param object the record being filtered
     * @return {@code true} to include the object in the result
     */
    boolean passed(T object);

}
