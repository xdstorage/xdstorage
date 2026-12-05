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

package tbfixtures;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * AGELIFE-57 finding #3: the SELF-TYPED fixture — the node whose AutoSave collection
 * carries its OWN type ({@code List<TbNestedNode>}). The shape that used to break the
 * save: the FK parent-reference lookup matched the collection (its info's valueClass is
 * the ELEMENT type — here the node itself) and fed the raw ArrayList down the
 * parent-reference path (the id-field read answered «object is not an instance of
 * declaring class»; the null-parent-id branch generated the raw-ArrayList observable
 * wrapper with the uncompilable generic source).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TbNestedNode {

    @XdStorageObjectId
    private String id;

    @XdStorageAutoSave
    private List<TbNestedNode> children = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public List<TbNestedNode> getChildren() { return children; }
    public void setChildren(List<TbNestedNode> v) { children = v; }
    public void addChild(TbNestedNode c) {
        if (children == null) children = new ArrayList<>();
        children.add(c);
    }
}
