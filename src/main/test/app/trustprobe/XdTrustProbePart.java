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

package app.trustprobe;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): the value object of the embedded-types probe — no id
 * field, embedded in its parent, with one more value object inside (the closure depth 2).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class XdTrustProbePart {

    private String name;

    private Integer weight;

    private XdTrustProbeLeaf leaf;

    public XdTrustProbePart() {
    }

    public XdTrustProbePart(final String name, final Integer weight, final XdTrustProbeLeaf leaf) {
        this.name = name;
        this.weight = weight;
        this.leaf = leaf;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public Integer getWeight() {
        return weight;
    }

    public void setWeight(final Integer weight) {
        this.weight = weight;
    }

    public XdTrustProbeLeaf getLeaf() {
        return leaf;
    }

    public void setLeaf(final XdTrustProbeLeaf leaf) {
        this.leaf = leaf;
    }
}
