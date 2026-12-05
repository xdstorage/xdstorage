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

package io.github.xdstorage.transaction;

import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.resource.IXdStorageResourceObject;

/**
 * A read-mostly view over another transaction: identity, timeout, start time and resource
 * registration delegate to the wrapped transaction, while commit and rollback are refused
 * with {@code XdStorageRuntimeException}. Used to hand helper code (e.g. structure
 * updaters) the caller's transaction without letting it finish the transaction.
 *
 * <p>SRCHREINDEX 74: resource registration DELEGATES (it used to be refused with
 * "transaction cannot build resource in this state"). The re-indexing updater creates
 * NEW resources — the search index trees of an ADDED index — and they MUST join the
 * migration transaction to commit atomically with it; refusing the registration made
 * every built-in search re-index fail with "execute update exception" and leave the
 * index empty (the migration consumed the drift either way). A rogue updater gains
 * nothing: it could already write arbitrary data through the wrapped transaction's
 * resources — the registration only makes its writes COMMITTABLE, which is the
 * migration's intent. Commit and rollback stay refused: the updater must not finish
 * the caller's transaction.
 *
 * <p>Thread-safety: the wrapper itself holds only the delegate reference; its answers are as
 * thread-safe as the wrapped transaction.
 *
 * <p>Engine-internal — not part of the public API.
 */
public class XdStorageTransactionWrapper extends XdStorageTransaction {

    private final XdStorageTransaction tx;

    /**
     * Wraps the given transaction. The wrapper's own engine-side bookkeeping stays empty —
     * every meaningful call is forwarded.
     *
     * @param tx the transaction to delegate to
     */
    public XdStorageTransactionWrapper(final XdStorageTransaction tx) {
        super(null, null,null,0, null);

        this.tx = tx;
    }

    @Override
    public String getTransactionId() {
        return tx.getTransactionId();
    }

    @Override
    public long getTimeout() {
        return tx.getTimeout();
    }

    @Override
    public long getTimestart() {
        return tx.getTimestart();
    }

    @Override
    public void commit() {
        throw new XdStorageRuntimeException("transaction cannot be committed in this state");
    }

    @Override
    public void rollback() {
        throw new XdStorageRuntimeException("transaction cannot be rolled back in this state");
    }

    @Override
    public boolean isResourceRegistered(final IXdStorageResourceObject resource) {
        return tx.isResourceRegistered(resource);
    }

    @Override
    public void registerResource(final IXdStorageResourceObject resource, final int commitPriority) throws
            io.github.xdstorage.exceptions.XdStorageException {
        // SRCHREINDEX 74: delegate — the updaters' newly created resources (the search
        // index trees of an added index) must join the migration transaction to commit
        // atomically with it; the refusal left every search re-index failing and the
        // index empty (see the class javadoc)
        tx.registerResource(resource, commitPriority);
    }

    @Override
    public boolean isTransaction(final XdStorageTransaction transaction) {
        return tx.isTransaction(transaction);
    }
}
