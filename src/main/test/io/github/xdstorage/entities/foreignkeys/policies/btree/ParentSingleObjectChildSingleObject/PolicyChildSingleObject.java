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

package io.github.xdstorage.entities.foreignkeys.policies.btree.ParentSingleObjectChildSingleObject;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageParentObject;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class PolicyChildSingleObject {

    @XdStorageObjectId
    private Long id;

    @XdStorageParentObject
    private PolicyParentSingleObjectChildSingleObject parent;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public PolicyParentSingleObjectChildSingleObject getParent() { return parent; }
    public void setParent(PolicyParentSingleObjectChildSingleObject parent) { this.parent = parent; }
}
