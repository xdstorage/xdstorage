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

package io.github.xdstorage.embedding;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageMachineObject;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * 53 MACHINEOBJ: the machine fixture — the engine-internal machinery shape
 * (the FTS catalogue's stand-in). The flag = the contract: the cascade does
 * not descend from/to it, the FK registry skips its relations. The getter/
 * setter pairs are mandatory (the reflection scanner silently drops the
 * fields without them).
 */
@XdStorageMachineObject
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdMachineFixture {

    @XdStorageObjectId
    private Long id;

    private String payload;

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(final String payload) {
        this.payload = payload;
    }
}