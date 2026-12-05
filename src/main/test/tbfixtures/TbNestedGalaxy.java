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

package tbfixtures;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * TRUSTBDY/AGELIFE-57 (docs/tasks/2.2.0/57): the nested-graph pin fixture — the parent
 * whose fragment carries the nested {@code class:} spellings of {@link TbNestedPlanet}.
 * Used ONLY by the trust pins — no other suite test opens a folder declaring these
 * classes, so the pins stay deterministic against the JVM-wide trust union.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TbNestedGalaxy {

    @XdStorageObjectId
    private String id;

    private String name;

    @XdStorageAutoSave
    private List<TbNestedPlanet> planets = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public List<TbNestedPlanet> getPlanets() { return planets; }
    public void setPlanets(List<TbNestedPlanet> v) { planets = v; }
    public void addPlanet(TbNestedPlanet p) {
        if (planets == null) planets = new ArrayList<>();
        planets.add(p);
    }
}
