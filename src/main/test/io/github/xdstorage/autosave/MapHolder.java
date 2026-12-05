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

package io.github.xdstorage.autosave;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.Map;

/** MAP-shape fixture: the annotated Map's VALUES are the cascade candidates (keys are not). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class MapHolder {
    @XdStorageObjectId
    private String id;

    @XdStorageAutoSave
    private Map<String, OrderLine> linesBySku;

    @XdStorageAutoSave
    private Map<String, String> notes;   // values without an id-field: skipped by the cascade

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Map<String, OrderLine> getLinesBySku() { return linesBySku; }
    public void setLinesBySku(Map<String, OrderLine> linesBySku) { this.linesBySku = linesBySku; }
    public Map<String, String> getNotes() { return notes; }
    public void setNotes(Map<String, String> notes) { this.notes = notes; }
}
