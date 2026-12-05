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

package io.github.xdstorage.properties;

import java.util.ArrayList;
import java.util.List;

/**
 * PROPTEST: the embedded nested entity (the DEFAULT StoreWithParentObject policy —
 * no annotation) — stored inside the parent's record, not addressable by id.
 */
public class PropNested {

    private String title;

    private Long weight;

    private List<Long> flags = new ArrayList<>();

    public PropNested() {
    }

    public PropNested(final String title, final Long weight, final List<Long> flags) {
        this.title = title;
        this.weight = weight;
        this.flags = flags;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Long getWeight() {
        return weight;
    }

    public void setWeight(Long weight) {
        this.weight = weight;
    }

    public List<Long> getFlags() {
        return flags;
    }

    public void setFlags(List<Long> flags) {
        this.flags = flags;
    }
}
