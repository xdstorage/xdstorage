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

package io.github.xdstorage.foreignkey;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageParentObject;

import java.util.ArrayList;
import java.util.List;

/** TMEFIX 82 E4: the task (the parent link to the project, the AutoSave tags = the FK relation). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class VetoAftermathTask {
    @XdStorageObjectId
    private Long id;
    private String title;
    @XdStorageParentObject
    private VetoAftermathProject project;
    @XdStorageAutoSave
    private List<VetoAftermathTag> tags = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(final String title) { this.title = title; }
    public VetoAftermathProject getProject() { return project; }
    public void setProject(final VetoAftermathProject project) { this.project = project; }
    public List<VetoAftermathTag> getTags() { return tags; }
    public void setTags(final List<VetoAftermathTag> tags) { this.tags = tags; }
    public void addTag(final VetoAftermathTag t) { tags.add(t); }
}
