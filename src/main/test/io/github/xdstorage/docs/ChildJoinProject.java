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
import io.github.xdstorage.annotations.XdStorageObjectChildSearchIndex;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.util.ArrayList;
import java.util.List;

/** SRCHCHILD 75: the parent joining the embedded children's index. Top-level REQUIRED:
 * a nested parent with a collection-typed child field breaks the wrapper codegen (the
 * Outer$Inner binary name leaks into the generated generic signature). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "proj_idx", indexFieldNames = {"name"}, t = 16,
        childrenIndexes = {@XdStorageObjectChildSearchIndex(childFieldName = "tasks",
                childClassIndexName = "task_idx")})
public class ChildJoinProject {
    @XdStorageObjectId
    private Long id;
    private String name;
    private List<ChildJoinTask> tasks = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
    public List<ChildJoinTask> getTasks() { return tasks; }
    public void setTasks(final List<ChildJoinTask> tasks) { this.tasks = tasks; }
    public void addTask(final ChildJoinTask t) { tasks.add(t); }
}
