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

/** The central star of a planetary system — the root of the FK chain. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_star_name", indexFieldNames = {"name"})
public class SolarStar {

    @XdStorageObjectId
    private Long id;
    private String name;
    private String spectralClass;
    private double massKg;
    private double radiusKm;
    private double surfaceTempK;
    /** the luminosity in solar luminosities (Sol = 1.0) */
    private Double luminosityLsun;
    private Double ageBillionYears;
    /** THE 3D POSITION in the parent galaxy's frame: kilo-light-years from the galactic
     * center; +x toward the GC from Sol's vantage, +z the north galactic pole. Sol = the
     * origin of the offsets, at (26.7, 0, 0.065). The local stars need 4 decimals. */
    private Double galacticXKly;
    private Double galacticYKly;
    private Double galacticZKly;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<Planet> planets = new ArrayList<>();

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<AsteroidBelt> belts = new ArrayList<>();

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<Comet> comets = new ArrayList<>();

    public SolarStar() {
    }

    public SolarStar(final String name, final String spectralClass, final double massKg,
                     final double radiusKm, final double surfaceTempK) {
        this.name = name;
        this.spectralClass = spectralClass;
        this.massKg = massKg;
        this.radiusKm = radiusKm;
        this.surfaceTempK = surfaceTempK;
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

    public String getSpectralClass() {
        return spectralClass;
    }

    public void setSpectralClass(final String spectralClass) {
        this.spectralClass = spectralClass;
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

    public double getSurfaceTempK() {
        return surfaceTempK;
    }

    public void setSurfaceTempK(final double surfaceTempK) {
        this.surfaceTempK = surfaceTempK;
    }

    public List<Planet> getPlanets() {
        return planets;
    }

    public void setPlanets(final List<Planet> planets) {
        this.planets = planets;
    }

    public List<AsteroidBelt> getBelts() {
        return belts;
    }

    public void setBelts(final List<AsteroidBelt> belts) {
        this.belts = belts;
    }

    public List<Comet> getComets() {
        return comets;
    }

    public void setComets(final List<Comet> comets) {
        this.comets = comets;
    }

    public Double getLuminosityLsun() {
        return luminosityLsun;
    }

    public void setLuminosityLsun(final Double luminosityLsun) {
        this.luminosityLsun = luminosityLsun;
    }

    public Double getAgeBillionYears() {
        return ageBillionYears;
    }

    public void setAgeBillionYears(final Double ageBillionYears) {
        this.ageBillionYears = ageBillionYears;
    }

    public Double getGalacticXKly() {
        return galacticXKly;
    }

    public void setGalacticXKly(final Double galacticXKly) {
        this.galacticXKly = galacticXKly;
    }

    public Double getGalacticYKly() {
        return galacticYKly;
    }

    public void setGalacticYKly(final Double galacticYKly) {
        this.galacticYKly = galacticYKly;
    }

    public Double getGalacticZKly() {
        return galacticZKly;
    }

    public void setGalacticZKly(final Double galacticZKly) {
        this.galacticZKly = galacticZKly;
    }
}
