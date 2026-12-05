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

package io.github.xdstorage.trigger;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/** T-3a (docs/tasks/2.1.0/06): entity for the trigger facade suite. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TriggeredEntity {

    @XdStorageObjectId
    private String id;

    private Long value;

    public TriggeredEntity() {}

    public TriggeredEntity(final String id, final Long value) {
        this.id = id;
        this.value = value;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Long getValue() { return value; }
    public void setValue(Long value) { this.value = value; }
}
