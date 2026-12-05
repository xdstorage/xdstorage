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

package io.github.xdstorage.search;

import io.github.xdstorage.resource.IXdStorageResourceObject;

/** The resource-object face of one persisted search index: the type-safe token the
 * resources manager hands out for a locked index resource. Adds no members of its own —
 * the lifecycle surface comes from the resource-object contract and the operational
 * surface from {@link IXdStorageSearchIndexDaoResource}, the DAO face it exposes via
 * {@code getDao()}.
 *
 * <p>Engine-internal — not part of the public API. Locking and concurrency are owned by
 * the resources manager that issued the resource. */
public interface IXdStorageSearchIndexResourceObject extends IXdStorageResourceObject<IXdStorageSearchIndexDaoResource>
        {

}
