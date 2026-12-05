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

package io.github.xdstorage.factories;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.code.IXdStorageSimpleWrapper;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageObjectIdField;

/**
 * The per-transaction reference registry SPI: hands out and memoizes the canonical
 * reference wrapper ({@code IXdStorageSimpleWrapper}) for one (class, id) pair within a
 * transaction, so every materialization of the same object inside the transaction shares
 * one wrapper instance instead of duplicating MVCC versions. Implementations must be safe
 * for concurrent use by parallel snapshot materializations.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public interface IXdStorageReferenceProvider {

    /**
     * Returns the reference wrapper memoized for the (class, id) pair in this transaction.
     *
     * @param cl          the entity class of the object
     * @param objectId    the object's id
     * @param transaction the transaction scoping the lookup
     * @return the memoized wrapper, or {@code null} when none was registered yet
     */
    IXdStorageSimpleWrapper getReference(Class<?> cl, Object objectId, IXdStorageTransaction transaction);

    /**
     * Creates a fresh reference wrapper for the (class, id) pair, sets its id field and
     * memoizes it in this transaction — or returns the already-registered wrapper when one
     * exists (creating at most one per pair, atomically under concurrency).
     *
     * @param cl          the entity class of the object
     * @param idField     the id-field accessor used to stamp the id into the new wrapper
     * @param objectId    the object's id
     * @param storage     the storage the transaction runs against
     * @param transaction the transaction scoping the registration
     * @return the canonical wrapper for the pair (never {@code null})
     * @throws XdStorageException when the wrapper cannot be instantiated, the class resolves
     *         to the dummy wrapper (a self-referencing generation on this thread), or
     *         registration fails; a runtime that can deliver no wrapper class at all fails
     *         earlier, with {@code XdStorageWrapperGenerationException}.
     */
    IXdStorageSimpleWrapper createAndRegisterReference(Class<?> cl, XdStorageObjectIdField idField, Object objectId,
            IXdStorage storage, IXdStorageTransaction transaction) throws XdStorageException;

    /**
     * Discards the transaction's whole reference registry.
     *
     * @param transaction the transaction being released
     */
    void release(XdStorageTransaction transaction);
}
