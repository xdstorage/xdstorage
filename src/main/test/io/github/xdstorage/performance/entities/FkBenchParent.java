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

package io.github.xdstorage.performance.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * FKBENCH (docs/tasks/2.1.0/50): the FK-bearing parent entity — the canonical FK shape
 * (the task-13 entity discipline: the JavaBeans contract, the full getter/setter pairs).
 * The {@code @XdStorageAutoSave} collection makes save(parent) cascade the children, and
 * the FK engine maintains the front + reverse relation entries for every child.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class FkBenchParent {

    @XdStorageObjectId
    private String id;

    private String label;

    @XdStorageAutoSave
    private Collection<FkBenchChild> children = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public Collection<FkBenchChild> getChildren() {
        return children;
    }

    public void setChildren(Collection<FkBenchChild> children) {
        this.children = (children instanceof List) ? (List<FkBenchChild>) children : new ArrayList<>(children);
    }

    public void addChild(FkBenchChild child) {
        this.children.add(child);
    }
}
