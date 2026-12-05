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

package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/**
 * A java.util.UUID field behind a search index — for the pins that an indexed java.time / UUID field
 * is queried by value, not by its text form (task 41).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_code", indexFieldNames = {"code"})
public class XdStorageIndexedUuidEntity {

    @XdStorageObjectId
    private String id;

    private java.util.UUID code;

    public XdStorageIndexedUuidEntity() {
    }

    public XdStorageIndexedUuidEntity(final String id, final java.util.UUID code) {
        this.id = id;
        this.code = code;
    }

    public String getId() {
        return id;
    }

    public void setId(final String id) {
        this.id = id;
    }

    public java.util.UUID getCode() {
        return code;
    }

    public void setCode(final java.util.UUID code) {
        this.code = code;
    }
}
