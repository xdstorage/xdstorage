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

package io.github.xdstorage.search;

/** IDXPT B: the fixture entity — TOP-LEVEL (the nested-class wrapper generation = the
 * fragile path; the generated source for a static-nested entity does not compile). */
@io.github.xdstorage.annotations.XdStorageObjectSearchIndex(indexName = "label_idx",
        indexFieldNames = {"label"}, t = 8)
@io.github.xdstorage.annotations.XdStorageObjectPolicy(policy =
        io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects)
public class LabelEntity {

    @io.github.xdstorage.annotations.XdStorageObjectId
    private String id;

    @io.github.xdstorage.annotations.XdStorageObjectFieldProperties(length = 4000)
    private String label;

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { label = v; }
}
