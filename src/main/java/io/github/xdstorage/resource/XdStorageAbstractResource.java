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

package io.github.xdstorage.resource;

import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.object.XdStorageIdentifiableObject;
import io.github.xdstorage.resource.cache.XdStorageCacheRecord;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;

import java.util.Collection;

/**
 * Common base of the transactional resource objects: binds a resource id, entity class
 * metadata, the id field and the per-resource MVCC cache, and implements both sides of the
 * resource contract — the transactional lifecycle ({@code IXdStorageResourceObject}) and the
 * record-level DAO operations ({@code IXdStorageDaoResource}) — in front of the shared cache.
 * Instances are shared between threads: cache operations run inside the caller's transaction
 * critical section, while commit phases are serialized per resource by the manager's locking
 * protocol. Subclasses add the physical I/O and the real commit phases.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public abstract class XdStorageAbstractResource implements IXdStorageResourceObject<IXdStorageDaoResource>,
        IXdStorageDaoResource {

    /** Engine services shared with collaborators (storage, config, cloner, transactions manager). */
    protected final XdStorageServicesLocator services;

    /** The resources manager that owns this resource, hands it out and keeps its counters. */
    protected final XdStorageAbstractResourcesManager manager;

    /** The storage-wide unique id of this resource (its relative file path). */
    protected final Object resourceId;

    /** External id generator for database/custom id strategies; {@code null} otherwise. */
    protected final IXdStorageIdGenerator idGenerator;

    /** Metadata of the entity class this resource stores. */
    protected final XdStorageClassInfo clInfo;

    /** Metadata of the entity id field (accessors and id-generation strategy). */
    protected final XdStorageObjectIdField idField;

    /** Whether this is a references resource (parent/child bookkeeping of per-object files). */
    protected final boolean isReferences;

    /** The per-resource MVCC cache — every read and staged write resolves through it. */
    protected final XdStorageResourceCache cache;

    /**
     * Builds a non-references resource with in-process id generation.
     *
     * @param services   engine services shared with collaborators
     * @param manager    the owning resources manager
     * @param resourceId the storage-wide unique resource id
     * @param clInfo     metadata of the entity class
     */
    protected XdStorageAbstractResource(final XdStorageServicesLocator services,
                                        final XdStorageAbstractResourcesManager manager,
                                        final Object resourceId,
                                        final XdStorageClassInfo clInfo) {
        this(services, manager, resourceId, clInfo, null, false);
    }

    /**
     * Builds a resource with in-process id generation.
     *
     * @param services     engine services shared with collaborators
     * @param manager      the owning resources manager
     * @param resourceId   the storage-wide unique resource id
     * @param clInfo       metadata of the entity class
     * @param isReferences whether this is a references resource
     */
    protected XdStorageAbstractResource(final XdStorageServicesLocator services,
                                        final XdStorageAbstractResourcesManager manager,
                                        final Object resourceId,
                                        final XdStorageClassInfo clInfo,
                                        final boolean isReferences) {
        this(services, manager, resourceId, clInfo, null, isReferences);
    }

    /**
     * Builds a resource with full configuration.
     *
     * @param services     engine services shared with collaborators
     * @param manager      the owning resources manager
     * @param resourceId   the storage-wide unique resource id
     * @param clInfo       metadata of the entity class
     * @param idGenerator  external id generator, or {@code null} for in-process ids
     * @param isReferences whether this is a references resource
     */
    protected XdStorageAbstractResource(final XdStorageServicesLocator services,
                                        final XdStorageAbstractResourcesManager manager,
                                        final Object resourceId,
                                        final XdStorageClassInfo clInfo,
                                        final IXdStorageIdGenerator idGenerator,
                                        final boolean isReferences) {
        this.services = services;
        this.manager = manager;
        this.resourceId = resourceId;
        this.clInfo = clInfo;
        this.idField = clInfo.getIdField();
        this.isReferences = isReferences;
        this.cache = new XdStorageResourceCache(services, clInfo.getClazz(), idField);
        this.idGenerator = idGenerator;
    }

    /**
     * The resources manager that owns this resource.
     *
     * @return the owning manager
     */
    public XdStorageAbstractResourcesManager getManager() {
        return manager;
    }

    public Object getResourceId() {
        return resourceId;
    }

    /**
     * PORTREL (docs/tasks/2.2.0/52): resolves this resource's recorded id to the backing
     * file path inside the OPEN folder — a fresh storage-relative id joins the open
     * folder's anchor; a legacy value (a prefix an earlier era recorded verbatim) is cut
     * at its last known {@code <root>/<Class>} boundary and re-anchored. The boundary
     * class comes from the resource's {@code clInfo}.
     *
     * @return the backing file path string
     */
    protected String resolveFileName() {
        return resolveFileName(clInfo == null ? null : clInfo.getClazz());
    }

    /**
     * PORTREL: as {@link #resolveFileName()} with an explicit boundary class (for the
     * resources whose file is named by another class's directory, e.g. the FK file under
     * the parent class's index dir).
     *
     * @param boundaryClass the class naming the legacy cut boundary; may be {@code null}
     * @return the backing file path string
     */
    protected String resolveFileName(final Class<?> boundaryClass) {
        return XdStorageResourceNamingService.resolveRecordedFileName(services.getNamingService(), resourceId,
                boundaryClass);
    }

    @Override
    public Class<?> getObjectsClass() {
        return clInfo.getClazz();
    }

    @Override
    public long getObjectsCount() {
        return cache.getObjectsCount();
    }

    @Override
    public boolean hasChanges(final XdStorageTransaction transaction) throws XdStorageException {
        return cache.hasChanges(transaction);
    }

    /**
     * Subclass hook invoked at the end of {@code prepare} — e.g. to load derived state
     * after the base file is in the cache. The default does nothing.
     *
     * @param transaction the transaction the resource is prepared for
     */
    protected void postPrepare(final XdStorageTransaction transaction) {
        // do nothing
    }

    /**
     * Subclass hook invoked at the end of phase 2 (after the changes are published) — e.g.
     * to refresh derived state. The default does nothing.
     *
     * @param transaction the committed transaction
     */
    protected void postCommit(final XdStorageTransaction transaction) {
        // do nothing
    }

    /**
     * Subclass hook invoked at the end of a rollback — e.g. to restore derived state.
     * The default does nothing.
     *
     * @param transaction the rolled-back transaction
     */
    protected void postRollback(final XdStorageTransaction transaction) {
        // do nothing
    }

    @Override
    public void lockForCommit(final XdStorageTransaction transaction) {
        // do nothing
    }

    @Override
    public void unlockAfterCommit(final XdStorageTransaction transaction) {
        // do nothing
    }

    @Override
    public void release(final XdStorageTransaction transaction) {
        cache.clear(transaction);
        manager.releaseResource(this);
        // W-4d MEMORY (docs/tasks/2.2.0/05, step 3): THE RETENTION CONTRACT — on the LAST
        // release of an eviction-active resource the cache contour drops (the subclass's
        // onLastRelease hook). Idle-only: no live holder = no locked records = nothing
        // staged is lost. The default (cacheRecordsCap=0) keeps today's exact behavior.
        // The resource OBJECT stays registered (the R-55 keep-alive).
        if (cache.isEvictionActive() && manager.isResourceIdleNow(getResourceId())) {
            onLastRelease();
        }
    }

    /**
     * W-4d MEMORY (docs/tasks/2.2.0/05, step 3): the last-release retention hook — the
     * subclass drops its cache contour and resets its prepare state; the next transaction
     * re-prepares from base+journal (the same idempotent open machinery). Default: nothing
     * (the retention rides the cacheRecordsCap flag — off by default).
     */
    protected void onLastRelease() {
        // do nothing
    }

    public Collection<XdStorageIdentifiableObject> readAsData(final XdStorageTransaction transaction) throws
            XdStorageException {
        throw new XdStorageRuntimeException("unsupported operation exception");
    }

    public boolean hasObject(final Object objectId, final XdStorageTransaction transaction) throws XdStorageException {

        return cache.hasObject(objectId);
    }

    public Collection<Object> readReferences(final XdStorageTransaction transaction) throws XdStorageException {
        return cache.read(transaction);
    }

    public void insertReference(final Object reference, final XdStorageTransaction transaction) throws
            XdStorageException {
        Object objectId = idField.get(reference);
        if ((idField.getIdGeneratorType() == XdStorageIdGeneratorType.DATABASE_GENERATOR
                || idField.getIdGeneratorType() == XdStorageIdGeneratorType.CUSTOM_GENERATOR)
                && objectId == null && idGenerator != null) {
            Object generated = idGenerator.generate(reference.getClass(), services.getStorage(), transaction);
            // TASK 16 (the journal-aware allocation): the persisted Hi-Lo counter can be
            // stale relative to the journal-era occupancy — the not-yet-folded appends own
            // ids the counter knows nothing about (the live incident 2026-12-28: the fresh
            // candidates 102/109 landed on the occupied paragraphs and the cascade upsert
            // destroyed two documents' bodies). Verify every generated id against the LIVE
            // fold-in-memory view before it lands; an occupied candidate = skipped. The
            // guard caps the pathological loop (the counter's own batch size bounds the
            // honest skips; a thousand = far past any real block).
            int guard = 0;
            while (cache.read(generated, transaction) != null && guard++ < 1000) {
                generated = idGenerator.generate(reference.getClass(), services.getStorage(), transaction);
            }
            idField.set(reference, generated);
        }
        cache.insert(reference, transaction);
        manager.updateCounterByObjectAdded(clInfo.getClazz(), this);
    }

    public void deleteReference(final Object reference, final XdStorageTransaction transaction) throws
            XdStorageException {
        cache.delete(idField.get(reference), transaction);
        manager.updateCounterByObjectRemoved(clInfo.getClazz(), this);
    }

    public <T> T find(final Object object, final XdStorageTransaction transaction) throws XdStorageException {
        return cache.findUnidentified(object, transaction);
    }

    public <T> Collection<T> read(final XdStorageTransaction transaction) throws XdStorageException {

        return cache.read(transaction);
    }

    public <T> Collection<T> read(final XdStorageTransaction transaction, final IXdStoragePredicate<T> predicate) throws
            XdStorageException {
        return cache.read(transaction, predicate);
    }

    public <T> void watch(final XdStorageTransaction transaction, final IXdStorageWatcher<T> watcher) throws
            XdStorageException {
        cache.watch(transaction, watcher);
    }

    public void readByReference(final Object reference, final XdStorageTransaction transaction) throws
            XdStorageException {
        cache.readByReference(reference, transaction);
    }

    public Object read(final Object id, final XdStorageTransaction transaction) throws XdStorageException {

        return cache.read(id, transaction);
    }

    public void insert(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        cache.insert(object, transaction);
        manager.updateCounterByObjectAdded(clInfo.getClazz(), this);
    }

    public void update(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        cache.update(object, transaction);
    }

    public void delete(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        cache.delete(idField.get(object), transaction);
        manager.updateCounterByObjectRemoved(clInfo.getClazz(), this);
    }

    @Override
    public boolean isDeleted(Object id, XdStorageTransaction transaction) {
        XdStorageCacheRecord record = cache.records().get(id);
        return record != null && record.isDeleteChange() && record.isChangedByTransaction(transaction);
    }

    @Override
    public IXdStorageDaoResource getDao() {
        return this;
    }
}
