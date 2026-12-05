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

package io.github.xdstorage.index;

import io.github.xdstorage.resource.IXdStorageResourceObject;

/**
 * Specialization of {@link IXdStorageResourceObject} for the id-index resources: a
 * transactional resource whose DAO view is the id-index surface {@link
 * IXdStorageIndexDaoResource} instead of a plain data resource. Implemented by the hash
 * id-index resource family and by the B+tree id-index resource; the resources manager
 * locks, prepares and commits them like any other resource.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public interface IXdStorageIndexResourceObject extends IXdStorageResourceObject<IXdStorageIndexDaoResource> {

}
