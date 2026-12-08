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

/** The storage-policy arms every load-suite scenario runs on. */
public enum LsArm {

    CLASS_HASH(LsAccountClassHash.class, "ls_cls_hash_bucket"),
    CLASS_BTREE(LsAccountClassBTree.class, "ls_cls_btree_bucket"),
    SINGLE(LsAccountSingle.class, "ls_single_bucket");

    private final Class<? extends LsAccount> entity;
    private final String bucketIndex;

    LsArm(final Class<? extends LsAccount> entity, final String bucketIndex) {
        this.entity = entity;
        this.bucketIndex = bucketIndex;
    }

    public Class<? extends LsAccount> entity() {
        return entity;
    }

    /** @return the name of the search index on {@code bucket} */
    public String bucketIndex() {
        return bucketIndex;
    }

    public LsAccount newAccount(final String id, final String bucket, final long balance) {
        try {
            final LsAccount account = entity.getDeclaredConstructor().newInstance();
            account.setId(id);
            account.setBucket(bucket);
            account.setBalance(balance);
            return account;
        } catch (final ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
