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
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageParentObject;

/** A natural satellite orbiting a {@link Planet} — the leaf of the FK chain. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_moon_name", indexFieldNames = {"name"})
public class Moon {

    @XdStorageObjectId
    private Long id;
    private String name;
    private double radiusKm;
    /** the mean orbital distance from the planet, km */
    private Double orbitalRadiusKm;
    private Double orbitalPeriodDays;
    private Integer discoveredYear;
    /** THE 3D-RENDER DATA: the phase at the epoch and the orbit tilt; null = unknown. */
    private Double meanLongitudeDeg;
    private Double inclinationDeg;

    @XdStorageParentObject
    private Planet planet;

    public Moon() {
    }

    public Moon(final String name, final double radiusKm, final Integer discoveredYear) {
        this.name = name;
        this.radiusKm = radiusKm;
        this.discoveredYear = discoveredYear;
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

    public Double getOrbitalRadiusKm() {
        return orbitalRadiusKm;
    }

    public void setOrbitalRadiusKm(final Double orbitalRadiusKm) {
        this.orbitalRadiusKm = orbitalRadiusKm;
    }

    public Double getOrbitalPeriodDays() {
        return orbitalPeriodDays;
    }

    public void setOrbitalPeriodDays(final Double orbitalPeriodDays) {
        this.orbitalPeriodDays = orbitalPeriodDays;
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

    public Integer getDiscoveredYear() {
        return discoveredYear;
    }

    public void setDiscoveredYear(final Integer discoveredYear) {
        this.discoveredYear = discoveredYear;
    }

    public Planet getPlanet() {
        return planet;
    }

    public void setPlanet(final Planet planet) {
        this.planet = planet;
    }
}
