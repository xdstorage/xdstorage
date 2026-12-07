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

package io.github.xdstorage.loadsuite;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.index.XdStorageIndexType;

/** Load-suite account, per-class fragment files with the B+tree id index. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 32)
@XdStorageObjectSearchIndex(indexName = "ls_cls_btree_bucket", indexFieldNames = {"bucket"})
public class LsAccountClassBTree implements LsAccount {

    @XdStorageObjectId
    private String id;

    private String bucket;

    private long balance;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(final String id) {
        this.id = id;
    }

    @Override
    public String getBucket() {
        return bucket;
    }

    @Override
    public void setBucket(final String bucket) {
        this.bucket = bucket;
    }

    @Override
    public long getBalance() {
        return balance;
    }

    @Override
    public void setBalance(final long balance) {
        this.balance = balance;
    }
}
