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

package io.github.xdstorage.entities.map;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.Map;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class EnumMapKeyObject {

    @XdStorageObjectId
    private String id;
    private Map<TestEnum, Object> map;

    private EnumFieldObject fieldObject;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Map<TestEnum, Object> getMap() {
        return map;
    }

    public void setMap(Map<TestEnum, Object> map) {
        this.map = map;
    }

    public EnumFieldObject getFieldObject() {
        return fieldObject;
    }

    public void setFieldObject(EnumFieldObject fieldObject) {
        this.fieldObject = fieldObject;
    }
}
