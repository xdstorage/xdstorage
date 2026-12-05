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

package io.github.xdstorage.docs;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/** SRCHCHILD 75: the EMBEDDED child (StoreWithParentObject) carrying its own index
 * declaration — the declaration is the schema of the flattened copy inside the
 * parent's index record. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
@XdStorageObjectSearchIndex(indexName = "task_idx", indexFieldNames = {"title", "status", "points"}, t = 16)
public class ChildJoinTask {
    @XdStorageObjectId
    private Long id;
    private String title;
    private ChildJoinStatus status;
    private Long points;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(final String title) { this.title = title; }
    public ChildJoinStatus getStatus() { return status; }
    public void setStatus(final ChildJoinStatus status) { this.status = status; }
    public Long getPoints() { return points; }
    public void setPoints(final Long points) { this.points = points; }
}
