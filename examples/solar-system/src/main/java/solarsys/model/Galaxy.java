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

package solarsys.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageLoadByGetMethod;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.util.ArrayList;
import java.util.List;

/** A galaxy: the central black holes ride embedded, the star systems cascade independently. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
@XdStorageObjectSearchIndex(indexName = "by_galaxy_name", indexFieldNames = {"name"})
public class Galaxy {

    @XdStorageObjectId
    private String id;

    private String name;
    private GalaxyType type;
    private Long starCountEstimate;
    /** the visible diameter, in kilo-light-years */
    private Double diameterKly;

    /** embedded by policy (StoreWithParentObject) — serialized inside this galaxy's own file */
    private List<BlackHole> blackHoles = new ArrayList<>();

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<StarSystem> starSystems = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public GalaxyType getType() {
        return type;
    }

    public void setType(GalaxyType type) {
        this.type = type;
    }

    public Long getStarCountEstimate() {
        return starCountEstimate;
    }

    public void setStarCountEstimate(Long starCountEstimate) {
        this.starCountEstimate = starCountEstimate;
    }

    public Double getDiameterKly() {
        return diameterKly;
    }

    public void setDiameterKly(Double diameterKly) {
        this.diameterKly = diameterKly;
    }

    public List<BlackHole> getBlackHoles() {
        return blackHoles;
    }

    public void setBlackHoles(List<BlackHole> blackHoles) {
        this.blackHoles = blackHoles;
    }

    public List<StarSystem> getStarSystems() {
        return starSystems;
    }

    public void setStarSystems(List<StarSystem> starSystems) {
        this.starSystems = starSystems;
    }
}
