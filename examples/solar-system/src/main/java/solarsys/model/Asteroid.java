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
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageParentObject;
import io.github.xdstorage.index.XdStorageIndexType;

/**
 * A minor planet of an {@link AsteroidBelt} — the leaf of the belt chain.
 *
 * <p>THE ONLY BTree id index in the model, deliberately: the belt class is the one that
 * plausibly grows past the others (the physical belt counts reach into the millions even
 * though the current plan — the Milky Way's largest objects — stays in the hundreds), so
 * the ~2x bulk-insert throughput and the id-ordered native walk are the harmless headroom;
 * the class is new, so the existing base holds no Hash-built id tree to rebuild. Every
 * other class keeps the Hash default — the point lookups (the FK collection hydration)
 * dominate there, and the String-UUID id classes (Universe/Cluster/Galaxy/StarSystem)
 * WANT Hash: random keys are poison for a BTree's page splits and meaningless in a key
 * order.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 64)
@XdStorageObjectSearchIndex(indexName = "by_asteroid_name", indexFieldNames = {"name"})
public class Asteroid {

    @XdStorageObjectId
    private Long id;
    private String name;
    private double radiusKm;
    private double massKg;
    private Double rotationHours;
    private Integer discoveredYear;
    private AsteroidSpectralType spectralType;
    /** THE 3D-RENDER DATA: the orbit radius inside the belt's annulus, the phase, the tilt; null = unknown. */
    private Double orbitRadiusAu;
    private Double meanLongitudeDeg;
    private Double inclinationDeg;

    @XdStorageParentObject
    private AsteroidBelt belt;

    public Asteroid() {
    }

    public Asteroid(final String name, final double radiusKm, final AsteroidSpectralType spectralType) {
        this.name = name;
        this.radiusKm = radiusKm;
        this.spectralType = spectralType;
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

    public double getRadiusKm() {
        return radiusKm;
    }

    public void setRadiusKm(final double radiusKm) {
        this.radiusKm = radiusKm;
    }

    public double getMassKg() {
        return massKg;
    }

    public void setMassKg(final double massKg) {
        this.massKg = massKg;
    }

    public Double getRotationHours() {
        return rotationHours;
    }

    public void setRotationHours(final Double rotationHours) {
        this.rotationHours = rotationHours;
    }

    public Integer getDiscoveredYear() {
        return discoveredYear;
    }

    public void setDiscoveredYear(final Integer discoveredYear) {
        this.discoveredYear = discoveredYear;
    }

    public AsteroidSpectralType getSpectralType() {
        return spectralType;
    }

    public void setSpectralType(final AsteroidSpectralType spectralType) {
        this.spectralType = spectralType;
    }

    public Double getOrbitRadiusAu() {
        return orbitRadiusAu;
    }

    public void setOrbitRadiusAu(final Double orbitRadiusAu) {
        this.orbitRadiusAu = orbitRadiusAu;
    }

    public Double getMeanLongitudeDeg() {
        return meanLongitudeDeg;
    }

    public void setMeanLongitudeDeg(final Double meanLongitudeDeg) {
        this.meanLongitudeDeg = meanLongitudeDeg;
    }

    public Double getInclinationDeg() {
        return inclinationDeg;
    }

    public void setInclinationDeg(final Double inclinationDeg) {
        this.inclinationDeg = inclinationDeg;
    }

    public AsteroidBelt getBelt() {
        return belt;
    }

    public void setBelt(final AsteroidBelt belt) {
        this.belt = belt;
    }
}
