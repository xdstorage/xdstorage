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
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.List;
import java.util.Map;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): the probe entity of the embedded-types pins. It carries
 * the field shapes a folder's directory walk CANNOT see: an enum, a value object (no id,
 * therefore no {@code data/<Class>/} directory of its own), a list of value objects, and
 * a value object behind nested generics only (a map of lists). Top-level on purpose - the
 * runtime codegen requires it.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdTrustProbe {

    @XdStorageObjectId
    private String id;

    private XdTrustProbeState state;

    private XdTrustProbePart part;

    private List<XdTrustProbePart> parts;

    private Map<String, List<XdTrustProbeCell>> cells;

    public XdTrustProbe() {
    }

    public String getId() {
        return id;
    }

    public void setId(final String id) {
        this.id = id;
    }

    public XdTrustProbeState getState() {
        return state;
    }

    public void setState(final XdTrustProbeState state) {
        this.state = state;
    }

    public XdTrustProbePart getPart() {
        return part;
    }

    public void setPart(final XdTrustProbePart part) {
        this.part = part;
    }

    public List<XdTrustProbePart> getParts() {
        return parts;
    }

    public void setParts(final List<XdTrustProbePart> parts) {
        this.parts = parts;
    }

    public Map<String, List<XdTrustProbeCell>> getCells() {
        return cells;
    }

    public void setCells(final Map<String, List<XdTrustProbeCell>> cells) {
        this.cells = cells;
    }
}
