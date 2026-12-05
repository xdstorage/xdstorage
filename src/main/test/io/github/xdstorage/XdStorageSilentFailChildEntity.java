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

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * The second class of the SILENTFAIL multi-class compilation test (docs/tasks/2.1.0/35):
 * a real multi-class generation graph compiles wrappers for an entity AND its embedded
 * child in one shot — the shape under which the old entity-keyed result map lost classes.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdStorageSilentFailChildEntity {

    @XdStorageObjectId
    private Long id;
    private String label;

    public XdStorageSilentFailChildEntity() {}

    public XdStorageSilentFailChildEntity(final XdStorageSilentFailChildEntity other) {
        this.id = other.id;
        this.label = other.label;
    }

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getLabel() { return label; }
    public void setLabel(final String label) { this.label = label; }
}
