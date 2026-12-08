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

/** A gravitationally bound group of {@link Galaxy galaxies} (a local group, a supercluster). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
@XdStorageObjectSearchIndex(indexName = "by_cluster_name", indexFieldNames = {"name"})
public class Cluster {

    @XdStorageObjectId
    private String id;

    private String name;
    /** the distance from us, in mega-light-years */
    private Double distanceMly;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<Galaxy> galaxies = new ArrayList<>();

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

    public Double getDistanceMly() {
        return distanceMly;
    }

    public void setDistanceMly(Double distanceMly) {
        this.distanceMly = distanceMly;
    }

    public List<Galaxy> getGalaxies() {
        return galaxies;
    }

    public void setGalaxies(List<Galaxy> galaxies) {
        this.galaxies = galaxies;
    }
}
