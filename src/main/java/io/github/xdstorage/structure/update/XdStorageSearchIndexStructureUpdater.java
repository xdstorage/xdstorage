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

package io.github.xdstorage.structure.update;

import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.exceptions.XdStorageConnectionException;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.index.IXdStorageIndexDaoResource;
import io.github.xdstorage.resource.IXdStorageDaoResource;
import io.github.xdstorage.resource.XdStorageAbstractResourcesManager;
import io.github.xdstorage.search.IXdStorageSearchManager;
import io.github.xdstorage.search.XdStorageSearchIndex;
import io.github.xdstorage.search.data.XdStorageSearchIndexRecord;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.Date;

/**
 * The structure updater the structure manager schedules when a search index definition of a
 * class changed (or was ADDED — the SRCHREINDEX 74 branch): {@code execute} walks the
 * class's stored records (the id hash index resource for {@code StoreAsClassObjects}, the
 * references resource and the per-object resources for {@code StoreAsSingleObject}) and
 * re-indexes every stored record through the search manager inside the updater's OWN
 * internal transaction (SRCHREINDEX 74 — the re-index commits atomically and survives the
 * caller's transaction contour). The update name embeds a creation timestamp, so each run
 * is journalled as its own script.
 *
 * <p>Created and driven solely by the structure manager. Engine-internal — not part of the
 * public API.</p>
 */
