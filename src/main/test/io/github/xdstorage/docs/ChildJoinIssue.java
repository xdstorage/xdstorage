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
import io.github.xdstorage.annotations.XdStorageParentObject;

/** SRCHCHILD 75: the INDEPENDENT child (StoreAsClassObjects) with its own index. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "issue_idx", indexFieldNames = {"label"}, t = 16)
public class ChildJoinIssue {
    @XdStorageObjectId
    private Long id;
    private String label;
    @XdStorageParentObject
    private ChildJoinBoard board;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getLabel() { return label; }
    public void setLabel(final String label) { this.label = label; }
    public ChildJoinBoard getBoard() { return board; }
    public void setBoard(final ChildJoinBoard board) { this.board = board; }
}
