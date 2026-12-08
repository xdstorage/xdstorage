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
import io.github.xdstorage.annotations.*;

import java.util.ArrayList;
import java.util.List;

/** A planet orbiting a {@link SolarStar}: the middle of the FK chain (a star's child, a moon's parent). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_planet_name", indexFieldNames = {"name"})
public class Planet {

    @XdStorageObjectId
    private Long id;
    private String name;
    private PlanetType type;
    private double massKg;
    private double radiusKm;
    private double distanceAu;
    private double orbitalPeriodDays;
    private Integer discoveryYear;
    /** the orbital eccentricity (Pluto's 0.25 makes the dwarfs visible here) */
    private Double eccentricity;
    private Boolean hasRings;
    /** THE 3D-RENDER DATA: the orbital phase at the epoch (J2000 for the solar bodies)
     * and the orbit-plane tilt. null = unknown — the renderer seeds it. */
    private Double meanLongitudeDeg;
    private Double inclinationDeg;

    @XdStorageParentObject
    @XdStorageLoadByGetMethod
    private SolarStar star;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<Moon> moons = new ArrayList<>();

    public Planet() {
    }

    public Planet(final String name, final PlanetType type, final double distanceAu) {
        this.name = name;
        this.type = type;
        this.distanceAu = distanceAu;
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

    public PlanetType getType() {
        return type;
    }

    public void setType(final PlanetType type) {
        this.type = type;
    }

    public double getMassKg() {
        return massKg;
    }

    public void setMassKg(final double massKg) {
        this.massKg = massKg;
    }

    public double getRadiusKm() {
        return radiusKm;
    }

    public void setRadiusKm(final double radiusKm) {
        this.radiusKm = radiusKm;
    }

    public double getDistanceAu() {
        return distanceAu;
    }

    public void setDistanceAu(final double distanceAu) {
        this.distanceAu = distanceAu;
    }

    public double getOrbitalPeriodDays() {
        return orbitalPeriodDays;
    }

    public void setOrbitalPeriodDays(final double orbitalPeriodDays) {
        this.orbitalPeriodDays = orbitalPeriodDays;
    }

    public Integer getDiscoveryYear() {
        return discoveryYear;
    }

    public void setDiscoveryYear(final Integer discoveryYear) {
        this.discoveryYear = discoveryYear;
    }

    public Double getEccentricity() {
        return eccentricity;
    }

    public void setEccentricity(final Double eccentricity) {
        this.eccentricity = eccentricity;
    }

    public Boolean getHasRings() {
        return hasRings;
    }

    public void setHasRings(final Boolean hasRings) {
        this.hasRings = hasRings;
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

    public SolarStar getStar() {
        return star;
    }

    public void setStar(final SolarStar star) {
        this.star = star;
    }

    public List<Moon> getMoons() {
        return moons;
    }

    public void setMoons(final List<Moon> moons) {
        this.moons = moons;
    }
}
