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

import java.math.BigDecimal;

/** The central black hole of a {@link Galaxy} — embedded by policy in the galaxy's file. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class BlackHole {

    @XdStorageObjectId
    private String id;

    private String name;
    /** the mass in solar masses — BigDecimal rides as the decimal text */
    private BigDecimal massSolarMasses;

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

    public BigDecimal getMassSolarMasses() {
        return massSolarMasses;
    }

    public void setMassSolarMasses(BigDecimal massSolarMasses) {
        this.massSolarMasses = massSolarMasses;
    }
}
