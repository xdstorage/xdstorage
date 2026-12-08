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

/** A comet: bound to a {@link SolarStar} unless INTERSTELLAR — then the star stays null. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_comet_name", indexFieldNames = {"name"})
public class Comet {

    @XdStorageObjectId
    private Long id;
    private String name;
    private double nucleusRadiusKm;
    private Double perihelionAu;
    /** unknown for the INTERSTELLAR class — an unbound orbit has no far point */
    private Double aphelionAu;
    /** null for the interstellar class — no bound period exists. */
    private Double orbitalPeriodYears;
    private Integer discoveredYear;
    private CometClass cometClass;
    /** THE 3D-RENDER DATA: the phase and the orbit tilt (Halley's 162° = retrograde!); null = unknown. */
    private Double meanLongitudeDeg;
    private Double inclinationDeg;

    @XdStorageParentObject
    private SolarStar star;

    public Comet() {
    }

    public Comet(final String name, final double nucleusRadiusKm, final CometClass cometClass) {
        this.name = name;
        this.nucleusRadiusKm = nucleusRadiusKm;
        this.cometClass = cometClass;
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

    public double getNucleusRadiusKm() {
        return nucleusRadiusKm;
    }

    public void setNucleusRadiusKm(final double nucleusRadiusKm) {
        this.nucleusRadiusKm = nucleusRadiusKm;
    }

    public Double getPerihelionAu() {
        return perihelionAu;
    }

    public void setPerihelionAu(final Double perihelionAu) {
        this.perihelionAu = perihelionAu;
    }

    public Double getAphelionAu() {
        return aphelionAu;
    }

    public void setAphelionAu(final Double aphelionAu) {
        this.aphelionAu = aphelionAu;
    }

    public Double getOrbitalPeriodYears() {
        return orbitalPeriodYears;
    }

    public void setOrbitalPeriodYears(final Double orbitalPeriodYears) {
        this.orbitalPeriodYears = orbitalPeriodYears;
    }

    public Integer getDiscoveredYear() {
        return discoveredYear;
    }

    public void setDiscoveredYear(final Integer discoveredYear) {
        this.discoveredYear = discoveredYear;
    }

    public CometClass getCometClass() {
        return cometClass;
    }

    public void setCometClass(final CometClass cometClass) {
        this.cometClass = cometClass;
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
}
