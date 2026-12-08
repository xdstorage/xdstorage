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
import io.github.xdstorage.annotations.XdStorageParentObject;

import java.util.ArrayList;
import java.util.List;

/** A ring of minor bodies orbiting a {@link SolarStar} — the asteroids ride in its collection. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_belt_name", indexFieldNames = {"name"})
public class AsteroidBelt {

    @XdStorageObjectId
    private Long id;
    private String name;
    private double innerAu;
    private double outerAu;
    private Long estimatedObjectCount;
    /** THE 3D-RENDER DATA: the belt plane tilt vs the ecliptic; null = unknown. */
    private Double inclinationDeg;

    @XdStorageParentObject
    private SolarStar star;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<Asteroid> asteroids = new ArrayList<>();

    public AsteroidBelt() {
    }

    public AsteroidBelt(final String name, final double innerAu, final double outerAu,
                        final Long estimatedObjectCount) {
        this.name = name;
        this.innerAu = innerAu;
        this.outerAu = outerAu;
        this.estimatedObjectCount = estimatedObjectCount;
    }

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

    public double getInnerAu() {
        return innerAu;
    }

    public void setInnerAu(final double innerAu) {
        this.innerAu = innerAu;
    }

    public double getOuterAu() {
        return outerAu;
    }

    public void setOuterAu(final double outerAu) {
        this.outerAu = outerAu;
    }

    public Long getEstimatedObjectCount() {
        return estimatedObjectCount;
    }

    public void setEstimatedObjectCount(final Long estimatedObjectCount) {
        this.estimatedObjectCount = estimatedObjectCount;
    }

    public Double getInclinationDeg() {
        return inclinationDeg;
    }

    public void setInclinationDeg(final Double inclinationDeg) {
        this.inclinationDeg = inclinationDeg;
    }

    public SolarStar getStar() {
        return star;
    }

    public void setStar(final SolarStar star) {
        this.star = star;
    }

    public List<Asteroid> getAsteroids() {
        return asteroids;
    }

    public void setAsteroids(final List<Asteroid> asteroids) {
        this.asteroids = asteroids;
    }
}
