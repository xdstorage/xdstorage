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

import io.github.xdstorage.exceptions.XdStorageConnectionException;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.XdStorageTransaction;

/**
 * The foreign-key engine: processes object changes through the declared relations
 * (registering/dissolving FK pairs, arming commit waiters) and drives the staged
 * write-set's commit/rollback contour.
 */
public interface IXdStorageForeignKeyEngine {

    /**
     * The trigger entry point: routes the object change through the income relations
     * (the child's {@code @XdStorageParentObject}) and the outcome relations (the
     * parent's {@code @XdStorageAutoSave}); unwraps the runtime proxy at entry.
     *
     * @param object      the changed POJO (possibly a generated wrapper — unwrapped here)
     * @param type        the change kind (INSERT / UPDATE / DELETE)
     * @param transaction the owning transaction
     * @throws XdStorageException          on a storage-level failure
     * @throws XdStorageException on a connection-level failure
     * @throws io.github.xdstorage.exceptions.XdStorageConnectionException
              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void process(Object object, XdStorageForeignKeyObjectChangeType type, XdStorageTransaction transaction) throws
            XdStorageException, XdStorageConnectionException;

    /**
     * Commit all cached FK pairs to the B+tree. Called from the 2PC commit protocol.
     *
     * @param transaction the committing transaction
     * @throws XdStorageException on a storage-level failure
     */
    void commitAllFxPairs(XdStorageTransaction transaction) throws XdStorageException;

    /**
     * FNKEY POINT 7: discards the transaction's staged FK pair write-set (rollback/abort).
     *
     * @param transaction the transaction whose write-set is discarded
     */
    void releaseFxPairs(XdStorageTransaction transaction);

    /**
     * Access to the engine's resources manager — needed by shutdown cleanup.
     *
     * @return the FK resources manager owning the FK resources and the shared write-set
     */
    XdStorageForeignKeyResourcesManager getForeignKeyResourcesManager();
}
