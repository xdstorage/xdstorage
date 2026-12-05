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

package io.github.xdstorage.performance.sweep;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectChildSearchIndex;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.index.XdStorageIndexType;

import java.util.ArrayList;
import java.util.List;

/** Sweep ship: id index BTree t=64 (fixed); search index t=500 (the swept variable). Top-level class (wrapper
 * codegen requirement). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 64)
@XdStorageObjectSearchIndex(indexName = "sweep_idx", indexFieldNames = {"name", "tonnage"}, t = 500, childrenIndexes = {
        @XdStorageObjectChildSearchIndex(childFieldName = "captain", childClassIndexName = "sweep_crew_idx"),
        @XdStorageObjectChildSearchIndex(childFieldName = "crew", childClassIndexName = "sweep_crew_idx"),
})
public class SweepSearchShipT500 {
    @XdStorageObjectId
    private Long id;
    private String name;
    private int tonnage;
    private SweepSearchCrewMember captain;
    private List<SweepSearchCrewMember> crew;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getTonnage() { return tonnage; }
    public void setTonnage(int tonnage) { this.tonnage = tonnage; }
    public SweepSearchCrewMember getCaptain() { return captain; }
    public void setCaptain(SweepSearchCrewMember captain) { this.captain = captain; }
    public List<SweepSearchCrewMember> getCrew() { return crew; }
    public void setCrew(List<SweepSearchCrewMember> crew) { this.crew = crew; }

    public void addCrewMember(SweepSearchCrewMember member) {
        if (crew == null) {
            crew = new ArrayList<>();
        }
        crew.add(member);
    }
}