public class XdStorageSearchIndexStructureUpdater extends XdStorageAbstractStructureUpdater<XdStorageSearchIndexRecord>
        {

    private final IXdStorageSearchManager searchManager;

    private final io.github.xdstorage.transaction.IXdStorageTransactionManager txManager;

    private final Class<?> cl;

    private final XdStorageSearchIndex index;

    /**
     * Creates the re-indexing updater for one changed search index.
     *
     * @param searchManager the search manager the stored records are re-indexed through
     * @param txManager     the transactions manager owning the re-index's internal
     *                      transaction (SRCHREINDEX 74 — the re-index commits in its own
     *                      transaction, not the migration's)
     * @param cl            the stored class whose index definition changed
     * @param index         the changed search index definition
     */
    public XdStorageSearchIndexStructureUpdater(final IXdStorageSearchManager searchManager, final
            io.github.xdstorage.transaction.IXdStorageTransactionManager txManager, final Class<?> cl, final
            XdStorageSearchIndex index) {
        super(cl.getSimpleName() + "-" + index.getName() + "-" + new Date().getTime());

        this.searchManager = searchManager;
        this.txManager = txManager;

        this.cl = cl;
        this.index = index;
    }

    /**
     * {@inheritDoc}
     *
     * @return the class whose search index is refreshed by this updater
     */
    @Override
    public Class<?> getDataClass() {
        return cl;
    }

    /**
     * Refreshes the search index of the target class: walks the class's stored records and
     * re-indexes each via the search manager. Never reports {@code FAILURE} — it either
     * succeeds or throws.
     *
     * <p>SRCHREINDEX 74: the re-index runs in its OWN internal transaction (begun through
     * the transactions manager, committed explicitly) — the same carrier as the 62
     * torn-tree rebuild ("the caller's tx may roll back; the rebuild survives it"). The
     * structure migration hands this updater its autonomous transaction through the
     * read-mostly wrapper, and the search-tree writes staged into THAT transaction's
     * contour did not survive its commit (the live index served from the canonical cache
     * while the disk had no tree files — the reopen lost everything; the fourth defect of
     * the 74 chain, filed with the repro). The internal transaction owns the whole
     * re-index: the walk, the tree creation and the record writes commit atomically with
     * it, proven by the 62 pins.
     *
     * @param resourcesManager the engine resources manager to lock the stored resources of
     *                         the class through
     * @param transaction      the caller's transaction (the re-index does NOT stage into
     *                         it — see the internal-transaction note above)
     * @return {@code SUCCESSFULLY} when the re-index completed
     * @throws XdStorageConnectionException when the storage connection fails
     * @throws XdStorageRuntimeException    (unchecked) when the index cannot be refreshed,
     *                                      including any storage error wrapped from below
     */
    @Override
    public XdStorageUpdateStructureResult execute(final XdStorageAbstractResourcesManager resourcesManager, final
            XdStorageTransaction transaction) throws XdStorageConnectionException {
        // SRCHREINDEX 74: the whole re-index (the walk, the tree creation, the record
        // writes) commits in its OWN internal transaction — see the javadoc above.
        final XdStorageTransaction internalTx =
                (XdStorageTransaction) txManager.beginTransaction(60_000L);
        try {
            final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);

            final XdStoragePolicy policy = clInfo.getPolicy();
            final XdStorageObjectIdField idField = clInfo.getIdField();

            final IXdStorageWatcher watcher = new IXdStorageWatcher() {
                @Override
                public void watch(final Object object) {
                    try {
                        // SRCHREINDEX 74: the walk hands the UNMODIFIABLE lazy wrapper —
                        // and the search manager resolves the class metadata from the
                        // object's RUNTIME class. The generated wrapper class carries no
                        // index annotations, so getClassInfo answered a class with an
                        // EMPTY index map and both search calls silently no-oped: the
                        // whole re-index produced nothing while reporting SUCCESS. Unwrap
                        // to the entity the wrapper delegates to (the accessor reads on
                        // the entity resolve the same stored state).
                        final Object entity = XdStorageObjectUtils.getWrappedObjectOrSameObject(object);
                        // SRCHREINDEX 74: the re-index primitive = INSERT then UPDATE.
                        // An ADDED index (the guide's §9.2 recipe: the annotation landed
                        // on a class with existing records) has neither the trees nor the
                        // records — the insert creates the trees lazily and lands the
                        // record; an index CHANGED in place (the T-3a widening) already
                        // carries the records — the insert's idempotence (the key-tree
                        // write-back check) no-ops them, and the update overwrites the
                        // record with the NEW shape. The old update-first order threw
                        // "does not exists in index keys" for the added-index drift and
                        // the whole re-index produced nothing (the 74 pin's red shape).
                        searchManager.insert(entity, internalTx);
                        searchManager.update(entity, internalTx);
                    } catch (final XdStorageException | XdStorageConnectionException e) {
                        throw new XdStorageRuntimeException("cannot update search index record for object " + idField
                                .get(object) + " of " + cl, e);
                    }
                }
            };

            if (policy == XdStoragePolicy.StoreAsClassObjects) {
                final IXdStorageIndexDaoResource indexResource = resourcesManager.lockIndexResource(clInfo,
                        internalTx);
                indexResource.watch(internalTx, watcher);
            } else if (policy == XdStoragePolicy.StoreAsSingleObject) {

                final IXdStorageDaoResource referencesResource = resourcesManager.lockReferencesResource(clInfo,
                        internalTx);
                referencesResource.watch(internalTx, new IXdStorageWatcher<Object>() {
                    @Override
                    public void watch(final Object object) {
                        try {
                            final IXdStorageDaoResource objectResource = resourcesManager.lockObjectResource(object,
                                    internalTx);
                            objectResource.watch(internalTx, watcher);
                        } catch (final XdStorageException | XdStorageConnectionException e) {
                            throw new XdStorageRuntimeException(e);
                        }
                    }
                });
            } else {
                throw new XdStorageException("cannot update index for " + cl);
            }
            txManager.commitTransaction(internalTx);
        } catch (final XdStorageException | XdStorageRuntimeException e) {
            try {
                txManager.rollbackTransaction(internalTx);
            } catch (final Exception ignored) {
                // the loud failure below carries the real cause
            }
            if (e instanceof XdStorageRuntimeException) {
                throw (XdStorageRuntimeException) e;
            }
            throw new XdStorageRuntimeException("execute update exception", e);
        }
        return XdStorageUpdateStructureResult.SUCCESSFULLY;
    }
}
