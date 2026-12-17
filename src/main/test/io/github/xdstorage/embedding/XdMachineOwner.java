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
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * 53 MACHINEOBJ: the user entity — a plain graph owner with an AutoSave
 * collection pointing AT the machine class. From the user's perspective the
 * machine field is just a field; the machine flag changes only the engine's
 * enforcement machinery (the cascade/FK skip), never the user's save/load.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdMachineOwner {

    @XdStorageObjectId
    private Long id;

    private String name;

    @XdStorageAutoSave
    private List<XdMachineFixture> machines = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public List<XdMachineFixture> getMachines() {
        return machines;
    }

    public void setMachines(final List<XdMachineFixture> machines) {
        this.machines = machines;
    }
}