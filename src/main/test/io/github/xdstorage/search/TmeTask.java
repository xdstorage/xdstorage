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

package io.github.xdstorage.search;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageParentObject;

import java.util.ArrayList;
import java.util.List;

/** TMEFIX 82: the task-manager E1 model — the Task (the by_status index, the tags strings, the project back-link). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
public class TmeTask {
    @XdStorageObjectId
    private Long id;
    private String status;
    private List<String> tags = new ArrayList<>();
    @XdStorageParentObject
    private TmeProject project;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getStatus() { return status; }
    public void setStatus(final String status) { this.status = status; }
    public List<String> getTags() { return tags; }
    public void setTags(final List<String> tags) { this.tags = tags; }
    public TmeProject getProject() { return project; }
    public void setProject(final TmeProject project) { this.project = project; }
}
