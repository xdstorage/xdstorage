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

/**
 * A star system: one or more {@link SolarStar stars} (the binaries welcome) gravitationally
 * bound together. The PLANETS are deliberately NOT held here — a planet has exactly one
 * parent (its star, the FK contract); a system's planets are the union over its stars.
 * The rogue planets (no star at all) live outside every system by construction.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_system_name", indexFieldNames = {"name"})
public class StarSystem {

    @XdStorageObjectId
    private String id;

    private String name;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<SolarStar> stars = new ArrayList<>();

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

    public List<SolarStar> getStars() {
        return stars;
    }

    public void setStars(List<SolarStar> stars) {
        this.stars = stars;
    }
}
