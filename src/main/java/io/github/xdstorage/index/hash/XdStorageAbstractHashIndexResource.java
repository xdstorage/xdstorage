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

package io.github.xdstorage.index.hash;

import io.github.xdstorage.resource.*;
import io.github.xdstorage.resource.cache.IXdStorageCacheInternalListener;
import io.github.xdstorage.resource.cache.XdStorageCacheCommitPhase;
import io.github.xdstorage.resource.cache.XdStorageCacheRecord;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.index.IXdStorageChangeIndexRollback;
import io.github.xdstorage.index.IXdStorageIndexDaoResource;
import io.github.xdstorage.index.IXdStorageIndexResourceObject;
import io.github.xdstorage.index.XdStorageIndexResourceCache;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Abstract base of the hash id-index resource family: an in-memory id {@code ->}
 * data-fragment map ({@link XdStorageIndexResourceCache}) backed by a transactional
 * resource of {@link XdStorageHashIndexRecord} entries. Inserts route the object into a
 * not-yet-full fragment (or into a fresh fragment keyed by the id when none is free),
 * registering an {@link IXdStorageChangeIndexRollback} compensation per staged insert so a
 * rollback undoes exactly the id-map mutations; deletes drop the record; reads resolve the
 * id through the map and pass through to the owning data-fragment resource. Subclasses add
 * the persistence lifecycle (prepare, two-phase commit, journaling) and call {@code
 * #postPrepare}, {@code #postCommit} and {@code #postRollback} at the lifecycle points.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public abstract class XdStorageAbstractHashIndexResource implements IXdStorageIndexResourceObject,
        IXdStorageIndexDaoResource {

    private static final Logger log = LoggerFactory.getLogger(XdStorageAbstractHashIndexResource.class);

    /** Engine services locator (storage access, config, IO factory, id generator). */
    protected final XdStorageServicesLocator services;

    /** The resources manager used to lock and release the data-fragment resources. */
    protected final XdStorageAbstractResourcesManager manager;

    /** The storage-wide unique id of this index resource (its file path). */
    protected final Object resourceId;

    /** Optional id generator used by subclasses to mint ids on insert ({@code null} when absent). */
    protected final IXdStorageIdGenerator idGenerator;

    /** Class metadata of the index RECORD class ({@link XdStorageHashIndexRecord}). */
    protected final XdStorageClassInfo clInfo;

    /** Id-field accessor of the record class. */
    protected final XdStorageObjectIdField idField;

    /** Whether this resource stores reference entries rather than id-index records (always {@code false} here). */
    protected final boolean isReferences;

    /** Transaction resource cache holding the persisted {@link XdStorageHashIndexRecord} entries. */
    protected final XdStorageResourceCache cache;

    /** The logical name of the index this resource serves. */
    protected final String indexName;

    /** The lock-free id {@code ->} data-fragment map serving the point lookups. */
    protected final XdStorageIndexResourceCache index;

    /** Per-transaction stacks of compensations for staged id-map mutations (keyed by transaction id). */
    protected final Map<String, Stack<IXdStorageChangeIndexRollback>> rollbacks = new ConcurrentHashMap<String,
            Stack<IXdStorageChangeIndexRollback>>();

    /** Class metadata of the ENTITY class being indexed. */
    protected final XdStorageClassInfo objectClInfo;

    /** Id-field accessor of the ENTITY class being indexed. */
    protected final XdStorageObjectIdField objectIdField;

    /**
     * map [transactionId, list [listener]]
     */
    private final Map<String, List<IXdStorageInternalListener>> listeners = new ConcurrentHashMap<>();

    /**
     * Creates the resource without an id generator (ids must be set by the caller).
     *
     * @param services     the engine services locator
     * @param manager      the resources manager owning this resource
     * @param resourceId   the storage-wide unique resource id (the backing file path)
     * @param indexName    the logical index name
     * @param clInfo       metadata of the ENTITY class being indexed
     * @param fragmentSize the record capacity of one data fragment
     */
    protected XdStorageAbstractHashIndexResource(final XdStorageServicesLocator services,
                                                 final XdStorageAbstractResourcesManager manager,
                                                 final Object resourceId, final String indexName,
                                                 final XdStorageClassInfo clInfo, final int fragmentSize) {
        this.services = services;
        this.manager = manager;
        this.resourceId = resourceId;
        this.clInfo = XdStorageObjectUtils.getClassInfo(XdStorageHashIndexRecord.class);
        this.idField = this.clInfo.getIdField();
        this.isReferences = false;
        this.cache = new XdStorageResourceCache(services, clInfo.getClazz(), idField);
        this.cache.setIsolationLevel(XdStorageIsolationLevel.READ_COMMITTED);
        this.cache.setInternalListener(new XdStorageCacheInternalListener());
        this.idGenerator = null;

        this.indexName = indexName;
        this.index = new XdStorageIndexResourceCache(fragmentSize);
        this.objectClInfo = clInfo;
        this.objectIdField = clInfo.getIdField();
    }

    /**
     * Creates the resource with an id generator for subclass-driven id minting on insert.
     *
     * @param services     the engine services locator
     * @param manager      the resources manager owning this resource
     * @param resourceId   the storage-wide unique resource id (the backing file path)
     * @param indexName    the logical index name
     * @param clInfo       metadata of the ENTITY class being indexed
     * @param idGenerator  the id generator applied when an inserted object has no id yet
     * @param fragmentSize the record capacity of one data fragment
     */
    protected XdStorageAbstractHashIndexResource(final XdStorageServicesLocator services,
                                                 final XdStorageAbstractResourcesManager manager,
                                                 final Object resourceId, final String indexName,
                                                 final XdStorageClassInfo clInfo, final IXdStorageIdGenerator
                                                         idGenerator,
                                                 final int fragmentSize) {
        this.services = services;
        this.manager = manager;
        this.resourceId = resourceId;
        this.clInfo = XdStorageObjectUtils.getClassInfo(XdStorageHashIndexRecord.class);
        this.idField = this.clInfo.getIdField();
        this.isReferences = false;
        this.cache = new XdStorageResourceCache(services, clInfo.getClazz(), idField);
        this.cache.setIsolationLevel(XdStorageIsolationLevel.READ_COMMITTED);
        this.cache.setInternalListener(new XdStorageCacheInternalListener());
        this.idGenerator = idGenerator;

        this.indexName = indexName;
        this.index = new XdStorageIndexResourceCache(fragmentSize);
        this.objectClInfo = clInfo;
        this.objectIdField = clInfo.getIdField();
    }

    @Override
    public void registerListener(IXdStorageInternalListener listener, IXdStorageTransaction transaction) {
        List<IXdStorageInternalListener> list = listeners.computeIfAbsent(transaction.getTransactionId(),
                tId -> Collections.synchronizedList(new ArrayList<>()));
        list.add(listener);
    }

    /** @return the storage-wide unique id of this index resource */
    @Override
    public Object getResourceId() {
        return resourceId;
    }

    /** @return the index record class this resource persists ({@code XdStorageHashIndexRecord}) */
    @Override
    public Class<?> getObjectsClass() {
        return clInfo.getClazz();
    }

    /** @return the number of index records currently held by the resource cache */
    @Override
    public long getObjectsCount() {
        return cache.getObjectsCount();
    }

    /**
     * @param transaction the transaction to inspect
     * @return {@code true} when the transaction has staged changes in this resource
     * @throws XdStorageException on a storage-level failure
     */
    @Override
    public boolean hasChanges(final XdStorageTransaction transaction) throws XdStorageException {
        return cache.hasChanges(transaction);
    }

    /**
     * Lifecycle hook called after preparation: fills the id {@code ->} fragment map from
     * the record cache (once, when the map is still empty), so point lookups do not touch
     * the record cache.
     *
     * @param transaction the transaction the resource was prepared for
     * @throws XdStorageException on a storage-level failure
     */
    protected void postPrepare(final XdStorageTransaction transaction) throws XdStorageException {
        if (index.isClear()) {
            final Collection<Object> objects = cache.read(transaction);
            for (final Object object : objects) {
                final XdStorageHashIndexRecord record = (XdStorageHashIndexRecord) object;
                index.insertRecord(record.getObjectId(), record.getResourceId());
            }
        }
    }

    /**
     * Lifecycle hook called after a successful commit: discards the transaction's rollback
     * stack — its compensations are never applied.
     *
     * @param transaction the committed transaction
     */
    protected void postCommit(final XdStorageTransaction transaction) {
        rollbacks.remove(transaction.getTransactionId());
    }

    /**
     * Lifecycle hook called after a rollback: pops and applies the transaction's registered
     * compensations (LIFO), undoing the staged id-map mutations.
     *
     * @param transaction the rolled-back transaction
     */
    protected void postRollback(final XdStorageTransaction transaction) {
        final Stack<IXdStorageChangeIndexRollback> stack = rollbacks.remove(transaction.getTransactionId());
        if (stack != null) {
            while (!stack.isEmpty()) {
                stack.pop().rollback();
            }
        }
    }

    /**
     * Registers one compensation on the transaction's rollback stack.
     *
     * @param transaction the transaction whose staged mutation is compensated
     * @param rb          the compensation to apply if the transaction rolls back
     */
    protected void registerRollback(final XdStorageTransaction transaction, final IXdStorageChangeIndexRollback rb) {
        Stack<IXdStorageChangeIndexRollback> stack = rollbacks.get(transaction.getTransactionId());
        if (stack == null) {
            rollbacks.put(transaction.getTransactionId(), stack = new Stack<IXdStorageChangeIndexRollback>());
        }
        stack.push(rb);
    }

    /**
     * No-op: the hash family does not serialize its commit phases — subclasses override
     * this when they need a commit lock.
     *
     * @param transaction the transaction acquiring the lock
     */
    @Override
    public void lockForCommit(final XdStorageTransaction transaction) {
        // do nothing
    }

    /**
     * No-op: nothing to release for the base implementation.
     *
     * @param transaction the transaction releasing the lock
     */
    @Override
    public void unlockAfterCommit(final XdStorageTransaction transaction) {
        listeners.remove(transaction.getTransactionId());
    }

    /**
     * Releases the resource: clears the transaction's cache contours and returns the
     * resource to the manager.
     *
     * @param transaction the transaction releasing the resource
     */
    @Override
    public void release(final XdStorageTransaction transaction) {
        cache.clear(transaction);
        manager.releaseResource(this);
    }

    /**
     * Looks up the data-fragment resource id mapped to the given object id.
     *
     * @param id          the object id to look up
     * @param transaction the transaction whose snapshot defines visibility (the map is
     *                    shared, so the lookup is effectively committed-state)
     * @return the data-fragment resource id, or {@code null} when unknown
     */
    public Object getObjectResourceId(final Object id, final XdStorageTransaction transaction) {
        return index.getResourceId(id);
    }

    /**
     * Whether the index knows the given object id.
     *
     * @param id          the object id to test
     * @param transaction the transaction whose snapshot defines visibility
     * @return {@code true} when the id maps to a data fragment
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public boolean has(final Object id, final XdStorageTransaction transaction) throws XdStorageException {

        return index.getResourceId(id) != null;
    }

    /**
     * Reads every indexed object by walking the id map fragment by fragment and loading
     * each fragment's records through its data resource.
     *
     * @param transaction the transaction whose snapshot defines visibility
     * @return the objects visible to this transaction (never {@code null})
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public Collection<Object> read(final XdStorageTransaction transaction) throws XdStorageException {

        final List<Object> result = new ArrayList<>();
        final Collection<Object> ids = index.getResourcesIds();
        for (final Object resourceId : ids) {
            final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
            result.addAll(resource.read(transaction));
        }
        return result;
    }

    /**
     * Reads the indexed objects that pass the predicate, by the same fragment walk as
     * {@code #read(XdStorageTransaction)}; the predicate is applied per fragment.
     *
     * @param <T>         the element type the result collection is viewed as
     * @param transaction the transaction whose snapshot defines visibility
     * @param predicate   the filter applied to each candidate object
     * @return the matching objects visible to this transaction (never {@code null})
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public <T> Collection<T> read(final XdStorageTransaction transaction, final IXdStoragePredicate<T> predicate) throws
            XdStorageException {
        final List<T> result = new ArrayList<>();
        final Collection<Object> ids = index.getResourcesIds();
        for (final Object resourceId : ids) {
            final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
            result.addAll(resource.read(transaction, predicate));
        }
        return result;
    }

    /**
     * Delivers every indexed object (wrapped as an unmodifiable view) to the watcher, by
     * the same fragment walk as {@code #read(XdStorageTransaction)}.
     *
     * @param <T>         the element type the watcher receives
     * @param transaction the transaction whose snapshot defines visibility
     * @param watcher     the callback invoked once per visible object
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public <T> void watch(final XdStorageTransaction transaction, final IXdStorageWatcher<T> watcher) throws
            XdStorageException {
        final Collection<Object> ids = index.getResourcesIds();
        for (final Object resourceId : ids) {
            final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
            resource.watch(transaction, watcher);
        }
    }

    /**
     * Populates the given reference object in place from its stored record: the reference's
     * id is resolved through the id map, then the data fragment fills the reference.
     *
     * @param reference   the reference object to populate (its id field must be set)
     * @param transaction the transaction whose snapshot defines visibility
     * @throws XdStorageException           when the index does not know the reference's id,
     *         or on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public void readByReference(final Object reference, final XdStorageTransaction transaction) throws
            XdStorageException {
        final Object objectId = objectIdField.get(reference);
        final Object resourceId = index.getResourceId(objectId);
        if (resourceId == null) {
            // F4 (docs/tasks/2.4.0/02): маршрут удален чужим структурным коммитом —
            // SNAPSHOT-читатель, чей снимок старее, ребенком все еще владеет; снимаем
            // его версию с цепочки записей через фрагменты класса.
            for (final Object fragmentId : manager.dataFragmentIdsOf(objectClInfo.getClazz())) {
                final IXdStorageDaoResource fragment = manager.lockResource(fragmentId, objectClInfo, transaction);
                try {
                    fragment.readByReference(reference, transaction);
                    return;
                } catch (final XdStorageException invisibleOrAbsent) {
                    // этот фрагмент не хранит снимко-видимую версию id — идем дальше
                }
            }
            throw new XdStorageException("cannot load by reference object of class " + reference.getClass() +
                    " with id " + objectId);
        }

        final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
        resource.readByReference(reference, transaction);
    }

    /**
     * Loads one object by id: resolves the id through the id map and reads the record from
     * its data fragment.
     *
     * @param id          the object id to load
     * @param transaction the transaction whose snapshot defines visibility
     * @return the stored object, or {@code null} when the id is unknown
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public Object read(final Object id, final XdStorageTransaction transaction) throws XdStorageException {

        final Object resourceId = index.getResourceId(id);
        if (resourceId == null) {
            // F4 (docs/tasks/2.4.0/02): карта id→фрагмент живая (инфраструктура всегда
            // READ COMMITTED) — чужой delete выкидывает ключ СТРУКТУРНО, до
            // снимко-осознанного слоя записей. SNAPSHOT-читатель, чей снимок старее,
            // ребенком все еще владеет: обходим фрагменты класса, слой записей отвечает
            // из цепочки версий (шрам удаления = узел на/ниже снимка читателя).
            return readThroughClassFragments(id, transaction);
        }

        final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
        final Object object = resource.read(id, transaction);
        if (System.getProperty("f4.debug") != null && object == null
                && id instanceof String && ((String) id).startsWith("c-")) { // TEMP
            org.slf4j.LoggerFactory.getLogger(XdStorageAbstractHashIndexResource.class).warn(
                    "[f4-hitnull] id={} routed={} reader={}", id, resourceId,
                    transaction.getSnapshotSerial());
        }
        return object;
    }

    /**
     * F4 (docs/tasks/2.4.0/02): the snapshot fallback walk over the entity class's data
     * fragments — the hash-map twin of the btree walker. The id map is live-committed
     * state: a foreign delete removes the id→fragment mapping for EVERY reader, and the
     * snapshot-aware record layer (the version chain holding the reader's version as the
     * delete scar) is never reached. This walk locks every known fragment of the class
     * and lets its cache resolve the reader's version; it fires only on a routing miss,
     * so the steady-state cost is zero.
     *
     * @param id          the object id the id map could not resolve
     * @param transaction the reading transaction whose snapshot defines visibility
     * @return the version visible to this transaction, or {@code null} when the record is
     *         absent from the reader's snapshot in every fragment
     * @throws XdStorageException on a storage-level failure
     */
    public Object readThroughClassFragments(final Object id, final XdStorageTransaction transaction) throws
            XdStorageException {
        if (System.getProperty("f4.debug") != null && id != null && id.toString().startsWith("c-")) { // TEMP
            org.slf4j.LoggerFactory.getLogger(XdStorageAbstractHashIndexResource.class).warn(
                    "[f4-walk-enter] id={} reader={}", id, transaction.getSnapshotSerial());
        }
        // F4: ПЕРВЫЙ рубеж — РЕЕСТР версий хранилища (независим от жизни фрагментов:
        // файл поименнованного фрагмента выпадает из инвентаря при удалении ребёнка)
        final io.github.xdstorage.resource.cache.XdStorageSnapshotVersionRegistry registry =
                services.getSnapshotVersions();
        final Long readerSerial = transaction.getSnapshotSerial();
        if (registry != null && readerSerial != null && readerSerial > 0) {
            final io.github.xdstorage.resource.cache.XdStorageSnapshotVersion node =
                    registry.readVisible(objectClInfo.getClazz(), id, readerSerial);
            if (node != null && node.object != null) {
                final Object cloned = services.getCloner().cloneAndWrap(node.object,
                        services.getStorage(), transaction);
                return cloned;
            }
            if (node != null) {
                return null; // узел удаления на/ниже снимка — записи в снимке нет
            }
        }
        for (final Object fragmentId : manager.dataFragmentIdsOf(objectClInfo.getClazz())) {
            final IXdStorageDaoResource fragment = manager.lockResource(fragmentId, objectClInfo, transaction);
            Object object = null;
            if (fragment instanceof io.github.xdstorage.resource.XdStorageResource) {
                object = ((io.github.xdstorage.resource.XdStorageResource) fragment)
                        .readSnapshotScar(id, transaction);
            } else {
                object = fragment.read(id, transaction);
            }
            if (object != null) {
                return object;
            }
        }
        return null;
    }

    /**
     * Indexes a new object: stores the record into a not-yet-full data fragment (or a fresh
     * fragment keyed by the object id when none is free), writes the {@link
     * XdStorageHashIndexRecord} into the record cache, registers the id {@code ->} fragment
     * mapping and a compensating removal for transaction rollback.
     *
     * @param object      the object to insert (its id field must be set)
     * @param transaction the transaction the insert is staged into
     * @throws XdStorageException           on a storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public void insert(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final Object objectId = objectIdField.get(object);
        boolean isInserted = false;
        final Object freeResourceId = index.getFreeResourceId();
        if (freeResourceId != null) {
            final IXdStorageDaoResource resource = manager.lockResource(freeResourceId, objectClInfo, transaction);
            resource.insert(object, transaction);

            final XdStorageHashIndexRecord record = new XdStorageHashIndexRecord(objectId, resource.getResourceId());
            cache.insert(record, transaction);

            index.insertRecord(objectId, resource.getResourceId());
            registerRollback(transaction, new IXdStorageChangeIndexRollback() {

                @Override
                public void rollback() {
                    index.deleteRecord(objectId);
                }
            });
            isInserted = true;
        }
        if (!isInserted) {
            final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
            final IXdStorageDaoResource resource = manager.lockResource(clInfo, objectId, transaction);
            resource.insert(object, transaction);

            final XdStorageHashIndexRecord record = new XdStorageHashIndexRecord(objectId, resource.getResourceId());
            cache.insert(record, transaction);

            index.insertRecord(objectId, resource.getResourceId());
            registerRollback(transaction, new IXdStorageChangeIndexRollback() {

                @Override
                public void rollback() {
                    index.deleteRecord(objectId);
                }
            });
        }
    }

    /**
     * Updates the stored record of an existing indexed object: resolves the id through the
     * id map and delegates to the owning data fragment.
     *
     * @param object      the object to update (its id must already be indexed)
     * @param transaction the transaction the update is staged into
     * @throws XdStorageException           when the object's id is not indexed, or on a
     *         storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public void update(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final Object objectId = objectIdField.get(object);
        final Object resourceId = index.getResourceId(objectId);
        if (resourceId == null) {
            throw new XdStorageException("object of class " + object.getClass() + " with id " + objectId +
                    " does not exists");
        }

        final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
        resource.update(object, transaction);
    }

    /**
     * Removes the stored record of an indexed object: deletes it through the owning data
     * fragment (transactionally rolled back on failure) and drops the id-index record.
     *
     * @param object      the object to delete (its id must already be indexed)
     * @param transaction the transaction the delete is staged into
     * @throws XdStorageException           when the object's id is not indexed, or on a
     *         storage-level failure
     * @throws XdStorageException on a connection-level failure (a retry may help)
     */
    public void delete(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final Object objectId = objectIdField.get(object);
        final Object resourceId = index.getResourceId(objectId);
        if (resourceId == null) {
            throw new XdStorageException("object of class " + object.getClass() + " with id " + objectId +
                    " does not exists");
        }

        final IXdStorageDaoResource resource = manager.lockResource(resourceId, objectClInfo, transaction);
        resource.delete(object, transaction); // will be rolled back

        cache.delete(objectId, transaction);
    }

    @Override
    public boolean isDeleted(Object objectId, XdStorageTransaction transaction) throws XdStorageException {

        XdStorageCacheRecord record = cache.records().get(objectId);
        return record != null && record.isDeleteChange() && record.isChangedByTransaction(transaction);
    }

    /** @return this resource itself — the hash id-index resource is its own DAO */
    @Override
    public IXdStorageIndexDaoResource getDao() {
        return this;
    }

    private class XdStorageCacheInternalListener implements IXdStorageCacheInternalListener {
        @Override
        public void notify(XdStorageCacheCommitPhase phase, XdStorageObjectOperationType change, Object oldObject,
                Object newObject, IXdStorageTransaction transaction) {
            List<IXdStorageInternalListener> listenerList = listeners.get(transaction.getTransactionId());
            if (listenerList != null) {
                listenerList.forEach(listener -> listener.notify(phase, change, oldObject, newObject, transaction));
            }
        }
    }
}
