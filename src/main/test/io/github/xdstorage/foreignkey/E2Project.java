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

/** TMEFIX 82 E2: the project — the AutoSave task list (the filed model: the
 * cascade owner of its tasks). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class E2Project {
    @XdStorageObjectId
    private Long id;
    private String name;
    @XdStorageAutoSave
    private List<E2Task> tasks = new ArrayList<>();

    public E2Project() { }
    public E2Project(final String name) { this.name = name; }

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
    public List<E2Task> getTasks() { return tasks; }
    public void setTasks(final List<E2Task> tasks) { this.tasks = tasks; }
    public void addTask(final E2Task t) { tasks.add(t); }
}
