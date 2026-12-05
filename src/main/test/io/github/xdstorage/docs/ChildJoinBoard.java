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
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectChildSearchIndex;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.util.ArrayList;
import java.util.List;

/** SRCHCHILD 75: the parent joining the INDEPENDENT children (the cascade save). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "board_idx", indexFieldNames = {"name"}, t = 16,
        childrenIndexes = {@XdStorageObjectChildSearchIndex(childFieldName = "issues",
                childClassIndexName = "issue_idx")})
public class ChildJoinBoard {
    @XdStorageObjectId
    private Long id;
    private String name;
    @XdStorageAutoSave
    private List<ChildJoinIssue> issues = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
    public List<ChildJoinIssue> getIssues() { return issues; }
    public void setIssues(final List<ChildJoinIssue> issues) { this.issues = issues; }
}
