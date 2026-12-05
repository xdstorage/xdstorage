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

package io.github.xdstorage.performance.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.index.XdStorageIndexType;

import java.util.ArrayList;
import java.util.Collection;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 10)
@XdStorageObjectSearchIndex(indexName = "star_system_idx", indexFieldNames = {"newName"}, t = 50,
        childrenIndexes = {
                @XdStorageObjectChildSearchIndex(childFieldName = "stars", childClassIndexName = "test_star_index"),
        })
public class XdStarSystemAutoSave {

    @XdStorageObjectId
    private String id;

    private int primitive = 0;

    private String newName;

    private Collection<XdStarAutoSave> stars;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private Collection<XdPlanetAutoSave> planets;

    public void setId(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public void setNewName(String newName) {
        this.newName = newName;
    }

    public String getNewName() {
        return newName;
    }

    public int getPrimitive() {
        return primitive;
    }

    public void setPrimitive(int primitive) {
        this.primitive = primitive;
    }

    public Collection<XdStarAutoSave> getStars() {
        return stars;
    }

    public void setStars(Collection<XdStarAutoSave> stars) {
        this.stars = stars;
    }

    public void addStar(XdStarAutoSave star) {
        if (stars == null) {
            stars = new ArrayList<>();
        }
        stars.add(star);
    }

    public Collection<XdPlanetAutoSave> getPlanets() {
        return planets;
    }

    public void setPlanets(Collection<XdPlanetAutoSave> planets) {
        this.planets = planets;
    }

    public void addPlanet(XdPlanetAutoSave planet) {
        if (planets == null) {
            planets = new ArrayList<>();
        }
        planets.add(planet);
    }

    @Override
    public String toString() {
        final StringBuilder sb = new StringBuilder("XdStarSystem { \r\n");
        sb.append(" idgeneration: ").append(id).append("\r\n");

        if (stars != null)
            for (final XdStarAutoSave star : stars) {
                sb.append(", ").append(star.toString()).append("\r\n");
            }
        if (planets != null)
            for (final XdPlanetAutoSave planet : planets) {
                sb.append(", ").append(planet.toString()).append("\r\n");
            }
        sb.append(" }");
        return sb.toString();
    }

}
