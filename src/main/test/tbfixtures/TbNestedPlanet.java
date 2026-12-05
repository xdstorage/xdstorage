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

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageParentObject;

/**
 * TRUSTBDY/AGELIFE-57: the nested child — its {@code class:} spelling lands inside the
 * parent's fragment (the finding's shape: the child owns no {@code data/} directory of
 * its own and no structure stem). The {@code @XdStorageParentObject} back-link makes the
 * field graph MUTUAL (parent &rarr; child &rarr; parent) — the closure walk must
 * terminate on it (the visited set), and the shape is the supported save form (the
 * foreignkeys fixtures).
 */
public class TbNestedPlanet {

    @XdStorageObjectId
    private String id;

    private String name;

    @XdStorageParentObject
    private TbNestedGalaxy galaxy;

    public TbNestedPlanet() { }
    public TbNestedPlanet(final String id, final String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public TbNestedGalaxy getGalaxy() { return galaxy; }
    public void setGalaxy(TbNestedGalaxy v) { galaxy = v; }
}
