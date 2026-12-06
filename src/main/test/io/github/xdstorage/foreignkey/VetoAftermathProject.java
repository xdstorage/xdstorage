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

import java.util.ArrayList;
import java.util.List;

/** TMEFIX 82 E4: the project — the AutoSave tasks = the FK anchor; no search index
 * (the plain class sharing the id space with the tag). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class VetoAftermathProject {
    @XdStorageObjectId
    private Long id;
    private String name;
    @XdStorageAutoSave
    private List<VetoAftermathTask> tasks = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
    public List<VetoAftermathTask> getTasks() { return tasks; }
    public void setTasks(final List<VetoAftermathTask> tasks) { this.tasks = tasks; }
    public void addTask(final VetoAftermathTask t) { tasks.add(t); }
}
