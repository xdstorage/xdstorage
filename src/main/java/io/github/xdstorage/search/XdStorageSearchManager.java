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

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.foreignkey.IXdStorageForeignKeyEngine;
import io.github.xdstorage.foreignkey.IXdStorageForeignKeyResource;
import io.github.xdstorage.index.IXdStorageIndexDaoResource;
import io.github.xdstorage.observing.IXdStorageIdObservableWrapper;
import io.github.xdstorage.observing.XdStorageAbstractIdObserver;
import io.github.xdstorage.observing.XdStorageObserverService;
import io.github.xdstorage.resource.IXdStorageDaoResource;
import io.github.xdstorage.search.data.XdStorageSearchIndexRecord;
import io.github.xdstorage.btree.IXdStorageBTreeViewer;
import io.github.xdstorage.search.key.XdStorageSearchIndexKey;
import io.github.xdstorage.search.key.XdStorageSearchIndexOperationType;
import io.github.xdstorage.search.query.IXdStorageCriterion;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.IXdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageChildCriterion;
import io.github.xdstorage.search.query.XdStorageEnumRange;
import io.github.xdstorage.search.query.XdStorageNullCriterion;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The query executor of the secondary search indexes: maintains every declared index on
 * insert/update/delete (assembling one {@code XdStorageSearchIndexRecord} per index from
 * the live object, deferring id-less members until their ids are assigned) and executes
 * queries by picking an access plan per criterion — a bounded ordered B+tree walk for the
 * range family (FP-1a), an exact key lookup for EQUALS, a whole-index scan otherwise —
 * with FP-1b ORDER BY / LIMIT / OFFSET shaping (and its LIMIT pushdown) and a record-level
 * {@code count()} path. Every result object is re-read through the caller's transaction,
 * so results stay snapshot-consistent even against a live index tree.
 *
 * <p>Engine-internal — not part of the public API. Instances are stateless beyond the
 * services locator and safe to share across threads; per-query state lives in the call.
 * </p>
 */
public class XdStorageSearchManager implements IXdStorageSearchManager {

    private static final Logger log = LoggerFactory.getLogger(XdStorageSearchManager.class);

    /** The engine's service locator (storage, resources manager, canonical instances). */
    protected final XdStorageServicesLocator services;

    /** TME10 (docs/tasks/2.3.0/08): the enum trees whose misorder was checked this session. */
    private final Map<String, Boolean> misorderChecked = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * TME10 (docs/tasks/2.3.0/08): the misordered enum trees detected this session —
     * {@code Class#getName() + "#" + indexName}. The routing consumes the flag: the first
     * find through a flagged tree rebuilds it from the records (the 62 machinery) and both
     * flags die.
     */
    private final Map<String, Boolean> misorderedIndexes = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 31 IDXCONC: whether this engine mounted its folder READ-ONLY (no writer seat,
     * the committed-only snapshot — MULTIREAD 28). On the mount the index-tree
     * maintenance (the torn-family rebuild, the misorder heal) belongs to the WRITER
     * at its next open: the trees sit OUTSIDE the atomic-write family, and a rebuild
     * here would delete/rewrite tree files beside the live writer. The queries that
     * hit the maintenance need answer by the DEFERRED SCAN instead (see
     * {@link #searchByDeferredScanOnMount}); the broken DATA still refuses loudly.
     */
    private final boolean readOnlyMount;

    /**
     * Creates a manager bound to the engine's services.
     *
     * @param provider the services locator of the owning storage engine
     */
    public XdStorageSearchManager(final XdStorageServicesLocator provider) {
        this(provider, false);
    }

    /**
     * Creates a manager bound to the engine's services, with the mount policy.
     *
     * @param provider       the services locator of the owning storage engine
     * @param readOnlyMount  {@code true} for the read-only mount policy (31 IDXCONC)
     */
    public XdStorageSearchManager(final XdStorageServicesLocator provider, final boolean readOnlyMount) {
        this.services = provider;
        this.readOnlyMount = readOnlyMount;
    }

    @Override
    public boolean hasIndex(final Object object) {
        return !XdStorageObjectUtils.getClassInfo(object.getClass()).getIndexes().isEmpty();
    }

    /**
     * Assembles the index record of one object for one declared index: the id, the
     * PRIMARY index value (the first declared index field — the tree's ordering key),
     * the remaining indexed fields, and the indexed child-entity references. When the
     * object or one of its children has no id yet, the record is returned inside an
     * observable wrapper that completes the identification as soon as the engine assigns
     * the missing id.
     *
     * @param index       the declared index definition to build the record for
     * @param object      the entity instance to read the indexed values from
     * @param transaction the caller's transaction (used to resolve the object's resource id)
     * @return the assembled record, possibly wrapped while an id is still pending
     * @throws XdStorageException           when the object's resource id cannot be resolved
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    protected XdStorageSearchIndexRecord buildIndexRecord(final XdStorageSearchIndex index, final Object object,
                                                          final XdStorageTransaction transaction) throws
                                                                XdStorageException {
        final XdStorageSearchIndexRecord record = new XdStorageSearchIndexRecord();

        final XdStorageObjectIdField idField = index.getIdField();
        final Object id = idField.get(object);

        final XdStorageSearchIndexRecordConfermer confermer = new XdStorageSearchIndexRecordConfermer();
        IXdStorageIdObservableWrapper recordWrapper = null;
        if(id == null) {
            confermer.registerObjectWithoutIdentifier(object);
            recordWrapper = createRecordWrapper(object, transaction, record, idField, confermer);
        } else {
            setIdentifyableInformation(record, id, object, idField, transaction);
        }

        final XdStorageObjectField primaryField = index.getPrimaryField();
        record.setPrimaryIndexValue(primaryField.get(object));

        for (final Map.Entry<String, XdStorageObjectField> entry : index.getFieldAccesors().entrySet()) {
            Object value = entry.getValue().get(object);
            // SECINDEX (docs/tasks/2.3.0/20): the enum accessor values normalize to their
            // NAME strings — the same shape the yaml reload produces — so the record-level
            // criterion comparison behaves identically in-session and after the reopen
            // (the pre-fix asymmetry: the live enum vs the criterion's name string never
            // matched, and the unindexed field answered the inverted null pair instead).
            if (value != null && entry.getValue().getFieldInfo().getClazz().isEnum()) {
                value = ((Enum<?>) value).name();
            }
            record.setFieldValue(entry.getKey(), value);
        }
        final Collection<List<XdStoragePair<String, XdStorageObjectField>>> childsByProperties = index
                .getChildAccessors();
        for (final List<XdStoragePair<String, XdStorageObjectField>> childAccessors : childsByProperties) {
            for (final XdStoragePair<String, XdStorageObjectField> childProperty : childAccessors) {
                final String propertyName = childProperty.a;
                final Object propertyValue = childProperty.b.get(object);
                if (propertyValue == null) {
                    continue;
                }

                final Class<?> propertyClass = XdStorageObjectUtils.getEntityClass(propertyValue.getClass());
                if (propertyClass.isArray()) {
                    final Class<?> type = XdStorageObjectUtils.getEntityClass(propertyClass.getComponentType());
                    recordWrapper = addArrayObjectsPropertiesToIndex(propertyName, index, record, type, (Object[])
                            propertyValue,
                            recordWrapper, confermer, object, idField, transaction);
                } else if (propertyValue instanceof Collection<?>) {
                    recordWrapper = addCollectionObjectsPropertiesToIndex(propertyName, index, record, (Collection<?>)
                            propertyValue,
                            recordWrapper, confermer, object, idField, transaction);
                } else if (propertyValue instanceof Map<?, ?>) {
                    recordWrapper = addMapObjectsPropertiesToIndex(propertyName, index, record, (Map<?, ?>)
                            propertyValue,
                            recordWrapper, confermer, object, idField, transaction);
                } else {
                    recordWrapper = addObjectPropertiesToIndex(propertyName, index, record, propertyClass,
                            propertyValue,
                            recordWrapper, confermer, object, idField, transaction);
                }
            }
        }

        return recordWrapper != null ? (XdStorageSearchIndexRecord) recordWrapper : record;
    }

    private IXdStorageIdObservableWrapper createRecordWrapper(final Object object, final XdStorageTransaction
            transaction,
                                                              final XdStorageSearchIndexRecord record, final
                                                                XdStorageObjectIdField idField,
                                                              final XdStorageSearchIndexRecordConfermer confermer) {
        IXdStorageIdObservableWrapper recordWrapper;
        recordWrapper = XdStorageObserverService.getObservableWrapper(record);

        if (idField.get(object) == null) {
            final IXdStorageIdObservableWrapper objectWrapper = XdStorageObserverService.getObservableWrapper(object);
            final IXdStorageIdObservableWrapper finalRecordWrapper = recordWrapper;
            objectWrapper.addObserver(new XdStorageAbstractIdObserver() {
                @Override
                public void onNewIdIsSet(final IXdStorageIdObservableWrapper wrapper, final Object id) {
                    confermer.unregisterObjectWithoutIdentifier(XdStorageObjectUtils
                            .getWrappedObjectOrSameObject(wrapper));
                    if (confermer.noObjectsWithoutIdentifier()) {
                        final XdStorageSearchIndexRecord wrappedRecord = (XdStorageSearchIndexRecord)
                                finalRecordWrapper;
                        try {
                            setIdentifyableInformation(wrappedRecord, id, object, idField, transaction);
                        } catch (final XdStorageException e) {
                            throw new XdStorageRuntimeException(e);
                        }
                    } else {
                        confermer.setIdForRootObject(id);
                    }
                }
            });
        }
        return recordWrapper;
    }

    private void setIdentifyableInformation(final XdStorageSearchIndexRecord record, final Object id,
                                            final Object object, final XdStorageObjectIdField idField,
                                            final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageSearchIndexRecord wrappedRecord = XdStorageObjectUtils.getWrappedObjectOrSameObject(record);
        final Object resourceId = getResourceId(id, object, idField, transaction);
        wrappedRecord.setResourceId(resourceId);
        record.setId(id);
    }

    /**
     * CHILDPROP 77 (docs/tasks/2.2.0/77): resolves a child-element REFERENCE STUB to the
     * real child record read through the owning transaction. A loaded parent's AutoSave
     * collection materializes the stored {@code reference:} items as id-only stubs (the
     * generated wrappers / the R-53 parser placeholders) — the parent's index-record
     * rebuild read the stub's null fields and wrote the flattened copy EMPTY: the join
     * answered at the save and went silent at the parent's own update (the parent-update
     * drop), and the child-alone refresh ({@link #updateParentJoinRecords}) would have
     * written the same empties. The plain transaction read serves the staged child state
     * first (the read-your-own-writes), so every rebuild carries the children's current
     * values. A real object (the in-memory cascade children) or a stub whose record is
     * absent (the child deleted in this transaction — today's null-valued copy shape
     * kept) returns unchanged.
     */
    private Object resolveChildReference(final Object childObject, final Class<?> cl,
                                         final XdStorageTransaction transaction) throws XdStorageException {

        if (childObject == null || !XdStorageObjectUtils.isReference(childObject)) {
            return childObject;
        }
        final XdStorageObjectIdField childIdField = XdStorageObjectUtils.getClassInfo(cl).getIdField();
        if (childIdField == null) {
            return childObject;
        }
        final Object referenceId = childIdField.get(childObject);
        if (referenceId == null) {
            return childObject;
        }
        final Object resolved = services.getStorage().load(cl, referenceId, transaction);
        return resolved != null ? resolved : childObject;
    }

    private IXdStorageIdObservableWrapper addCollectionObjectsPropertiesToIndex(final String childFieldName, final
            XdStorageSearchIndex index,
                                                                                final XdStorageSearchIndexRecord record,
                                                                final Collection<?> collection,
                                                                                final IXdStorageIdObservableWrapper
                                                                wrapper, final XdStorageSearchIndexRecordConfermer
                                                                confermer,
                                                                                final Object rootObject, final
                                                                XdStorageObjectIdField rootObjectIdField,
                                                                                final XdStorageTransaction transaction)
                                                                throws XdStorageException {

        IXdStorageIdObservableWrapper recordWrapper = wrapper;
        for (final Object object : collection) {
            final Class<?> cl = XdStorageObjectUtils.getEntityClass(object.getClass());
            final Object childObject = resolveChildReference(object, cl, transaction);

            final XdStorageObjectIdField idField = index.getChildIdField(cl);
            final Map<String, XdStorageObjectField> accessors = index.getChildFieldAccesors(cl);

            final Object objectId = idField.get(childObject);
            if(objectId == null) {
                confermer.registerObjectWithoutIdentifier(childObject);

                if(recordWrapper == null) {
                    recordWrapper = createRecordWrapper(rootObject, transaction, record, rootObjectIdField, confermer);
                }

                createChildWrapper(childFieldName, record, confermer, transaction, childObject, cl, rootObject,
                        rootObjectIdField, accessors);
            } else {
                setChildInformation(childFieldName, record, childObject, cl, accessors, objectId);
            }
        }

        return recordWrapper;
    }



    private IXdStorageIdObservableWrapper addMapObjectsPropertiesToIndex(final String childFieldName, final
            XdStorageSearchIndex index,
                                                                         final XdStorageSearchIndexRecord record, final
                                                                Map<?, ?> map,
                                                                         final IXdStorageIdObservableWrapper wrapper,
                                                                final XdStorageSearchIndexRecordConfermer confermer,
                                                                         final Object rootObject, final
                                                                XdStorageObjectIdField rootObjectIdField,
                                                                         final XdStorageTransaction transaction) throws
                                                                XdStorageException {
        IXdStorageIdObservableWrapper recordWrapper = wrapper;
        for (final Object object : map.values()) {
            final Class<?> cl = XdStorageObjectUtils.getEntityClass(object.getClass());
            final Object childObject = resolveChildReference(object, cl, transaction);

            final XdStorageObjectIdField idField = index.getChildIdField(cl);
            final Map<String, XdStorageObjectField> accessors = index.getChildFieldAccesors(cl);

            final Object objectId = idField.get(childObject);
            if(objectId == null) {
                confermer.registerObjectWithoutIdentifier(childObject);

                if(recordWrapper == null) {
                    recordWrapper = createRecordWrapper(rootObject, transaction, record, rootObjectIdField, confermer);
                }

                createChildWrapper(childFieldName, record, confermer, transaction, childObject, cl, rootObject,
                        rootObjectIdField, accessors);
            } else {
                setChildInformation(childFieldName, record, childObject, cl, accessors, objectId);
            }
        }

        return recordWrapper;
    }

    private IXdStorageIdObservableWrapper addArrayObjectsPropertiesToIndex(final String childFieldName, final
            XdStorageSearchIndex index,
                                                                           final XdStorageSearchIndexRecord record,
                                                                final Class<?> cl, final Object[] arr,
                                                                           final IXdStorageIdObservableWrapper wrapper,
                                                                final XdStorageSearchIndexRecordConfermer confermer,
                                                                           final Object rootObject, final
                                                                XdStorageObjectIdField rootObjectIdField,
                                                                           final XdStorageTransaction transaction)
                                                                throws XdStorageException {

        IXdStorageIdObservableWrapper recordWrapper = wrapper;

        final XdStorageObjectIdField idField = index.getChildIdField(cl);
        final Map<String, XdStorageObjectField> accessors = index.getChildFieldAccesors(cl);
        for (final Object object : arr) {
            final Object childObject = resolveChildReference(object, cl, transaction);
            final Object objectId = idField.get(childObject);
            if(objectId == null) {
                confermer.registerObjectWithoutIdentifier(childObject);

                if(recordWrapper == null) {
                    recordWrapper = createRecordWrapper(rootObject, transaction, record, rootObjectIdField, confermer);
                }

                createChildWrapper(childFieldName, record, confermer, transaction, childObject, cl, rootObject,
                        rootObjectIdField, accessors);
            } else {
                setChildInformation(childFieldName, record, childObject, cl, accessors, objectId);
            }
        }

        return recordWrapper;
    }

    private IXdStorageIdObservableWrapper addObjectPropertiesToIndex(final String childFieldName, final
            XdStorageSearchIndex index,
                                                                     final XdStorageSearchIndexRecord record, final
                                                                Class<?> cl, final Object object,
                                                                     final IXdStorageIdObservableWrapper wrapper, final
                                                                XdStorageSearchIndexRecordConfermer confermer,
                                                                     final Object rootObject, final
                                                                XdStorageObjectIdField rootObjectIdField,
                                                                     final XdStorageTransaction transaction) throws
                                                                XdStorageException {
        IXdStorageIdObservableWrapper recordWrapper = wrapper;

        final Object childObject = resolveChildReference(object, cl, transaction);

        final XdStorageObjectIdField idField = index.getChildIdField(cl);
        final Object objectId = idField.get(childObject);

        final Map<String, XdStorageObjectField> accessors = index.getChildFieldAccesors(cl);
        if(objectId == null) {
            confermer.registerObjectWithoutIdentifier(childObject);

            if(recordWrapper == null) {
                recordWrapper = createRecordWrapper(rootObject, transaction, record, rootObjectIdField, confermer);
            }

            createChildWrapper(childFieldName, record, confermer, transaction, childObject, cl, rootObject,
                    rootObjectIdField, accessors);
        } else {
            setChildInformation(childFieldName, record, childObject, cl, accessors, objectId);
        }

        return recordWrapper;
    }

    private Object getResourceId(final Object objectId, final Object object, final XdStorageObjectIdField idField,
                                 final XdStorageTransaction transaction) throws XdStorageException {

        final Class<?> cl = object.getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStoragePolicy policy = clInfo.getPolicy();

        // КАНОНИЧЕСКОЕ ИСПРАВЛЕНИЕ (покрыто интеграционными тестами): ресурс id-индекса существует
        // ТОЛЬКО для StoreAsClassObjects. Для StoreAsSingleObject lockIndexResource возвращает null
        // (NPE при сохранении любого индексируемого одиночного объекта); сам resourceId при политике
        // одиночного объекта не используется - чтение идет через lockObjectResource(clInfo, objectId).
        Object resourceId = null;
        if (policy == XdStoragePolicy.StoreAsClassObjects) {
            final IXdStorageIndexDaoResource resource = services.getResourcesManager().lockIndexResource(clInfo,
                    transaction);
            resourceId = resource.getObjectResourceId(objectId, transaction);
        }
        return resourceId;
    }

    private void createChildWrapper(final String childFieldName, final XdStorageSearchIndexRecord record,
                                    final XdStorageSearchIndexRecordConfermer confermer, final XdStorageTransaction
                                            transaction,
                                    final Object object, final Class<?> cl, final Object rootObject, final
                                            XdStorageObjectIdField rootObjectIdField,
                                    final Map<String, XdStorageObjectField> accessors) {
        final IXdStorageIdObservableWrapper objectWrapper = XdStorageObserverService.getObservableWrapper(object);
        objectWrapper.addObserver(new XdStorageAbstractIdObserver() {
            @Override
            public void onNewIdIsSet(final IXdStorageIdObservableWrapper wrapper, final Object id) {
                confermer.unregisterObjectWithoutIdentifier(XdStorageObjectUtils.getWrappedObjectOrSameObject(wrapper));

                setChildInformation(childFieldName, record, object, cl, accessors, id);

                if(confermer.noObjectsWithoutIdentifier()) {
                    final XdStorageSearchIndexRecord wrappedRecord = (XdStorageSearchIndexRecord)
                            XdStorageObserverService.getObservableWrapper(record);
                    try {
                        final Object objectId = confermer.getIdForRootObject() != null ? confermer.getIdForRootObject()
                                : wrappedRecord.getId();
                        setIdentifyableInformation(wrappedRecord, objectId, rootObject, rootObjectIdField, transaction);
                    } catch (final XdStorageException e) {
                        throw new XdStorageRuntimeException(e);
                    }
                }
            }
        });
    }

    private void setChildInformation(final String childFieldName, final XdStorageSearchIndexRecord record,
                                     final Object object, final Class<?> cl, final Map<String, XdStorageObjectField>
                                             accessors,
                                     final Object objectId) {
        record.addChildIdIfNotExists(childFieldName, cl, objectId);

        for (final Map.Entry<String, XdStorageObjectField> accessor : accessors.entrySet()) {
            record.addChildFieldValue(childFieldName, cl, objectId, accessor.getKey(), accessor.getValue().get(object));
        }
    }

    /**
     * 31 IDXCONC: the tree-lookup outcome for the query paths — the serving tree, or
     * the DEFERRED-SCAN signal (the mount answered «I will not maintain this tree»).
     * When {@code deferredScan} is set the {@code tree} is null and the caller serves
     * the query by the class scan (or refuses loudly for the plans the scan cannot
     * carry); it must not touch any index tree.
     */
    static final class ServingTree {
        final XdStorageBTree tree;
        final boolean deferredScan;

        ServingTree(final XdStorageBTree tree, final boolean deferredScan) {
            this.tree = tree;
            this.deferredScan = deferredScan;
        }
    }

    /**
     * 31 IDXCONC: the mount-aware tree lookup. On the WRITER (the default) this is
     * the SEARCHREBUILD 62 load-tree-serving-rebuild unchanged. On the MOUNT the
     * maintenance needs (the flagged misordered tree, the torn-tree IO family) do
     * NOT route into the physical rebuild — the rebuild deletes/rewrites tree files
     * beside the live writer (the trees are OUTSIDE the atomic-write family) — and
     * the DEFERRED-SCAN signal is returned instead, with the honest plan naming in
     * the log. The broken DATA is not ours to defer: on the mount the scan (or the
     * writer path) hits it and refuses loudly as before.
     */
    private ServingTree loadTreeServingOnMount(final XdStorageBTreeId treeId, final XdStorageClassInfo clInfo,
                                               final String indexName, final IXdStorage storage,
                                               final IXdStorageTransaction transaction) throws XdStorageException {
        if (!readOnlyMount) {
            return new ServingTree(loadTreeServingRebuild(treeId, clInfo, indexName, storage, transaction), false);
        }
        try {
            final XdStorageBTree tree = storage.load(XdStorageBTree.class, treeId, transaction);
            detectMisorderedEnumTreeOnce(tree, clInfo, indexName, storage, transaction);
            if (misorderedIndexes.remove(clInfo.getClazz().getName() + "#" + indexName) != null) {
                log.warn("search index '{}' of {}: the tree order disagrees with the serving comparator — the "
                        + "MOUNT serves the query by the DEFERRED SCAN (31 IDXCONC); the rebuild-from-data heal "
                        + "belongs to the writer at its next open", indexName, clInfo.getClazz().getName());
                return new ServingTree(null, true);
            }
            return new ServingTree(tree, false);
        } catch (final XdStorageException torn) {
            if (!isStorageIoTornFamily(torn)) {
                throw torn;
            }
            log.warn("search index '{}' of {}: the tree resource is torn — the MOUNT serves the query by the "
                    + "DEFERRED SCAN (31 IDXCONC); no rebuild writes beside the writer, the heal belongs to "
                    + "the writer at its next open", indexName, clInfo.getClazz().getName());
            return new ServingTree(null, true);
        }
    }

    /**
     * SEARCHREBUILD (docs/tasks/2.2.0/62): the tree load with the torn-base recovery.
     * The BTree entities are StoreAsSingleObject — their id IS the header file's
     * spelling — and a torn header refuses the record-level load (the storage-IO
     * family: TRUNCATED / no EOF sentinel). On that family this helper REBUILDS the
     * torn pair from the data fragments (walk-first: the destroyed data side refuses
     * loudly with the trees untouched; the pair rule: either tree torn = both reset)
     * and retries the load, which now serves the fresh rebuilt tree. The non-IO
     * families (the five-typed upgrade state — the CCE family) are NOT ours: rethrown.
     */
    private XdStorageBTree loadTreeServingRebuild(final XdStorageBTreeId treeId, final XdStorageClassInfo clInfo,
                                                  final String indexName, final IXdStorage storage,
                                                  final IXdStorageTransaction transaction) throws
            XdStorageException {
        try {
            final XdStorageBTree tree = storage.load(XdStorageBTree.class, treeId, transaction);
            detectMisorderedEnumTreeOnce(tree, clInfo, indexName, storage, transaction);
            // TME10 (docs/tasks/2.3.0/08): the flagged misordered enum tree routes into the
            // SAME rebuild-from-data machinery the torn family uses — the old folder heals
            // in place at the first find, ids and timestamps intact. The fresh tree is
            // built by the public insert path under the CURRENT comparator (the
            // name-string order for the enum keys), so it re-serves correctly.
            if (misorderedIndexes.remove(clInfo.getClazz().getName() + "#" + indexName) != null) {
                log.warn("search index '{}' of {}: routing the misordered tree into the rebuild-from-data "
                        + "(docs/tasks/2.2.0/62 machinery) — the index heals in place, the record ids and "
                        + "timestamps are untouched", indexName, clInfo.getClazz().getName());
                rebuildTornTreePair(clInfo.getClazz(), indexName);
                // The reload MUST NOT run under the caller's transaction: the tree's
                // reference wrapper is memoized PER (transaction, class, id) — the caller's
                // tx memoized the OLD tree at the load above, and a same-tx reload hands
                // back that stale wrapper (the first find would answer the pre-rebuild
                // counts). A fresh internal read tx resolves the FRESH canonical; the
                // rollback discards only the read-tx's own memoization — the canonical
                // tree stays.
                final io.github.xdstorage.transaction.IXdStorageTransactionManager txManager =
                        services.getTransactionsManager();
                final io.github.xdstorage.transaction.XdStorageTransaction internalRead =
                        (io.github.xdstorage.transaction.XdStorageTransaction) txManager.beginTransaction(60_000L);
                try {
                    return storage.load(XdStorageBTree.class, treeId, internalRead);
                } finally {
                    txManager.rollbackTransaction(internalRead);
                }
            }
            return tree;
        } catch (final XdStorageException torn) {
            if (!isStorageIoTornFamily(torn)) {
                throw torn;
            }
            // IDXTORN 32: the torn-family routing is now PINNED (the synthetic torn
            // header + the torn node file — XdStorageTornTreeRecoveryTest: the query
            // serves after the in-place heal, the records intact) and named in the log.
            log.warn("search index '{}' of {}: the tree resource is torn — routing into the rebuild-from-data "
                            + "(docs/tasks/2.2.0/62 machinery; IDXTORN 32): the walk-first gate verifies the "
                            + "data side before the reset, the record ids and timestamps are untouched",
                    indexName, clInfo.getClazz().getName());
            rebuildTornTreePair(clInfo.getClazz(), indexName);
            return storage.load(XdStorageBTree.class, treeId, transaction);
        }
    }

    /**
     * TME10 (docs/tasks/2.3.0/08): the MISORDER DETECTOR — once per session per enum
     * index. The engine's open is lazy (the classes are the caller's classpath — they
     * cannot be enumerated before the first touch), so the open-time walk lives at the
     * FIRST load of the index's search tree: the leaf chain (readRange — the same order
     * the scans and the ranges serve) is checked against the SERVING comparator (the
     * name-string order for the enum keys — the TME9 contract). The phase-1 probe
     * (TmeGoldenTreeWalkProbeTest) measured that a pre-TME9 layout betrays itself INSIDE
     * every leaf (the OPEN-rows laid before the DONE-rows against the alphabet), so the
     * walk needs no inter-node pointers.
     *
     * <p>Non-blocking by design: a violation logs a WARNING and flags the tree for the
     * rebuild routing; the folder opens, reads and (via the IN/union paths that scan)
     * serves while flagged. The rebuilt tree is laid by the current comparator and
     * re-checks clean.</p>
     */
    private void detectMisorderedEnumTreeOnce(final XdStorageBTree tree, final XdStorageClassInfo clInfo,
                                              final String indexName, final IXdStorage storage,
                                              final IXdStorageTransaction transaction) {
        if (tree == null) {
            return;
        }
        final String flagKey = clInfo.getClazz().getName() + "#" + indexName;
        if (misorderChecked.putIfAbsent(flagKey, Boolean.TRUE) != null) {
            return;
        }
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);
        if (index == null || index.getPrimaryField() == null
                || !index.getPrimaryField().field.getType().isEnum()) {
            return;
        }
        try {
            final List<Object> values = new ArrayList<>();
            tree.readRange(null, true, null, true, storage, transaction, (key, value) ->
                    values.add(((io.github.xdstorage.search.key.XdStorageSearchIndexKey) key).getValue()));
            int violations = 0;
            for (int i = 1; i < values.size(); ++i) {
                if (String.valueOf(values.get(i - 1)).compareTo(String.valueOf(values.get(i))) > 0) {
                    ++violations;
                }
            }
            if (violations > 0) {
                misorderedIndexes.put(flagKey, Boolean.TRUE);
                log.warn("search index '{}' of {}: the tree is laid out in an order that disagrees with its "
                        + "serving comparator ({} violations in the leaf-chain walk) — an enum index "
                        + "written by a pre-TME9 engine; the single-value searches route wrongly and "
                        + "the records of the unreachable keys are write-locked until the index is "
                        + "rebuilt. The FIRST find through this index rebuilds it from the records "
                        + "(ids/timestamps intact) — or re-populate the folder (docs/tasks/2.3.0/08)",
                        indexName, clInfo.getClazz().getName(), violations);
            }
        } catch (final Exception walkFailure) {
            // the detector never blocks: a walk failure leaves the tree unflagged and the
            // storage serving exactly as before the check
            log.debug("the misorder walk of {}#{} failed (non-blocking): {}", indexName,
                    clInfo.getClazz().getName(), String.valueOf(walkFailure));
        }
    }

    /**
     * TME10 (docs/tasks/2.3.0/08): whether this session detected the index's search tree
     * as laid out against its serving comparator (the misorder flag — the inspect and
     * the diagnostics read it; the routing consumes and clears it).
     *
     * @param cl        the entity class whose enum index is asked about
     * @param indexName the search index name
     * @return {@code true} when this session's walk flagged the tree as misordered
     */
    public boolean isMisorderedEnumTree(final Class<?> cl, final String indexName) {
        return misorderedIndexes.containsKey(cl.getName() + "#" + indexName);
    }

    /** SEARCHREBUILD 62: the storage-IO torn family marker walk (TRUNCATED / no EOF sentinel). */
    static boolean isStorageIoTornFamily(final Throwable failure) {
        for (Throwable c = failure; c != null; c = c.getCause()) {
            final String message = String.valueOf(c.getMessage());
            if (message.contains("TRUNCATED") || message.contains("no EOF sentinel")) {
                return true;
            }
        }
        return false;
    }

    /**
     * SEARCHREBUILD 62: THE PAIR REBUILD-FROM-DATA (walk-first; the pair rule; the
     * internal transaction — the caller's tx may roll back, the rebuild must not).
     * The class-cache records of the torn class were never loaded in this session
     * (the record-level read IS the refusal), so the fresh same-id saves take the
     * clean insert path — the insert-purity veto never fires: no record exists to
     * veto. The old node files of the torn trees become unreferenced litter (the
     * documented cost).
     */
    void rebuildTornTreePair(final Class<?> cl, final String indexName) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(cl, indexName);
        final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(cl, "key_" + indexName);
        // THE RECOVERY = THE WALL LADDER IN REVERSE. THE ORDER IS THE CONTRACT:
        // (1) WALK-FIRST — the data fragments are read through the engine's own
        // data-resource machinery (the 55 walk) in a read-only internal transaction;
        // a destroyed data side refuses HERE, loudly, with the torn trees untouched
        // (nothing recoverable = no reset). (2) THE TORN HEADER FILES are deleted
        // (the file-level reset — the record-level reads then see the missing files,
        // which is the clean state). (3) THE CACHE EVICTIONS: the per-id header
        // resources (their dead in-memory states die) and the REFERENCES records (the
        // reference insert would veto on them — the ARM-3 stack: the creator =
        // insertReference). (4) THE FRESH SAVES + THE RE-INSERTS commit in an internal
        // transaction (the caller's find tx may roll back; the rebuild survives it).
        // The entity-level deletes are NOT used at all: they would read the torn
        // files and their tombstones would block the fresh same-id saves (the ARM-1
        // finding). The old node files = the documented litter.
        final io.github.xdstorage.transaction.IXdStorageTransactionManager txManager =
                services.getTransactionsManager();
        final int filling = clInfo.getIndexes().get(indexName).getIndexFillingValue();
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);

        // ── 1. WALK-FIRST (the read-only internal tx; the loud gate)
        final List<Object> records = new ArrayList<>();
        final Map<Object, String> tails = new HashMap<>();
        io.github.xdstorage.transaction.XdStorageTransaction walk =
                (io.github.xdstorage.transaction.XdStorageTransaction) txManager.beginTransaction(60_000L);
        try {
            final io.github.xdstorage.resource.IXdStorageResourceNamingService naming = services.getNamingService();
            final String dataClassJournalDir = String.valueOf(naming.toFileName(
                    naming.getDataClassJournalDir(clInfo.getClazz()), clInfo.getClazz()));
            final File dataClassDir = new File(dataClassJournalDir).getParentFile();
            if (dataClassDir != null && dataClassDir.isDirectory()) {
                final File[] fragments = dataClassDir.listFiles((dir, name) -> name.endsWith(".yaml"));
                if (fragments != null) {
                    java.util.Arrays.sort(fragments);
                    final java.nio.file.Path anchor = java.nio.file.Paths.get(naming.getStorageAnchor());
                    for (final File fragment : fragments) {
                        final String tail = anchor.relativize(fragment.toPath().toAbsolutePath()).toString()
                                .replace(File.separatorChar, '/');
                        final io.github.xdstorage.resource.IXdStorageDaoResource data =
                                services.getResourcesManager().lockResource(tail, clInfo, walk);
                        for (final Object record : data.read(walk)) {
                            records.add(record);
                            // the fragment's tail = the record's resourceId (the
                            // StoreAsClassObjects fetch path reads it from the index record)
                            final Object rawId = clInfo.getIdField().get(record);
                            if (rawId != null) {
                                final Object restored = io.github.xdstorage.utils.XdStorageKeyTypeRestore.restore(
                                        rawId, clInfo.getIdField().field.getType());
                                tails.put(restored, tail);
                            }
                        }
                    }
                }
            }
            txManager.commitTransaction(walk);
        } catch (final Exception walkFailure) {
            try {
                txManager.rollbackTransaction(walk);
            } catch (final Exception ignored) {
                // the loud failure below carries the real cause
            }
            throw new XdStorageException("invalid state of database: search index '" + indexName + "' of "
                    + cl.getName() + " cannot rebuild from the data fragments — the data side does not serve"
                    + " (nothing recoverable)", walkFailure);
        }

        // ── 2. THE TORN HEADER FILES DELETED (the record-level reads now see the clean state)
        try {
            Files.deleteIfExists(treeHeaderFile(searchBTreeId));
            Files.deleteIfExists(treeHeaderFile(keyBTreeId));
        } catch (final IOException deleteFailure) {
            throw new XdStorageException("invalid state of database: search index '" + indexName + "' of "
                    + cl.getName() + " cannot reset the torn tree headers for the rebuild", deleteFailure);
        }

        // ── 3+4. THE EVICTIONS + THE FRESH SAVES + THE RE-INSERTS (the internal tx)
        io.github.xdstorage.transaction.XdStorageTransaction internal =
                (io.github.xdstorage.transaction.XdStorageTransaction) txManager.beginTransaction(60_000L);
        try {
            services.getResourcesManager().evictBTreeHeaderResourcesForRebuild(
                    java.util.Arrays.asList(searchBTreeId, keyBTreeId));
            // the references = the BTREE CLASS's id-index (the BTree entities are the
            // stored ones — their references file), NOT the entity class's
            services.getResourcesManager().evictReferencesForRebuild(
                    io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(XdStorageBTree.class),
                    java.util.Arrays.asList(searchBTreeId, keyBTreeId), internal);
            // SEARCHREBUILD 62: the references prepare (above) adopts the reference
            // wrappers as canonicals — the id_index tree's canonical = a lazy wrapper
            // whose find answers empty (the poisoned entry). Drop it: the next load
            // re-parses the REAL id_index tree file.
            services.getCanonicalInstances().unregister(XdStorageBTree.class,
                    new XdStorageBTreeId(cl, "id_index"));
            final IXdStorage storage = services.getStorage();
            final XdStorageBTree freshSearch = new XdStorageBTree(searchBTreeId, false, filling);
            services.getCanonicalInstances().register(XdStorageBTree.class, searchBTreeId, freshSearch);
            storage.save(freshSearch, internal);
            final XdStorageBTree freshKey = new XdStorageBTree(keyBTreeId, false, filling);
            services.getCanonicalInstances().register(XdStorageBTree.class, keyBTreeId, freshKey);
            storage.save(freshKey, internal);

            final io.github.xdstorage.search.IXdStorageSearchIndexDaoResource indexResource =
                    services.getResourcesManager().lockSearchIndexResource(clInfo, indexName, internal);
            int rebuilt = 0;
            for (final Object record : records) {
                // BUG-C/E: the walk's raw-parsed entities carry the raw id-field values
                // (the YAML round-trip: the Long ids come back as Strings) — restore the
                // id to the entity's id-field type BEFORE the re-insert, otherwise the
                // rebuilt trees hold the mis-typed ids and the find's record fetch
                // misses (the null-resourceId NPE downstream).
                final Object entityId = clInfo.getIdField().get(record);
                final Object restoredId = io.github.xdstorage.utils.XdStorageKeyTypeRestore.restore(
                        entityId, clInfo.getIdField().field.getType());
                if (restoredId != entityId) {
                    clInfo.getIdField().set(record, restoredId);
                }
                final XdStorageSearchIndexRecord indexRecord =
                        buildIndexRecord(index, record, internal);
                // StoreAsClassObjects: the fetch reads the record's own resourceId tail —
                // set it from the walk (the fresh in-memory object has no file history)
                final String tail = tails.get(restoredId);
                if (tail != null) {
                    indexRecord.setResourceId(tail);
                }
                indexResource.insert(indexRecord, internal);
                rebuilt++;
            }
            txManager.commitTransaction(internal);
            log.warn("search index '{}' of {}: the torn tree pair REBUILT from the data fragments: {} record{} "
                            + "re-indexed; the old tree node files are unreferenced litter",
                    indexName, cl.getName(), rebuilt, rebuilt == 1 ? "" : "s");
        } catch (final Exception rebuildFailure) {
            try {
                txManager.rollbackTransaction(internal);
            } catch (final Exception ignored) {
                // the loud failure below carries the real cause
            }
            throw new XdStorageException("invalid state of database: search index '" + indexName + "' of "
                    + cl.getName() + " rebuild from the data fragments failed (the pair reset; the next find "
                    + "retries)", rebuildFailure);
        }
    }

    private java.nio.file.Path treeHeaderFile(final XdStorageBTreeId id) {
        return java.nio.file.Paths.get(services.getNamingService().getStorageAnchor(),
                "indexes", "XdStorageBTree", "XdStorageBTree-" + id + ".yaml");
    }

    @Override
    public void insert(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        if (object == null) return;

        final Class<?> cl = object.getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);

        // ВНИМАНИЕ (исправление GraphPhantom/R-23): прежний skip "id уже установлен -> индекс
        // построен" был НЕВЕРЕН для DATABASE_GENERATOR: фасад присваивает ид в индексном ресурсе
        // ДО вызова search-insert, поэтому первичное индексирование пропускалось НАВСЕГДА,
        // а последующий update падал на отсутствующем key-дереве. Идемпотентность повторных
        // save() обеспечивает SearchIndexResource.insert (проверка обратной записи).
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();
        // APPASKS A-4 (docs/tasks/2.3.0/12): the unique-index veto BEFORE the index
        // maintenance lands — the staged seek sees both the committed and the
        // same-transaction holders (the read-your-own-writes seek).
        vetoUniqueConflicts(clInfo, object, transaction, false);
        insert(cl, indexes, object, transaction);
    }

    private void insert(final Class<?> cl, final Map<String, XdStorageSearchIndex> indexes, final Object object,
                        final XdStorageTransaction transaction) throws XdStorageException
                                {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        for (XdStorageSearchIndex index : indexes.values()) {
            final IXdStorageSearchIndexDaoResource searchIndexResource = services.getResourcesManager()
                    .lockSearchIndexResource(clInfo, index.getName(), transaction);
            searchIndexResource.insert(buildIndexRecord(index, object, transaction), transaction);
        }
    }

    @Override
    public void insert(final Collection<?> objects, final XdStorageTransaction transaction) throws XdStorageException {

        if (objects == null || objects.isEmpty()) return;

        final Class<?> cl = objects.iterator().next().getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();

        // Синтаксически точный пакетный защитный барьер для коллекций планет
        final XdStorageObjectIdField idField = clInfo.getIdField();

        for (final Object object : objects) {
            if (object == null) continue;

            if (idField != null) {
                final Object objectId = idField.get(object);
                // Если планета уже была проиндексирована при сохранении вселенной - пропускаем избыточный накат
                if (objectId != null) {
                    continue;
                }
            }

            insert(cl, indexes, object, transaction);
        }
    }

    /**
     * APPASKS A-6 (docs/tasks/2.3.0/12; the design = 32's appendix): the one-shot
     * index build for a DEFERRED batch. The records are already data-persisted in
     * the caller's transaction (the ids assigned by the facade's insert). Two
     * phases: (1) the UNIQUE pre-checks — the seek veto per record against the
     * tree (the committed + the staged holders) AND the in-batch value dedup (the
     * batch's earlier records are not indexed yet — the in-memory set catches the
     * intra-batch duplicates); a conflict refuses the WHOLE batch (the recorded
     * granularity loss of the deferred mode). (2) the batch inserts with the
     * per-index resource lock HOISTED out of the loop — the measured 13× gap to
     * the per-record maintenance (the rebuild's bulk-insert shape).
     */
    @Override
    public void insertDeferredBatch(final Collection<?> objects, final XdStorageTransaction transaction)
            throws XdStorageException {
        if (objects == null || objects.isEmpty()) {
            return;
        }
        final Class<?> cl = objects.iterator().next().getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();

        // ── 1. the unique pre-checks (the whole-batch veto contract)
        for (final XdStorageSearchIndex index : indexes.values()) {
            if (!index.isUnique() || index.getPrimaryField() == null) {
                continue;
            }
            final java.util.Set<String> seen = new java.util.HashSet<>();
            for (final Object object : objects) {
                if (object == null) {
                    continue;
                }
                final Object value = index.getPrimaryField().get(object);
                if (value == null) {
                    continue; // the null keys are not indexed — the multiples allowed
                }
                if (!seen.add(String.valueOf(value))) {
                    throw new XdStorageException("the unique index '" + index.getName() + "' of "
                            + clInfo.getClazz().getName() + " already holds '" + value
                            + "' within the deferred batch — the whole batch vetoes (the deferred "
                            + "mode checks uniqueness per batch, not per record)");
                }
                vetoUniqueConflicts(clInfo, object, transaction, false);
            }
        }

        // ── 2. the hoisted-lock batch inserts (the rebuild's bulk shape)
        for (final XdStorageSearchIndex index : indexes.values()) {
            final IXdStorageSearchIndexDaoResource searchIndexResource = services.getResourcesManager()
                    .lockSearchIndexResource(clInfo, index.getName(), transaction);
            for (final Object object : objects) {
                if (object == null) {
                    continue;
                }
                searchIndexResource.insert(buildIndexRecord(index, object, transaction), transaction);
            }
        }
    }

    @Override
    public void update(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final Class<?> cl = object.getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        // APPASKS A-4: the unique-index veto — the own-id update is exempt (the found
        // record's id equals the updated object's id), the foreign holder vetoes.
        vetoUniqueConflicts(clInfo, object, transaction, true);
        updateOwnIndexes(clInfo, object, transaction);
        updateParentJoinRecords(clInfo, object, transaction);
    }

    /**
     * APPASKS A-4 (docs/tasks/2.3.0/12): the UNIQUE-INDEX VETO. For every declared
     * {@code unique = true} index, the FIRST field's value (the seek key) is sought in
     * the index tree; a holder with a foreign id refuses with the named checked
     * exception (the CRUD contract). The update exempts its own record (the found
     * id equals the updated object's id — the same-record rebuild is legal). The
     * null key is not indexed, so it never conflicts (the multiples allowed). The
     * seek runs in the CALLER's transaction: the committed holders and the staged
     * same-tx saves are both visible (the read-your-own-writes seek), and the index
     * resource's write lock serializes the parallel savers — the post-commit holder
     * is visible to the next save's seek.
     *
     * @param clInfo   the entity's class metadata
     * @param object   the entity being saved/updated
     * @param transaction the caller's transaction
     * @param isUpdate {@code true} for the update path (the own-id exemption)
     * @throws XdStorageException naming the unique index, the value and the holder id
     */
    private void vetoUniqueConflicts(final XdStorageClassInfo clInfo, final Object object,
                                     final XdStorageTransaction transaction, final boolean isUpdate)
            throws XdStorageException {
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();
        if (indexes.isEmpty()) {
            return;
        }
        final IXdStorage storage = services.getStorage();
        for (final XdStorageSearchIndex index : indexes.values()) {
            if (!index.isUnique() || index.getPrimaryField() == null) {
                continue;
            }
            final Object value = index.getPrimaryField().get(object);
            if (value == null) {
                continue; // the null key is not indexed — the multiples are allowed
            }
            final XdStorageBTreeId treeId = new XdStorageBTreeId(clInfo.getClazz(), index.getName());
            final XdStorageBTree tree = loadTreeServingRebuild(treeId, clInfo, index.getName(), storage,
                    transaction);
            if (tree == null) {
                continue; // no tree = no indexed records = nothing to conflict with
            }
            restoreSearchKeyTypesIfNeeded(tree, clInfo, index, storage, transaction);
            final XdStorageSearchIndexKey key = new XdStorageSearchIndexKey(value, null,
                    XdStorageSearchIndexOperationType.Search);
            final List<Object> records = tree.find(key, storage, transaction);
            final Object ownId = clInfo.getIdField() == null ? null : clInfo.getIdField().get(object);
            for (final Object rec : records) {
                final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
                final boolean ownRecord = isUpdate && ownId != null
                        && String.valueOf(ownId).equals(String.valueOf(record.getId()));
                if (!ownRecord) {
                    throw new XdStorageException("the unique index '" + index.getName() + "' of "
                            + clInfo.getClazz().getName() + " already holds '" + value + "' (record "
                            + record.getId() + ") — the unique=true veto refuses the duplicate write"
                            + (isUpdate ? " (the own-id update is exempt)" : ""));
                }
            }
        }
    }

    /**
     * Rebuilds the object's own index records (one per declared index) from its current
     * state. The shared body of the update entry point and the parent refresh below —
     * deliberately WITHOUT the parent propagation: the refreshed parent's own rebuild must
     * not re-enter the propagation (the flattened copy is one level deep, so a
     * grandchild's change can never be visible in a grandparent's record anyway).
     */
    private void updateOwnIndexes(final XdStorageClassInfo clInfo, final Object object,
                                  final XdStorageTransaction transaction) throws XdStorageException {

        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();

        for (XdStorageSearchIndex index : indexes.values()) {
            final IXdStorageSearchIndexDaoResource searchIndexResource = services.getResourcesManager()
                    .lockSearchIndexResource(clInfo, index.getName(), transaction);
            searchIndexResource.update(buildIndexRecord(index, object, transaction), transaction);
        }
    }

    /**
     * CHILDPROP 77 (docs/tasks/2.2.0/77): the child-alone update propagates to the parents'
     * flattened join copies. An independent child (@code @XdStorageParentObject) updates its
     * own index above — nothing mapped "this child id is embedded in THOSE parent records",
     * so the parents kept answering the old value and never answered the new one. The
     * carrier is the FK relation tree that already exists for the declared relation
     * (child id {@code ->} parent id, maintained by the FK engine's pair registration): the
     * child's reverse read resolves the referencing parents, and every referenced parent
     * gets its own index records rebuilt from a FRESH read in this transaction — the
     * AutoSave collection materializes as the children's id-reference stubs and
     * {@link #resolveChildReference} restores their real (staged) state into the copy.
     *
     * <p>Scoped deliberately: one level (the copy is flat), the reverse-tree lookup only
     * (never a scan — the parents of THIS child), a no-op without the FK-declared relation
     * (the canonical pair-bearing resource is spelled with the parent's AutoSave field —
     * the FNKEY 42 ownership), and silent for classes without a parent field.
     */
    private void updateParentJoinRecords(final XdStorageClassInfo childClInfo, final Object childObject,
                                         final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageObjectIdField childIdField = childClInfo.getIdField();
        if (childIdField == null) {
            return;
        }
        final Object childObjectId = childIdField.get(childObject);
        if (childObjectId == null) {
            return;
        }
        final IXdStorageForeignKeyEngine foreignKeyEngine = services.getForeignKeyEngine();
        if (foreignKeyEngine == null) {
            return;
        }

        for (final XdStorageObjectField parentField : childClInfo.getFields().values()) {
            if (!parentField.isParent()) {
                continue;
            }
            final Class<?> parentClass = parentField.getFieldInfo().getValueClass();
            if (parentClass == null) {
                continue;
            }
            final XdStorageClassInfo parentClInfo = XdStorageObjectUtils.getClassInfo(parentClass);
            if (parentClInfo.getIndexes().isEmpty()) {
                continue;
            }

            // FNKEY 42: the canonical not-reverse relation belongs to the AutoSave side —
            // the pair-bearing FK resource is the one spelled with the parent's field name
            XdStorageObjectField parentAutoSaveField = null;
            for (final XdStorageAutoSaveFieldInfo autoSaveInfo : parentClInfo.getAutoSaveFields()) {
                final Class<?> autoSaveChildClass = autoSaveInfo.getAccessor().getFieldInfo().getValueClass();
                if (autoSaveChildClass == childClInfo.getClazz()) {
                    parentAutoSaveField = autoSaveInfo.getAccessor();
                    break;
                }
            }
            if (parentAutoSaveField == null) {
                continue;
            }

            final IXdStorageForeignKeyResource foreignKeyResource = foreignKeyEngine.getForeignKeyResourcesManager()
                    .lockForeignKeyResource(parentClInfo, childClInfo, parentAutoSaveField, transaction);
            final Collection<Object> parentIds = foreignKeyResource.readByChildObjectId(
                    (Comparable<?>) childObjectId, transaction);
            for (final Object parentId : parentIds) {
                // the fresh read serves the transaction's staged parent state; the AutoSave
                // collection materializes as reference stubs resolved by the rebuild below
                final Object parentObject = services.getStorage().load(parentClInfo.getClazz(), parentId,
                        transaction);
                if (parentObject == null) {
                    // the parent is deleted in this transaction — no record to refresh
                    continue;
                }
                updateOwnIndexes(parentClInfo, parentObject, transaction);
            }
        }
    }

    @Override
    public void delete(final Object reference, final XdStorageTransaction transaction) throws XdStorageException {

        final Class<?> cl = reference.getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();

        delete(cl, indexes, reference, transaction);
    }

    private void delete(final Class<?> cl, final Map<String, XdStorageSearchIndex> indexes, final Object reference,
                        final XdStorageTransaction transaction) throws XdStorageException
                                {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        log.debug("search-index delete for {} ({} index(es)) by tx {}", cl.getName(), indexes.size(), transaction
                .getTransactionId());
        for (XdStorageSearchIndex index : indexes.values()) {
            final IXdStorageSearchIndexDaoResource searchIndexResource = services.getResourcesManager()
                    .lockSearchIndexResource(clInfo, index.getName(), transaction);
            searchIndexResource.delete(buildIndexRecord(index, reference, transaction), transaction);
        }
    }

    @Override
    public void delete(final Collection<?> references, final XdStorageTransaction transaction) throws
            XdStorageException {
        final Class<?> cl = references.iterator().next().getClass();
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final Map<String, XdStorageSearchIndex> indexes = clInfo.getIndexes();

        for (final Object reference : references) {
            delete(cl, indexes, reference, transaction);
        }
    }

    @Override
    public <T> Collection<T> search(final Class<T> cl, final String indexName, final XdStorageSearchQuery query,
                                    final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);
        if (index == null) {
            throw new XdStorageException("required index '" + indexName + "' for class " + cl.getName() +
                    " doesn't exist");
        }
        validateChildCriterions(query, clInfo, index, indexName);

        final XdStoragePolicy policy = clInfo.getPolicy();

        final Map<Object, T> selection = new HashMap<>();

        final IXdStorage storage = services.getStorage();

        // APPASKS A-5 (docs/tasks/2.3.0/12): the null criteria drive the dedicated
        // routing — the index cannot see the null-keyed records (the write side skips
        // them), so IS NULL scans the class data honestly and IS NOT NULL over a
        // declared field walks the index.
        final List<XdStorageNullCriterion> nullCriteria = extractNullCriteria(query);
        if (!nullCriteria.isEmpty()) {
            validateNullCriteria(nullCriteria, clInfo);
            return searchByNullCriteria(cl, nullCriteria, clInfo, index, indexName, policy, storage, transaction);
        }

        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(clInfo.getClazz(), indexName);

        final ServingTree serving = loadTreeServingOnMount(searchBTreeId, clInfo, indexName, storage, transaction);
        if (serving.deferredScan) {
            // 31 IDXCONC: the mount + the maintenance-needing tree = the deferred scan
            // (or the honest refuse for the plans the scan cannot carry).
            return searchByDeferredScanOnMount(cl, query, clInfo, index, indexName, policy, storage, transaction);
        }
        final XdStorageBTree tree = serving.tree;
        if (tree == null) {
            // APPASKS A-2 (docs/tasks/2.3.0/12): the declared index without its serving
            // tree refuses loudly when the records exist (the silent empty was the
            // concealment); a fresh storage with no records answers honestly empty
            failIfDeclaredTreeMissing(clInfo, indexName);
        }
        if (tree != null) {
            restoreSearchKeyTypesIfNeeded(tree, clInfo, index, storage, transaction);
            // FP-1b: ORDER BY / LIMIT / OFFSET request the shaping-aware evaluation, which
            // preserves the order of the ordered walk in the returned list; the legacy path
            // keeps its exact behavior (unordered map values).
            if (query.hasShaping()) {
                return evaluateShapedQuery(query, transaction, clInfo, index, policy, storage, tree);
            }
            handleQuery(query, transaction, clInfo, index, policy, selection, storage, tree);
        }

        final List<T> result = new ArrayList<>(selection.size());
        result.addAll(selection.values());
        return result;
    }

    // =========================================================================
    // APPASKS A-5 (docs/tasks/2.3.0/12): the null-criterion routing. IS NULL = the
    // honest class scan (the null keys are not indexed — the index cannot see them);
    // IS NOT NULL over a DECLARED index field = the full index walk (every indexed
    // record carries a value); the undeclared-field directions = the honest scan.
    // =========================================================================

    /** Extracts the standalone null criteria; a mixed query (a null criterion beside
     * a primary or another criterion type) refuses loudly — the null scan is a
     * dedicated plan, not a filter stage. */
    private List<XdStorageNullCriterion> extractNullCriteria(final XdStorageSearchQuery query) {
        final List<XdStorageNullCriterion> nulls = new ArrayList<>();
        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
            if (pair.b instanceof XdStorageNullCriterion) {
                if (pair.a != null) {
                    throw new XdStorageRuntimeException("the null criterion drives the class scan — it cannot "
                            + "be combined with a primary index criterion in one query");
                }
                nulls.add((XdStorageNullCriterion) pair.b);
            } else if (!nulls.isEmpty() && pair.b != null) {
                throw new XdStorageRuntimeException("the null criterion drives the class scan — it cannot be "
                        + "combined with the other criteria in one query");
            }
        }
        return nulls;
    }

    /** The null-criterion field must exist in the model — the unknown name refuses
     * naming the class and the field (the mirror of the unknown-indexName refusal). */
    private void validateNullCriteria(final List<XdStorageNullCriterion> nullCriteria,
                                      final XdStorageClassInfo clInfo) throws XdStorageException {
        for (final XdStorageNullCriterion criterion : nullCriteria) {
            if (!clInfo.getFields().containsKey(criterion.getFieldName())) {
                throw new XdStorageException("the null criterion names an unknown field '"
                        + criterion.getFieldName() + "' of class " + clInfo.getClazz().getName()
                        + " — declare the field in the model or fix the name");
            }
        }
    }

    /** Whether the field answers from the index record (the primary key or a declared
     * secondary) — the IS NOT NULL walk serves exactly these. */
    private boolean isDeclaredIndexField(final XdStorageSearchIndex index, final String fieldName) {
        if (index.getPrimaryField() != null && fieldName.equals(index.getPrimaryField().getName())) {
            return true;
        }
        return index.getFieldAccesors().containsKey(fieldName);
    }

    /** The per-record null-criteria test over an index record (the walk branch). */
    private boolean nullCriteriaPassRecord(final List<XdStorageNullCriterion> nullCriteria,
                                           final XdStorageSearchIndex index,
                                           final XdStorageSearchIndexRecord record) {
        for (final XdStorageNullCriterion criterion : nullCriteria) {
            final Object value;
            if (index.getPrimaryField() != null
                    && index.getPrimaryField().getName().equals(criterion.getFieldName())) {
                value = record.getPrimaryIndexValue();
            } else {
                value = record.getFieldValue(criterion.getFieldName());
            }
            if (!criterion.passedValue(value)) {
                return false;
            }
        }
        return true;
    }

    /** A-5: the null-criteria search — the walk branch (every criterion inverted over
     * a declared field) or the honest class-data scan. The scan reads the class
     * fragments in the caller's transaction (the StoreAsClassObjects layout; the other
     * layouts refuse loudly — the fragment walk does not serve them). */
    @SuppressWarnings("unchecked")
    private <T> Collection<T> searchByNullCriteria(final Class<T> cl, final List<XdStorageNullCriterion> nullCriteria,
                                                   final XdStorageClassInfo clInfo, final XdStorageSearchIndex index,
                                                   final String indexName, final XdStoragePolicy policy,
                                                   final IXdStorage storage, final XdStorageTransaction transaction)
            throws XdStorageException {
        final Map<Object, T> selection = new HashMap<>();
        boolean walkServed = true;
        for (final XdStorageNullCriterion criterion : nullCriteria) {
            if (!criterion.isInverted() || !isDeclaredIndexField(index, criterion.getFieldName())) {
                walkServed = false;
            }
        }
        if (walkServed) {
            final ServingTree serving = loadTreeServingOnMount(new XdStorageBTreeId(clInfo.getClazz(), indexName),
                    clInfo, indexName, storage, transaction);
            if (serving.deferredScan) {
                // 31 IDXCONC: the mount + the maintenance-needing tree = the IS NOT NULL
                // walk degrades to the honest class scan over the entities.
                if (clInfo.getPolicy() != XdStoragePolicy.StoreAsClassObjects) {
                    throw new XdStorageException("the deferred null scan serves the "
                            + XdStoragePolicy.StoreAsClassObjects + " layout; the class "
                            + clInfo.getClazz().getName() + " uses " + clInfo.getPolicy()
                            + " — open the folder as the WRITER to heal the index");
                }
                final Map<Object, T> scanned = new HashMap<>();
                final IXdStorageIndexDaoResource classIndex = services.getResourcesManager()
                        .lockIndexResource(clInfo, transaction);
                for (final Object recordObject : classIndex.read(transaction)) {
                    boolean passes = true;
                    for (final XdStorageNullCriterion criterion : nullCriteria) {
                        final XdStorageObjectField field = clInfo.getFields().get(criterion.getFieldName());
                        final Object value = field == null ? null : field.get(recordObject);
                        if (!criterion.passedValue(value)) {
                            passes = false;
                            break;
                        }
                    }
                    if (passes) {
                        final Object id = clInfo.getIdField() == null ? null : clInfo.getIdField().get(recordObject);
                        scanned.put(id == null ? recordObject : id, (T) recordObject);
                    }
                }
                return new ArrayList<>(scanned.values());
            }
            final XdStorageBTree tree = serving.tree;
            if (tree != null) {
                restoreSearchKeyTypesIfNeeded(tree, clInfo, index, storage, transaction);
                tree.readRange(null, true, null, true, storage, transaction,
                        new IXdStorageBTreeViewer() {
                    @Override
                    public void look(final Comparable key, final Object rec) throws XdStorageException {
                        final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
                        if (nullCriteriaPassRecord(nullCriteria, index, record)) {
                            fetchIntoResult(policy, clInfo, selection, record, transaction);
                        }
                    }
                });
            }
            return new ArrayList<>(selection.values());
        }
        // the honest class scan — the CLASS-level index resource (the same read the
        // facade's full load serves: the fragments + the journal replay = the live
        // transaction state; a direct fragment-file walk would miss the un-checkpointed
        // deltas). The other storage layouts refuse loudly.
        if (clInfo.getPolicy() != XdStoragePolicy.StoreAsClassObjects) {
            throw new XdStorageException("the null scan serves the " + XdStoragePolicy.StoreAsClassObjects
                    + " layout; the class " + clInfo.getClazz().getName() + " uses " + clInfo.getPolicy()
                    + " — filter the nulls in the application");
        }
        final IXdStorageIndexDaoResource classIndex = services.getResourcesManager()
                .lockIndexResource(clInfo, transaction);
        for (final Object recordObject : classIndex.read(transaction)) {
            boolean passes = true;
            for (final XdStorageNullCriterion criterion : nullCriteria) {
                final XdStorageObjectField field = clInfo.getFields().get(criterion.getFieldName());
                final Object value = field == null ? null : field.get(recordObject);
                if (!criterion.passedValue(value)) {
                    passes = false;
                    break;
                }
            }
            if (passes) {
                final Object id = clInfo.getIdField() == null ? null : clInfo.getIdField().get(recordObject);
                selection.put(id == null ? recordObject : id, (T) recordObject);
            }
        }
        return new ArrayList<>(selection.values());
    }

    /**
     * 31 IDXCONC: THE DEFERRED SCAN on the read-only mount. The index tree needs
     * maintenance (torn / misordered) and the mount will not write beside the
     * writer — the query answers from the CLASS DATA (the A-5 recipe: the class
     * index resource = the fragments + the journal replay, the live transaction
     * state; the other storage layouts refuse loudly). SERVED: the criteria-less
     * query (every record) and the primary-EQUALS-only queries. EVERYTHING ELSE
     * (the ranges, the not-equals, the shaping, the child criteria) refuses loudly,
     * naming the deferred plan — the caller opens as the writer (the heal happens)
     * or re-plans. The broken DATA refuses right here: the scan walks the fragments.
     */
    @SuppressWarnings("unchecked")
    private <T> Collection<T> searchByDeferredScanOnMount(final Class<T> cl, final XdStorageSearchQuery query,
                                                          final XdStorageClassInfo clInfo,
                                                          final XdStorageSearchIndex index,
                                                          final String indexName, final XdStoragePolicy policy,
                                                          final IXdStorage storage,
                                                          final XdStorageTransaction transaction)
            throws XdStorageException {
        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
            if (pair.a == null || pair.a.getOperator() != IXdStorageCriterionOperator.EQUALS) {
                throw new XdStorageException("the read-only mount serves the DEFERRED SCAN (31 IDXCONC) for the "
                        + "primary-equality queries only; index '" + indexName + "' of " + clInfo.getClazz().getName()
                        + " needs maintenance (torn or misordered tree) and the query carries a criterion the scan "
                        + "cannot carry — open the folder as the WRITER to heal the index, then re-run");
            }
        }
        if (query.hasShaping()) {
            throw new XdStorageException("the read-only mount serves the DEFERRED SCAN (31 IDXCONC) without the "
                    + "shaping (ORDER BY / LIMIT / OFFSET); index '" + indexName + "' of "
                    + clInfo.getClazz().getName() + " needs maintenance — open the folder as the WRITER to heal "
                    + "the index, then re-run");
        }
        if (clInfo.getPolicy() != XdStoragePolicy.StoreAsClassObjects) {
            throw new XdStorageException("the deferred scan serves the " + XdStoragePolicy.StoreAsClassObjects
                    + " layout; the class " + clInfo.getClazz().getName() + " uses " + clInfo.getPolicy()
                    + " — open the folder as the WRITER to heal the index");
        }
        final XdStorageObjectField primaryField = index.getPrimaryField() == null
                ? null : clInfo.getFields().get(index.getPrimaryField().getName());
        final Map<Object, T> selection = new HashMap<>();
        final IXdStorageIndexDaoResource classIndex = services.getResourcesManager()
                .lockIndexResource(clInfo, transaction);
        for (final Object recordObject : classIndex.read(transaction)) {
            boolean passes = true;
            for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
                final Object value = primaryField == null ? null : primaryField.get(recordObject);
                if (!pair.a.getOperator().passed(value, pair.a.getValue())) {
                    passes = false;
                    break;
                }
            }
            if (passes) {
                final Object id = clInfo.getIdField() == null ? null : clInfo.getIdField().get(recordObject);
                selection.put(id == null ? recordObject : id, (T) recordObject);
            }
        }
        return new ArrayList<>(selection.values());
    }

    /**
     * CHILDGAPS 76 (docs/tasks/2.2.0/76): the loud child-criterion validation — the
     * mirror of the unknown-indexName refusal above. An unknown {@code childFieldName},
     * an undeclared child class or an undeclared child criterion field used to fall
     * through to the empty copy collection and answer the SILENT empty — the trap
     * class the annotation contract ("both names must exist") never enforced. All
     * three now refuse at the query entries, naming the offending part and the
     * declared shape. Runs before any tree access: the refusal is unconditional,
     * even on an empty index.
     */
    private void validateChildCriterions(final XdStorageSearchQuery query, final XdStorageClassInfo clInfo,
                                         final XdStorageSearchIndex index, final String indexName) throws
            XdStorageException {
        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
            if (!(pair.b instanceof XdStorageChildCriterion)) {
                continue;
            }
            final XdStorageChildCriterion child = (XdStorageChildCriterion) pair.b;
            final String clName = clInfo.getClazz().getName();

            boolean declaredChildFieldName = false;
            for (final List<XdStoragePair<String, XdStorageObjectField>> accessors : index.getChildAccessors()) {
                for (final XdStoragePair<String, XdStorageObjectField> accessor : accessors) {
                    if (accessor.a.equals(child.childFieldName)) {
                        declaredChildFieldName = true;
                    }
                }
            }
            if (!declaredChildFieldName) {
                throw new XdStorageException("child criterion names an undeclared child field '"
                        + child.childFieldName + "' on the search index '" + indexName + "' of class " + clName
                        + " — the join would answer the silent empty; declare it via "
                        + "@XdStorageObjectChildSearchIndex(childFieldName = ...) first");
            }

            final Map<String, XdStorageObjectField> childFields = index.getChildFieldAccesors(child.cl);
            if (childFields == null || childFields.isEmpty()) {
                throw new XdStorageException("child criterion names child class " + child.cl.getName()
                        + " that is not declared on the search index '" + indexName + "' of class " + clName
                        + " — the join would answer the silent empty; declare the class via "
                        + "@XdStorageObjectChildSearchIndex(childClassIndexName = ...) first");
            }

            if (!childFields.containsKey(child.fieldName)) {
                throw new XdStorageException("child criterion names an undeclared field '" + child.fieldName
                        + "' of the child class " + child.cl.getName() + " on the search index '" + indexName
                        + "' of class " + clName + " — the join would answer the silent empty; index the field "
                        + "via the child class's @XdStorageObjectSearchIndex(indexFieldNames = ...) first");
            }
        }
    }

    /**
     * FP-1b (docs/tasks/2.1.0/10): record-level count of the query's snapshot-visible matches.
     * Each counted record passes the same visibility read as a load(); the objects are read but
     * not retained. ORDER BY / LIMIT / OFFSET shaping is ignored (SQL COUNT semantics).
     */
    @Override
    public long count(final Class<?> cl, final String indexName, final XdStorageSearchQuery query,
                      final XdStorageTransaction transaction) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);
        if (index == null) {
            throw new XdStorageException("required index '" + indexName + "' for class " + cl.getName() +
                    " doesn't exist");
        }
        validateChildCriterions(query, clInfo, index, indexName);

        final XdStoragePolicy policy = clInfo.getPolicy();
        final IXdStorage storage = services.getStorage();
        // APPASKS A-5: the null criteria route before the tree work (the count shares
        // the scan/walk semantics of the load path — the honest class scan or the
        // full index walk).
        final List<XdStorageNullCriterion> nullCriteriaCount = extractNullCriteria(query);
        if (!nullCriteriaCount.isEmpty()) {
            validateNullCriteria(nullCriteriaCount, clInfo);
            return searchByNullCriteria(cl, nullCriteriaCount, clInfo, index, indexName, policy, storage,
                    transaction).size();
        }
        final ServingTree servingCount = loadTreeServingOnMount(new XdStorageBTreeId(clInfo.getClazz(), indexName),
                clInfo, indexName, storage, transaction);
        if (servingCount.deferredScan) {
            // 31 IDXCONC: the mount counts by the deferred scan (the refuses for the
            // plans the scan cannot carry come from the executor itself).
            return searchByDeferredScanOnMount(cl, query, clInfo, index, indexName, policy, storage,
                    transaction).size();
        }
        final XdStorageBTree tree = servingCount.tree;
        if (tree == null) {
            // APPASKS A-2: the declared index without its tree + the records alive = loud
            failIfDeclaredTreeMissing(clInfo, indexName);
            return 0L;
        }
        restoreSearchKeyTypesIfNeeded(tree, clInfo, index, storage, transaction);

        final AtomicLong matched = new AtomicLong();
        evaluateCriterions(query, transaction, clInfo, index, policy, storage, tree,
                deduppped(new MatchProcessor() {
                    @Override
                    public void match(final XdStorageSearchIndexRecord record) throws XdStorageException {
                        if (fetchVisible(policy, clInfo, record, transaction) != null) {
                            matched.incrementAndGet();
                        }
                    }
                }));
        return matched.get();
    }

    private <T> void handleQuery(final XdStorageSearchQuery query, final XdStorageTransaction transaction, final
            XdStorageClassInfo clInfo,
                                 final XdStorageSearchIndex index, final XdStoragePolicy policy, final Map<Object, T>
                                         result,
                                 final IXdStorage storage, final XdStorageBTree tree) throws XdStorageException {

        final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>> notEquals = Collections
                .synchronizedList(new ArrayList<>());
        final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>> ranges = Collections
                .synchronizedList(new ArrayList<>());

        final AtomicBoolean failed = new AtomicBoolean(false);
        final XdStorageException[] ex = new XdStorageException[] { null };

        query.getCriterions().stream().forEach(pair -> {
            if (failed.get()) {
                return;
            }

            if (pair.a != null && pair.a.getOperator() == IXdStorageCriterionOperator.EQUALS) {
                try {
                    handleEqualsPrimaryCriterion(transaction, clInfo, policy, result, storage, tree, pair.a, pair.b);
                } catch (final XdStorageException e) {
                    failed.set(true);
                    ex[0] = e;
}
            } else if (pair.a != null && isRangeOperator(pair.a.getOperator())) {
                // FP-1a: GT/GTE/LT/LTE/BETWEEN/IN — bounded ordered walk on the search tree
                ranges.add(pair);
            } else {
                notEquals.add(pair);
            }
        });

        if (ex[0] != null) {
            throw ex[0];
        }

        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : ranges) {
            handleRangePrimaryCriterion(transaction, clInfo, policy, result, storage, tree, index.getPrimaryField()
                    .field.getType(), pair.a, pair.b);
        }

        if (!notEquals.isEmpty()) {
            handleNotEqualsPrimaryCriterions(transaction, clInfo, index, policy, result, notEquals);
        }

        // QPOLISH (docs/tasks/2.3.0/22): the no-criteria query matches EVERY record of
        // the index — the javadoc contract; the empty-pairs path previously fell through
        // and matched nothing. The stream tail = the whole-index scan (the same source
        // the (null, null) legacy pair streams).
        // QPOLISH (docs/tasks/2.3.0/22): the NO-CRITERIA query matches EVERY record of
        // the index — the javadoc contract. The guard = the direct empty-criterions
        // check (a query with any criterion — EQUALS included — keeps its exact
        // semantics; only the criteria-less form streams the whole index here).
        if (query.getCriterions().isEmpty()) {
            collectScanCriterions(transaction, clInfo, index, policy, Collections.emptyList(),
                    new MatchProcessor() {
                @Override
                public void match(final XdStorageSearchIndexRecord record) throws XdStorageException {
                    final Object object = fetchVisible(policy, clInfo, record, transaction);
                    if (object != null) {
                        @SuppressWarnings("unchecked")
                        final T typed = (T) object;
                        synchronized (result) {
                            result.put(record.getId(), typed);
                        }
                    }
                }
            });
        }
    }

    /**
     * BUG-E (docs/tasks/2.1.0/18): after a reopen the search-index tree keys come back from
     * the node YAML as raw Strings (the key field is declared Object) and the first typed
     * seek crashes. The tree restores ONCE per instance (the CAS flag is on the tree) — the
     * type authority is the indexed class: the PRIMARY index field for the key value (the
     * B+tree's ordering key, the first `indexFieldNames` entry) and the id field for the
     * object pointer.
     */
    private void restoreSearchKeyTypesIfNeeded(final XdStorageBTree tree, final XdStorageClassInfo clInfo,
                                               final XdStorageSearchIndex index, final IXdStorage storage,
                                               final XdStorageTransaction transaction)
            throws XdStorageException {
        final Class<?> keyValueType = index.getPrimaryField().field.getType();
        final Class<?> objectIdType = clInfo.getIdField().field.getType();
        tree.restoreSearchKeyTypes(
                io.github.xdstorage.utils.XdStorageKeyTypeRestore.searchEntryRestorer(keyValueType, objectIdType),
                storage, transaction);
    }

    /** FP-1a: the range-operator family routed to the ordered bounded walk. */
    // =========================================================================
    // EXPLAIN (docs/tasks/2.1.0/25): the routing decision, EXTRACTED (not forked) —
    // explain() and the execution consult the same classification, so the plan cannot
    // disagree with what the engine does. The function is pure: no records, no side
    // effects; treeAvailable mirrors the "index tree exists" probe of search()/count().
    // =========================================================================

    /** The plan step description for one OR-alternative's primary criterion. */
    private static String describeStep(final IXdStoragePrimaryCriterion primary) {
        final IXdStorageCriterionOperator operator = primary.getOperator();
        final Object value = primary.getValue();
        if (operator == IXdStorageCriterionOperator.EQUALS) {
            return "INDEX_SEEK: primary == " + value;
        }
        if (isRangeOperator(operator)) {
            return "INDEX_RANGE_WALK: " + describeBoundShape(primary);
        }
        return "SCAN_ALTERNATIVE: primary " + operatorName(operator) + " " + value
                + " — not seekable, forces the full index scan for this OR-alternative";
    }

    /** The bound-shape line for a range criterion (mirrors handleRangePrimaryCriterion). */
    private static String describeBoundShape(final IXdStoragePrimaryCriterion primary) {
        final IXdStorageCriterionOperator operator = primary.getOperator();
        final Object value = primary.getValue();
        final String field = "primary";
        switch (operatorName(operator)) {
            case "GT":
                return field + " > " + value;
            case "GTE":
                return field + " >= " + value;
            case "LT":
                return field + " < " + value;
            case "LTE":
                return field + " <= " + value;
            case "BETWEEN":
                return field + " BETWEEN " + boundOf(value, true) + " AND " + boundOf(value, false) + " (inclusive)";
            case "IN":
                return field + " IN (membership-filtered walk)";
            default:
                return field + " " + operatorName(operator) + " " + value;
        }
    }

    /**
     * ENUMRANGE (docs/tasks/2.3.0/01): the bound-shape line of a named-order enum
     * range — the interval plus the order marker (byName/byOrdinal).
     */
    private static String describeEnumRangeShape(final IXdStoragePrimaryCriterion primary) {
        final io.github.xdstorage.search.query.XdStorageEnumRange range =
                (io.github.xdstorage.search.query.XdStorageEnumRange) primary.getValue();
        return "primary BETWEEN " + range.getFrom() + ".." + range.getTo() + " "
                + (range.getOrder() == io.github.xdstorage.search.query.XdStorageEnumRange.Order.BY_NAME
                        ? "byName" : "byOrdinal");
    }

    private static Object boundOf(final Object rangeValue, final boolean from) {
        if (rangeValue instanceof io.github.xdstorage.search.query.XdStorageRange) {
            final io.github.xdstorage.search.query.XdStorageRange range =
                    (io.github.xdstorage.search.query.XdStorageRange) rangeValue;
            return from ? range.getFrom() : range.getTo();
        }
        return rangeValue;
    }

    private static String operatorName(final IXdStorageCriterionOperator operator) {
        // QPOLISH: the shared dictionary (the criterion toString() renders the same words)
        return IXdStorageCriterionOperator.humanName(operator);
    }

    private static String describeShaping(final XdStorageSearchQuery query) {
        final StringBuilder builder = new StringBuilder();
        if (query.hasShaping()) {
            builder.append("ORDER BY primary ").append(query.isOrderByPrimaryDescending() ? "DESC" : "ASC");
            if (query.getLimit() >= 0) {
                builder.append(" LIMIT ").append(query.getLimit());
            }
            if (query.effectiveOffset() > 0) {
                builder.append(" OFFSET ").append(query.effectiveOffset());
            }
        }
        return builder.length() > 0 ? builder.toString() : null;
    }

    @Override
    public io.github.xdstorage.search.query.XdStorageQueryPlan explain(final Class<?> cl, final String indexName,
                                                                       final XdStorageSearchQuery query,
                                                                       final XdStorageTransaction transaction)
            throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);
        if (index == null) {
            throw new XdStorageException("required index '" + indexName + "' for class " + cl.getName() +
                    " doesn't exist");
        }
        validateChildCriterions(query, clInfo, index, indexName);
        final String idIndexType = clInfo.getIndexType() != null ? clInfo.getIndexType().name() : "BTree";

        boolean treeAvailable = true;
        if (transaction != null) {
            final IXdStorage storage = services.getStorage();
            // 31 IDXCONC: on the mount a maintenance-needing tree reports the honest
            // plan — the scan (treeAvailable=false), never the rebuild.
            final ServingTree servingPlan = loadTreeServingOnMount(new XdStorageBTreeId(clInfo.getClazz(), indexName),
                    clInfo, indexName, storage, transaction);
            treeAvailable = !servingPlan.deferredScan && servingPlan.tree != null;
        }
        return buildQueryPlan(clInfo, indexName, query, treeAvailable);
    }

    /**
     * The plan builder — THE single source of the routing truth. The classification mirrors
     * handleQuery's branching exactly: EQUALS → seek; the range family → the ordered walk;
     * everything else (NOT_EQUALS, CONTAINS, a null primary) → the scan alternative; the
     * pairs are OR-alternatives so one non-seekable alternative forces the full scan for
     * its records; the secondary criteria ride as post-filters on the fetched records.
     * The Hash-id degradation implements the FP-1a fallback contract made visible: a range
     * on a class with a Hash id index plans as SCAN with the reason.
     */
    io.github.xdstorage.search.query.XdStorageQueryPlan buildQueryPlan(final XdStorageClassInfo clInfo,
                                                                       final String indexName,
                                                                       final XdStorageSearchQuery query,
                                                                       final boolean treeAvailable) {
        final XdStorageSearchIndex index = clInfo.getIndexes().get(indexName);
        final String idIndexType = clInfo.getIndexType() != null ? clInfo.getIndexType().name() : "BTree";
        final List<String> steps = new ArrayList<>();
        final List<String> postFilters = new ArrayList<>();
        String boundShape = null;
        boolean hasSeek = false;
        boolean hasWalk = false;
        boolean hasScan = false;

        String structuralReason = null;
        // APPASKS A-5: the null criteria classify before everything — the walk branch
        // (the inverted criteria over the declared fields) or the honest NULL_SCAN.
        final List<XdStorageNullCriterion> nullCriteria = extractNullCriteria(query);
        if (!nullCriteria.isEmpty()) {
            boolean walkServed = true;
            String shape = null;
            for (final XdStorageNullCriterion criterion : nullCriteria) {
                shape = (shape == null ? "" : shape + "; ")
                        + criterion.getFieldName() + (criterion.isInverted() ? " IS NOT NULL" : " IS NULL");
                if (!criterion.isInverted() || !isDeclaredIndexField(index, criterion.getFieldName())) {
                    walkServed = false;
                }
            }
            if (walkServed) {
                steps.add("INDEX_RANGE_WALK: " + shape
                        + " — every indexed record carries a non-null value — the full index walk");
                boundShape = shape;
                hasWalk = true;
            } else {
                steps.add("NULL_SCAN: " + shape + " — the null values are not indexed — the honest class scan");
                hasScan = true;
                structuralReason = shape + " — the null scan";
            }
        } else if (!treeAvailable) {
            steps.add("SCAN: the search index tree is not built yet (no indexed records)");
            structuralReason = "the search index tree is not built yet (no indexed records) — scan";
            hasScan = true;
        } else if (query.getCriterions().isEmpty()) {
            steps.add("SCAN: no criteria — the whole index scan");
            structuralReason = "no criteria — the whole index scan";
            hasScan = true;
        } else {
            for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
                if (pair.a == null) {
                    steps.add("SCAN_ALTERNATIVE: no primary criterion — the whole index scan");
                    hasScan = true;
                } else if (pair.a.getOperator() == IXdStorageCriterionOperator.EQUALS) {
                    steps.add(describeStep(pair.a));
                    hasSeek = true;
                } else if (isRangeOperator(pair.a.getOperator())) {
                    final Object rangeValue = pair.a.getValue();
                    if (rangeValue instanceof io.github.xdstorage.search.query.XdStorageEnumRange) {
                        // ENUMRANGE (docs/tasks/2.3.0/01): the order is named in the API —
                        // byName plans as the pure bounded walk, byOrdinal labels the
                        // fetch-filter honestly (the scan-shaped plan).
                        final io.github.xdstorage.search.query.XdStorageEnumRange enumRange =
                                (io.github.xdstorage.search.query.XdStorageEnumRange) rangeValue;
                        final String shape = describeEnumRangeShape(pair.a);
                        if (enumRange.getOrder()
                                == io.github.xdstorage.search.query.XdStorageEnumRange.Order.BY_NAME) {
                            steps.add("INDEX_RANGE_WALK: " + shape + " — the name-ordered bounded walk");
                        } else {
                            steps.add("SCAN-SHAPED WALK: " + shape
                                    + " — ordinal filter over the name-ordered walk — the scan-shaped plan");
                        }
                        if (boundShape == null) {
                            boundShape = shape;
                        }
                        hasWalk = true;
                    } else {
                        final String shape = describeBoundShape(pair.a);
                        steps.add("INDEX_RANGE_WALK: " + shape);
                        if (boundShape == null) {
                            boundShape = shape;
                        }
                        hasWalk = true;
                    }
                } else {
                    steps.add(describeStep(pair.a));
                    hasScan = true;
                }
                if (pair.b != null) {
                    if (pair.b instanceof XdStorageChildCriterion) {
                        // CHILDRANGE (docs/tasks/2.3.0/02): the child criterion evaluates
                        // as the per-record filter over the flattened copies — there is
                        // no child-side tree, so the honest plan label is the scan.
                        postFilters.add("child filter over the flattened copies — the scan, not a walk: "
                                + pair.b);
                    } else {
                        postFilters.add("secondary criterion on the fetched record: " + pair.b);
                    }
                    // SECINDEX (docs/tasks/2.3.0/20): the criterion on a field this index
                    // does NOT carry (not declared in indexFieldNames — or silently dropped
                    // by a fossil gate) must name the degradation: the per-record filter
                    // reads nulls for it and answers empty, however many records match
                    final String fieldName = criterionFieldName(pair.b);
                    final String primaryFieldName = index.getPrimaryField() == null ? null
                            : index.getPrimaryField().getName();
                    if (fieldName != null && !index.getFieldAccesors().containsKey(fieldName)
                            && !fieldName.equals(primaryFieldName)) {
                        postFilters.add("WARNING: secondary field '" + fieldName
                                + "' is not part of this index — its filter reads nulls and answers"
                                + " empty for every record (declare the field in the index's"
                                + " indexFieldNames)");
                    }
                }
            }
        }

        io.github.xdstorage.search.query.XdStorageQueryPlan.Path path;
        String fallbackReason = null;
        if (hasScan) {
            path = io.github.xdstorage.search.query.XdStorageQueryPlan.Path.SCAN;
            fallbackReason = structuralReason;
        } else if (hasWalk) {
            path = io.github.xdstorage.search.query.XdStorageQueryPlan.Path.INDEX_RANGE_WALK;
        } else {
            path = io.github.xdstorage.search.query.XdStorageQueryPlan.Path.INDEX_SEEK;
        }
        // the FP-1a fallback contract made visible: a range plan on a class with a Hash id
        // index degrades to SCAN with the reason (the DECISION-GUIDE cost model, enforced)
        if (path == io.github.xdstorage.search.query.XdStorageQueryPlan.Path.INDEX_RANGE_WALK
                && "Hash".equals(idIndexType)) {
            path = io.github.xdstorage.search.query.XdStorageQueryPlan.Path.SCAN;
            fallbackReason = "range on a Hash id index → scan (the FP-1a ordered contract falls back)";
        }

        final String shaping = describeShaping(query);
        return new io.github.xdstorage.search.query.XdStorageQueryPlan(
                indexName, idIndexType, path, boundShape, postFilters, steps, fallbackReason, shaping);
    }

    /**
     * SECINDEX (docs/tasks/2.3.0/20): the field name a secondary criterion tests, when
     * statically extractable (XdStorageCriterion carries it; the complex/negated forms
     * return null — their nesting is walked by the caller if ever needed).
     */
    private static String criterionFieldName(final io.github.xdstorage.search.query.IXdStorageCriterion criterion) {
        if (criterion instanceof io.github.xdstorage.search.query.XdStorageCriterion) {
            return ((io.github.xdstorage.search.query.XdStorageCriterion) criterion).fieldName;
        }
        return null;
    }

    private static boolean isRangeOperator(final IXdStorageCriterionOperator operator) {
        return operator == IXdStorageCriterionOperator.GT
                || operator == IXdStorageCriterionOperator.GTE
                || operator == IXdStorageCriterionOperator.LT
                || operator == IXdStorageCriterionOperator.LTE
                || operator == IXdStorageCriterionOperator.BETWEEN
                || operator == IXdStorageCriterionOperator.IN;
    }

    // =========================================================================
    // FP-1b (docs/tasks/2.1.0/10): result shaping — ORDER BY (primary), LIMIT/OFFSET,
    // COUNT. The shaped evaluation keeps the ordered walk's order in the returned list;
    // on plans without a native order (scan path) ORDER BY sorts within the transaction
    // snapshot. LIMIT on a single-criterion ascending range walk is pushed down: the walk
    // stops as soon as the page is complete (XdStorageBTree.WalkTerminated).
    // =========================================================================

    /** Per-matched-record processor shared by the shaped load and the count paths. */
    private interface MatchProcessor {
        void match(XdStorageSearchIndexRecord record) throws XdStorageException;
    }

    private <T> List<T> evaluateShapedQuery(final XdStorageSearchQuery query, final XdStorageTransaction transaction,
                                            final XdStorageClassInfo clInfo, final XdStorageSearchIndex index,
                                            final XdStoragePolicy policy, final IXdStorage storage, final XdStorageBTree
                                                    tree)
            throws XdStorageException {
        final List<T> page = new ArrayList<>();

        // LIMIT pushdown: only for a SINGLE range criterion walking ASC — the one plan where
        // the page prefix IS the result (no union to merge, no tail to reach for DESC).
        final boolean singleRangeCriterion = query.getCriterions().size() == 1
                && query.getCriterions().get(0).a != null
                && isRangeOperator(query.getCriterions().get(0).a.getOperator());
        final boolean ascWalkWithLimit = singleRangeCriterion && !query.isOrderByPrimaryDescending() && query.getLimit()
                >= 0;

        if (ascWalkWithLimit) {
            // Page-exact ascending walk: a record counts toward the page only when its object
            // is visible in THIS transaction's snapshot; the walk terminates the moment the
            // page is complete (offset + limit visible matches fetched, no more).
            final Set<Object> seen = Collections.newSetFromMap(new HashMap<Object, Boolean>());
            final AtomicLong visible = new AtomicLong();
            final long stopAfter = query.effectiveOffset() + query.getLimit();
            try {
                evaluateCriterions(query, transaction, clInfo, index, policy, storage, tree,
                        deduppped(seen, new MatchProcessor() {
                            @Override
                            public void match(final XdStorageSearchIndexRecord record) throws XdStorageException {
                                if (stopAfter <= 0) {
                                    // LIMIT 0: an empty page — stop at the first candidate, nothing is fetched
                                    throw XdStorageBTree.walkTerminated();
                                }
                                final Object object = fetchVisible(policy, clInfo, record, transaction);
                                if (object == null) {
                                    // LOUDFAILURES (docs/tasks/2.2.0/02): the null is OVERLOADED —
                                    // the designed MVCC invisibility (skip = correct) and the index
                                    // damage produce the same null. TME10-12 E12 (docs/tasks/2.3.0/08):
                                    // the DAMAGE shape (the class's data directory gone) fails LOUDLY
                                    // now — see failLoudlyIfRecordsGone; the MVCC-invisibility shape
                                    // stays on the counted skip.
                                    failLoudlyIfRecordsGone(clInfo, record);
                                    io.github.xdstorage.metrics.XdStorageMetrics.engineEvents()
                                            .increment(io.github.xdstorage.metrics.XdStorageMetrics.SEARCH_NULL_SKIPS);
                                    return;
                                }
                                final long nth = visible.incrementAndGet();
                                if (nth > query.effectiveOffset()) {
                                    @SuppressWarnings("unchecked") final T typed = (T) object;
                                    page.add(typed);
                                }
                                if (nth >= stopAfter) {
                                    throw XdStorageBTree.walkTerminated();
                                }
                            }
                        }));
            } catch (final XdStorageBTree.WalkTerminated pageComplete) {
                // normal completion of a paged walk
            }
            return page;
        }

        // Every other plan: collect matched records (cheap — they live in the index tree),
        // order them when ORDER BY is requested, slice the page, fetch only the page.
        final List<XdStorageSearchIndexRecord> matches = new ArrayList<>();
        evaluateCriterions(query, transaction, clInfo, index, policy, storage, tree,
                deduppped(new MatchProcessor() {
                    @Override
                    public void match(final XdStorageSearchIndexRecord record) {
                        matches.add(record);
                    }
                }));
        return finishShaped(matches, query, policy, clInfo, transaction);
    }

    /**
     * ORDER BY + OFFSET/LIMIT over collected matches, then fetch of the page only. Without
     * ORDER BY the collected order is the engine's evaluation order (index walk order per
     * criterion, criteria in query order) — deterministic within a snapshot, not an API
     * contract; with ORDER BY the order is the pinned contract (primary value, nulls are
     * the greatest value, stable for equal keys).
     */
    private <T> List<T> finishShaped(final List<XdStorageSearchIndexRecord> matches, final XdStorageSearchQuery query,
                                     final XdStoragePolicy policy, final XdStorageClassInfo clInfo,
                                     final XdStorageTransaction transaction) throws XdStorageException {
        if (query.isOrderByPrimary()) {
            sortMatchesByPrimary(matches, query.isOrderByPrimaryDescending(), clInfo);
        }

        final long offset = query.effectiveOffset();
        final int from = (int) Math.min(offset, matches.size());
        final long limit = query.getLimit();
        final int to = (limit < 0 || offset + limit >= matches.size()) ? matches.size() : (int) (offset + limit);

        final List<T> page = new ArrayList<>(Math.max(0, to - from));
        for (final XdStorageSearchIndexRecord record : matches.subList(from, to)) {
            final Object object = fetchVisible(policy, clInfo, record, transaction);
            if (object != null) {
                @SuppressWarnings("unchecked") final T typed = (T) object;
                page.add(typed);
            }
        }
        return page;
    }

    /**
     * ORDER BY primary comparator: natural order of the indexed values; nulls are the greatest
     * value (ASC = last, DESC = first); a stable sort keeps the walk order for equal keys.
     * A primary value not mutually comparable with the rest fails loudly.
     */
    private void sortMatchesByPrimary(final List<XdStorageSearchIndexRecord> matches, final boolean descending,
                                      final XdStorageClassInfo clInfo) {
        final Comparator<XdStorageSearchIndexRecord> comparator = new Comparator<XdStorageSearchIndexRecord>() {
            @SuppressWarnings("unchecked")
            @Override
            public int compare(final XdStorageSearchIndexRecord a, final XdStorageSearchIndexRecord b) {
                final Object left = a.getPrimaryIndexValue();
                final Object right = b.getPrimaryIndexValue();
                if (left == null && right == null) return 0;
                if (left == null) return 1;
                if (right == null) return -1;
                return ((Comparable<Object>) left).compareTo(right);
            }
        };
        try {
            matches.sort(descending ? comparator.reversed() : comparator);
        } catch (final ClassCastException e) {
            throw new XdStorageRuntimeException("ORDER BY primary: indexed values of " + clInfo.getClazz().getName()
                    + " are not mutually comparable — mixed-type ordering fails loudly", e);
        }
    }

    /**
     * Shared criteria dispatch of the shaped/count paths: range operators walk the ordered
     * tree, EQUALS looks up the key, everything else (incl. a null primary) streams the whole
     * index as the scan path. Every matched record goes to the processor exactly once per
     * unique object id (the caller wraps with {@link #deduppped}).
     */
    private void evaluateCriterions(final XdStorageSearchQuery query, final XdStorageTransaction transaction,
                                    final XdStorageClassInfo clInfo, final XdStorageSearchIndex index,
                                    final XdStoragePolicy policy, final IXdStorage storage, final XdStorageBTree tree,
                                    final MatchProcessor processor) throws XdStorageException {

        final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>> equalsPairs = new ArrayList<>();
        final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>> rangePairs = new ArrayList<>();
        final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>> scanPairs = new ArrayList<>();
        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : query.getCriterions()) {
            if (pair.a != null && pair.a.getOperator() == IXdStorageCriterionOperator.EQUALS) {
                equalsPairs.add(pair);
            } else if (pair.a != null && isRangeOperator(pair.a.getOperator())) {
                rangePairs.add(pair);
            } else {
                scanPairs.add(pair);
            }
        }

        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : rangePairs) {
            walkRangeCriterion(transaction, clInfo, policy, storage, tree, index.getPrimaryField().field.getType(), pair
                    .a, pair.b, processor);
        }
        for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : equalsPairs) {
            collectEqualsCriterion(transaction, clInfo, policy, storage, tree, pair.a, pair.b, processor);
        }
        // QPOLISH (docs/tasks/2.3.0/22): the no-criteria query matches EVERY record of
        // the index — the javadoc contract; the empty-pairs path previously fell through
        // and matched nothing. The watch's empty-scanPairs branch = the match-all.
        if (equalsPairs.isEmpty() && rangePairs.isEmpty() && scanPairs.isEmpty()) {
            collectScanCriterions(transaction, clInfo, index, policy, scanPairs, processor);
            return;
        }
        if (!scanPairs.isEmpty()) {
            collectScanCriterions(transaction, clInfo, index, policy, scanPairs, processor);
        }
    }

    /**
     * FP-1a's bounded ordered walk, generalized with a per-match processor. The upper-bound
     * abort and a {@link XdStorageBTree#WalkTerminated} raised by the processor are both normal
     * completion of the walk (readRange releases the walk locks on the way out).
     */
    private void walkRangeCriterion(final XdStorageTransaction transaction, final XdStorageClassInfo clInfo,
                                    final XdStoragePolicy policy, final IXdStorage storage, final XdStorageBTree tree,
                                    final Class<?> primaryFieldType,
                                    final IXdStoragePrimaryCriterion primaryCriterion,
                                    final IXdStorageCriterion criterion, final MatchProcessor processor)
            throws XdStorageException {
        final IXdStorageCriterionOperator operator = primaryCriterion.getOperator();
        final Object value = primaryCriterion.getValue();
        Comparable fromKey = null;
        boolean fromInclusive = false;
        Comparable toKey = null;
        boolean toInclusive = false;

        if (operator == IXdStorageCriterionOperator.GT) {
            fromKey = searchBoundKey(value, operator);
        } else if (operator == IXdStorageCriterionOperator.GTE) {
            fromKey = searchBoundKey(value, operator);
            fromInclusive = true;
        } else if (operator == IXdStorageCriterionOperator.LT) {
            toKey = searchBoundKey(value, operator);
        } else if (operator == IXdStorageCriterionOperator.LTE) {
            toKey = searchBoundKey(value, operator);
            toInclusive = true;
        } else if (operator == IXdStorageCriterionOperator.BETWEEN) {
            if (value instanceof XdStorageEnumRange) {
                // ENUMRANGE (docs/tasks/2.3.0/01): byName = the normalized name keys —
                // the pure bounded walk in the tree's own order; byOrdinal = the FULL
                // walk, the per-record ordinal filter decides (the bounds prune nothing).
                final XdStorageEnumRange enumRange = (XdStorageEnumRange) value;
                if (enumRange.getOrder() == XdStorageEnumRange.Order.BY_NAME) {
                    fromKey = searchBoundKey(enumRange.getNameFrom(), operator);
                    fromInclusive = true;
                    toKey = searchBoundKey(enumRange.getNameTo(), operator);
                    toInclusive = true;
                }
            } else {
                if (!(value instanceof XdStorageRange)) {
                    throw new XdStorageRuntimeException("BETWEEN requires an " + XdStorageRange.class.getSimpleName()
                            + " criterion value, got " + (value == null ? "null" : value.getClass().getName()));
                }
                final XdStorageRange range = (XdStorageRange) value;
                fromKey = searchBoundKey(range.getFrom(), operator);
                fromInclusive = true;
                toKey = searchBoundKey(range.getTo(), operator);
                toInclusive = true;
            }
        } else if (operator == IXdStorageCriterionOperator.IN) {
            // unbounded single walk; membership is decided per record by the operator
        } else {
            throw new XdStorageRuntimeException("not a range operator: " + operator);
        }

        // A2.3 companion: the tolerant tree compare keeps the MIXED-CONTENT id_index trees
        // usable, so the accidental walk CCE no longer polices the typed query bounds. The
        // typed range query validates the ORDER bounds against the declared primary field
        // type BEFORE the walk — a foreign-typed bound fails loudly, never silently-empty;
        // IN stays equals-membership (no order comparison, no validation).
        if (value instanceof XdStorageEnumRange) {
            validateEnumRange((XdStorageEnumRange) value, operator, primaryFieldType, clInfo);
        } else if (operator == IXdStorageCriterionOperator.BETWEEN) {
            final XdStorageRange range = (XdStorageRange) value;
            validateOrderBound(range.getFrom(), operator, primaryFieldType, clInfo);
            validateOrderBound(range.getTo(), operator, primaryFieldType, clInfo);
        } else if (fromKey != null || toKey != null) {
            validateOrderBound(value, operator, primaryFieldType, clInfo);
        }

        try {
            tree.readRange(fromKey, fromInclusive, toKey, toInclusive, storage, transaction, new IXdStorageBTreeViewer()
                    {
                @Override
                public void look(final Comparable key, final Object rec) throws XdStorageException {

                    final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
                    if (!recordPassesPrimary(primaryCriterion, record)) {
                        return;
                    }
                    if (criterion == null || criterion.passed(record)) {
                        processor.match(record);
                    }
                }
            });
        } catch (final ClassCastException e) {
            // the second net: the pre-flight above is the primary loud-failure mechanism;
            // a bound that slipped it (e.g. an unrestore-corrected tree) still fails loudly here
            throw new XdStorageRuntimeException("range operator " + operator + ": criterion bound of type "
                    + (value == null ? "null" : value.getClass().getName())
                    + " is not comparable with the indexed values of index criteria for class "
                    + clInfo.getClazz().getName() + " — mixed-type comparison fails loudly", e);
        }
    }

    /** EQUALS primary: exact key lookup, per-record child-criterion check, processor per match. */
    private void collectEqualsCriterion(final XdStorageTransaction transaction, final XdStorageClassInfo clInfo,
                                        final XdStoragePolicy policy, final IXdStorage storage, final XdStorageBTree
                                                tree,
                                        final IXdStoragePrimaryCriterion primaryCriterion,
                                        final IXdStorageCriterion criterion, final MatchProcessor processor)
            throws XdStorageException {
        final XdStorageSearchIndexKey key = new XdStorageSearchIndexKey(primaryCriterion.getValue(), null,
                XdStorageSearchIndexOperationType.Search);
        final List<Object> records = tree.find(key, storage, transaction);
        for (final Object rec : records) {
            final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
            if (criterion == null || criterion.passed(record)) {
                processor.match(record);
            }
        }
    }

    /** Scan path: stream the whole index, apply every scan criterion pair, first match wins. */
    private void collectScanCriterions(final XdStorageTransaction transaction, final XdStorageClassInfo clInfo,
                                       final XdStorageSearchIndex index, final XdStoragePolicy policy,
                                       final List<XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion>>
                                               scanPairs,
                                       final MatchProcessor processor) throws XdStorageException {

        final IXdStorageSearchIndexDaoResource resource = services.getResourcesManager().lockSearchIndexResource(clInfo,
                index.getName(), transaction);
        resource.watch(transaction, new IXdStorageWatcher<XdStorageSearchIndexRecord>() {
            @Override
            public void watch(final XdStorageSearchIndexRecord object) {
                // QPOLISH (docs/tasks/2.3.0/22): no criteria = every record matches
                if (scanPairs.isEmpty()) {
                    try {
                        processor.match(object);
                    } catch (final XdStorageException e) {
                        throw new XdStorageRuntimeException(e);
                    }
                    return;
                }
                for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : scanPairs) {
                    final IXdStoragePrimaryCriterion primaryCriterion = pair.a;
                    final IXdStorageCriterion criterion = pair.b;

                    if (primaryCriterion != null && !primaryCriterion.passed(object)) {
                        continue;
                    }
                    if (criterion == null || criterion.passed(object)) {
                        try {
                            processor.match(object);
                        } catch (final XdStorageException e) {
                            throw new XdStorageRuntimeException(e);
                        }
                        break;
                    }
                }
            }
        });
    }

    /** Union dedup: an object matched by several criteria contributes once (map semantics of the legacy path). */
    private static MatchProcessor deduppped(final MatchProcessor delegate) {
        return deduppped(Collections.newSetFromMap(new HashMap<Object, Boolean>()), delegate);
    }

    private static MatchProcessor deduppped(final Set<Object> seen, final MatchProcessor delegate) {
        return new MatchProcessor() {
            @Override
            public void match(final XdStorageSearchIndexRecord record) throws XdStorageException {

                if (seen.add(record.getId())) {
                    delegate.match(record);
                }
            }
        };
    }

    /**
     * FP-1a: evaluates one range-operator primary criterion as a bounded ordered walk of the
     * search tree (early termination at the upper bound; IN as a single membership-filtered
     * walk). Result semantics are identical to the scan path — the operator itself
     * ({@code primaryCriterion.passed(record)}) is the semantic authority per record, the
     * bounds only prune; nulls never satisfy, mixed-type bounds fail loudly.
     */
    private <T> void handleRangePrimaryCriterion(final XdStorageTransaction transaction, final XdStorageClassInfo
            clInfo,
                                                 final XdStoragePolicy policy, final Map<Object, T> result,
                                                 final IXdStorage storage, final XdStorageBTree tree,
                                                 final Class<?> primaryFieldType,
                                                 final IXdStoragePrimaryCriterion primaryCriterion,
                                                 final IXdStorageCriterion criterion) throws XdStorageException {

        final IXdStorageCriterionOperator operator = primaryCriterion.getOperator();
        final Object value = primaryCriterion.getValue();
        Comparable fromKey = null;
        boolean fromInclusive = false;
        Comparable toKey = null;
        boolean toInclusive = false;

        if (operator == IXdStorageCriterionOperator.GT) {
            fromKey = searchBoundKey(value, operator);
        } else if (operator == IXdStorageCriterionOperator.GTE) {
            fromKey = searchBoundKey(value, operator);
            fromInclusive = true;
        } else if (operator == IXdStorageCriterionOperator.LT) {
            toKey = searchBoundKey(value, operator);
        } else if (operator == IXdStorageCriterionOperator.LTE) {
            toKey = searchBoundKey(value, operator);
            toInclusive = true;
        } else if (operator == IXdStorageCriterionOperator.BETWEEN) {
            if (value instanceof XdStorageEnumRange) {
                // ENUMRANGE: the same split as walkRangeCriterion — byName walks the
                // name range, byOrdinal walks everything and lets the filter decide.
                final XdStorageEnumRange enumRange = (XdStorageEnumRange) value;
                if (enumRange.getOrder() == XdStorageEnumRange.Order.BY_NAME) {
                    fromKey = searchBoundKey(enumRange.getNameFrom(), operator);
                    fromInclusive = true;
                    toKey = searchBoundKey(enumRange.getNameTo(), operator);
                    toInclusive = true;
                }
            } else {
                if (!(value instanceof XdStorageRange)) {
                    throw new XdStorageRuntimeException("BETWEEN requires an " + XdStorageRange.class.getSimpleName()
                            + " criterion value, got " + (value == null ? "null" : value.getClass().getName()));
                }
                final XdStorageRange range = (XdStorageRange) value;
                fromKey = searchBoundKey(range.getFrom(), operator);
                fromInclusive = true;
                toKey = searchBoundKey(range.getTo(), operator);
                toInclusive = true;
            }
        } else if (operator == IXdStorageCriterionOperator.IN) {
            // unbounded single walk; membership is decided per record by the operator
        } else {
            throw new XdStorageRuntimeException("not a range operator: " + operator);
        }

        // A2.3 companion: the pre-flight type check (see walkRangeCriterion) — the load-flow
        // executor validates the same way so both range paths fail loudly on foreign bounds.
        if (value instanceof XdStorageEnumRange) {
            validateEnumRange((XdStorageEnumRange) value, operator, primaryFieldType, clInfo);
        } else if (operator == IXdStorageCriterionOperator.BETWEEN) {
            final XdStorageRange range = (XdStorageRange) value;
            validateOrderBound(range.getFrom(), operator, primaryFieldType, clInfo);
            validateOrderBound(range.getTo(), operator, primaryFieldType, clInfo);
        } else if (fromKey != null || toKey != null) {
            validateOrderBound(value, operator, primaryFieldType, clInfo);
        }

        try {
            tree.readRange(fromKey, fromInclusive, toKey, toInclusive, storage, transaction, new IXdStorageBTreeViewer()
                    {
                @Override
                public void look(final Comparable key, final Object rec) throws XdStorageException {

                    final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
                    if (!recordPassesPrimary(primaryCriterion, record)) {
                        return;
                    }
                    if (criterion == null || criterion.passed(record)) {
                        fetchIntoResult(policy, clInfo, result, record, transaction);
                    }
                }
            });
        } catch (final ClassCastException e) {
            // the walk compares index entries with the wrapped bounds — a bound whose type
            // differs from the indexed values fails loudly here, never silently-empty
            throw new XdStorageRuntimeException("range operator " + operator + ": criterion bound of type "
                    + (value == null ? "null" : value.getClass().getName())
                    + " is not comparable with the indexed values of index criteria for class "
                    + clInfo.getClazz().getName() + " — mixed-type comparison fails loudly", e);
        }
    }

    /** A2.3: the ORDER-bound type pre-flight — see handleRangePrimaryCriterion. */
    /**
     * ENUMRANGE (docs/tasks/2.3.0/01): the per-record primary test, enum-range aware —
     * an {@link XdStorageEnumRange} value replaces the criterion's own passed() with the
     * named-order interval test (the record value arrives as the constant or its name
     * string; the range resolves both). Every other criterion keeps its own semantics.
     */
    private static boolean recordPassesPrimary(final IXdStoragePrimaryCriterion primaryCriterion,
                                               final XdStorageSearchIndexRecord record) {
        final Object value = primaryCriterion.getValue();
        if (value instanceof XdStorageEnumRange
                && primaryCriterion.getOperator() == IXdStorageCriterionOperator.BETWEEN) {
            return ((XdStorageEnumRange) value).recordPasses(record.getPrimaryIndexValue());
        }
        return primaryCriterion.passed(record);
    }

    /**
     * ENUMRANGE: the query-time gate for the named-order enum range — the indexed field
     * must be the enum type the range speaks about (a foreign enum class would make the
     * answer guess a cross-class mapping; a non-enum field has no order contract here).
     */
    private void validateEnumRange(final XdStorageEnumRange range, final IXdStorageCriterionOperator operator,
                                   final Class<?> primaryFieldType, final XdStorageClassInfo clInfo) {
        if (primaryFieldType == null) {
            return; // Object-typed fields are not pre-validatable (the walk/filter decide)
        }
        final Class<?> declared = boxedType(primaryFieldType);
        if (!declared.isEnum()) {
            throw new XdStorageRuntimeException("range operator " + operator + ": the enum range "
                    + "(XdStorageEnumRange.byName/byOrdinal) requires an enum-typed indexed field; the primary "
                    + "indexed field of " + clInfo.getClazz().getName() + " is " + declared.getName());
        }
        final Object from = range.getFrom();
        if (from instanceof Enum && !declared.isInstance(from)) {
            throw new XdStorageRuntimeException("range operator " + operator + ": the enum range bounds ("
                    + ((Enum<?>) from).getDeclaringClass().getName()
                    + ") are not the constants of the indexed field's enum type (" + declared.getName()
                    + ") — the answer would guess a cross-class mapping; declare the range in the "
                    + "indexed field's own enum");
        }
    }

    private void validateOrderBound(final Object bound, final IXdStorageCriterionOperator operator,
                                    final Class<?> primaryFieldType, final XdStorageClassInfo clInfo) {
        if (bound == null || primaryFieldType == null) {
            return; // null bounds are refused by searchBoundKey; Object-typed fields are not pre-validatable
        }
        final Class<?> declared = boxedType(primaryFieldType);
        // ENUMBOUNDS 73: the enum-declared primary field refuses the whole range family
        // in BOTH bound forms (the constant and the name string). The tree orders the
        // enum keys by NAME alphabetically (the shared ladder's string fallback) while
        // the enum's natural compareTo orders by declaration ordinal — a range answer
        // depends on which order the caller expects, so the engine refuses instead of
        // guessing (the pre-73 enum-object bounds answered silently empty because the
        // walk's name order and the record filter's ordinal order disagreed). The
        // explicit order-contract range API = the 2.3.0 design
        // (docs/tasks/2.3.0/01-enum-range-api.md).
        if (declared.isEnum()) {
            // ENUMBOUNDS 73 + ENUMRANGE (docs/tasks/2.3.0/01): the ambiguous plain-form
            // bounds keep refusing LOUDLY — the tree's NAME-alphabetical key order and
            // the enum's declaration-ordinal compareTo disagree, a range answer would
            // guess an order. The order is now NAMED IN THE API (the 2.3.0 range
            // contract); the refusal names the forms.
            throw new XdStorageRuntimeException("range operator " + operator
                    + " over the enum-typed indexed field of " + clInfo.getClazz().getName()
                    + ": the tree's NAME-alphabetical key order and the enum's declaration-ordinal "
                    + "compareTo disagree, so an unnamed-order range would guess an order. Name the "
                    + "order in the API: XdStorageEnumRange.byName(from, to) (the name-alphabetical "
                    + "bounded walk) or XdStorageEnumRange.byOrdinal(from, to) (the declaration-ordinal "
                    + "fetch-filter); EQUALS / IN serve both bound forms");
        }
        if (!declared.isInstance(bound)) {
            throw new XdStorageRuntimeException("range operator " + operator + ": criterion bound of type "
                    + bound.getClass().getName() +
                            " is not comparable with the indexed values of index criteria for class "
                    + clInfo.getClazz().getName() + " — mixed-type comparison fails loudly");
        }
    }

    private static Class<?> boxedType(final Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == Long.TYPE) return Long.class;
        if (type == Integer.TYPE) return Integer.class;
        if (type == Double.TYPE) return Double.class;
        if (type == Float.TYPE) return Float.class;
        if (type == Short.TYPE) return Short.class;
        if (type == Byte.TYPE) return Byte.class;
        if (type == Character.TYPE) return Character.class;
        if (type == Boolean.TYPE) return Boolean.class;
        return type;
    }

    private static Comparable searchBoundKey(final Object bound, final IXdStorageCriterionOperator operator) {
        if (bound == null) {
            throw new XdStorageRuntimeException("range operator " + operator
                    + " requires a non-null criterion bound — IS_NULL / IS_NOT_NULL are the null tests");
        }
        return new XdStorageSearchIndexKey(bound, null, XdStorageSearchIndexOperationType.Search);
    }

    /**
     * Shared tail of the index-driven fast paths: fetch the object behind an index record.
     * A record whose object is not visible in THIS transaction's snapshot (a concurrent commit
     * landed after the tx began — the index tree is live, the data read is snapshot-filtered)
     * contributes nothing rather than a null element: the result set stays snapshot-consistent.
     */
    @SuppressWarnings("unchecked")
    private <T> void fetchIntoResult(final XdStoragePolicy policy, final XdStorageClassInfo clInfo,
                                     final Map<Object, T> result, final XdStorageSearchIndexRecord record,
                                     final XdStorageTransaction transaction) throws XdStorageException {
        final Object object = fetchVisible(policy, clInfo, record, transaction);
        if (object == null) {
            failLoudlyIfRecordsGone(clInfo, record);
            // LOUDFAILURES: the same overloaded null — counted (see the page walk)
            io.github.xdstorage.metrics.XdStorageMetrics.engineEvents()
                    .increment(io.github.xdstorage.metrics.XdStorageMetrics.SEARCH_NULL_SKIPS);
        }
        if (object != null) {
            result.put(record.getId(), (T) object);
        }
    }

    /**
     * E11 (docs/tasks/2.3.0/08): THE PUBLIC REBUILD — the declared index's tree pair is
     * reset and rebuilt from the records, atomically, through the SAME machinery the
     * torn-base self-heal uses ({@code rebuildTornTreePair}: walk-first — the destroyed
     * data side refuses loudly with the trees untouched; the pair rule — either tree
     * reset = both; the internal transaction — the caller's tx may roll back, the
     * rebuild survives it). Nothing new: the thin public surface over the 62 family.
     *
     * @param cl        the entity class (the index must be declared on it)
     * @param indexName the declared index name
     */
    public void rebuildIndexFromRecords(final Class<?> cl, final String indexName) throws XdStorageException {
        requireDeclaredIndex(cl, indexName);
        rebuildTornTreePair(cl, indexName);
    }

    /**
     * E11 (docs/tasks/2.3.0/08): THE PUBLIC VERIFY — the read-only records-vs-entries
     * parity (the 71 parity, engine-side). The records side = what the storage serves
     * for the class (the id-index-driven read in an internal read transaction); the
     * entries side = the index's search tree walked in its layout order. No writes.
     *
     * @param cl        the entity class (the index must be declared on it)
     * @param indexName the declared index name
     * @return the parity report (the missing = the records without entries, the stale =
     *         the entries without records)
     */
    public io.github.xdstorage.IndexVerifyReport verifyIndexAgainstRecords(final Class<?> cl,
            final String indexName) throws XdStorageException {
        requireDeclaredIndex(cl, indexName);
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final io.github.xdstorage.transaction.IXdStorageTransactionManager txManager =
                services.getTransactionsManager();
        final io.github.xdstorage.transaction.XdStorageTransaction read =
                (io.github.xdstorage.transaction.XdStorageTransaction) txManager.beginTransaction(60_000L);
        try {
            final IXdStorage storage = services.getStorage();
            // the records side: what the storage serves (the 71 brute)
            final java.util.Set<Object> recordIds = new java.util.HashSet<>();
            for (final Object record : storage.load(cl, read)) {
                recordIds.add(clInfo.getIdField().get(record));
            }
            // the entries side: the search tree walked in its layout order (the tree may
            // be absent — a fresh storage, the hand-removed trees: zero entries then)
            final java.util.Set<Object> entryIds = new java.util.HashSet<>();
            final XdStorageBTree tree = storage.load(XdStorageBTree.class,
                    new XdStorageBTreeId(clInfo.getClazz(), indexName), read);
            if (tree != null) {
                tree.readRange(null, true, null, true, storage, read, (key, value) -> entryIds.add(
                        ((io.github.xdstorage.search.key.XdStorageSearchIndexKey) key).getObjectId()));
            }
            final List<Object> missing = new ArrayList<>();
            for (final Object id : recordIds) {
                if (!entryIds.contains(id)) {
                    missing.add(id);
                }
            }
            final List<Object> stale = new ArrayList<>();
            for (final Object id : entryIds) {
                if (!recordIds.contains(id)) {
                    stale.add(id);
                }
            }
            return new io.github.xdstorage.IndexVerifyReport(cl.getName(), indexName,
                    recordIds.size(), entryIds.size(), missing, stale);
        } finally {
            txManager.rollbackTransaction(read);
        }
    }

    /** The declaration gate for the public index surface (the same message as the search paths). */
    private void requireDeclaredIndex(final Class<?> cl, final String indexName) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        if (clInfo.getIndexes().get(indexName) == null) {
            throw new XdStorageException("required index '" + indexName + "' for class " + cl.getName()
                    + " doesn't exist");
        }
    }

    /**
     * APPASKS A-2 (docs/tasks/2.3.0/12): whether the class's data directory exists in the
     * folder (the records live — the same spelling the 62-rebuild walk uses).
     */
    private boolean classDataDirExists(final XdStorageClassInfo clInfo) {
        try {
            final String journalDir = String.valueOf(services.getNamingService().toFileName(
                    services.getNamingService().getDataClassJournalDir(clInfo.getClazz()), clInfo.getClazz()));
            final java.io.File dataClassDir = new java.io.File(journalDir).getParentFile();
            return dataClassDir != null && dataClassDir.isDirectory();
        } catch (final Throwable probeFailure) {
            // the probe never breaks the search: an unreadable spelling answers "no proof
            // of damage" (the honest empty), the proven damage goes loud
            return false;
        }
    }

    /**
     * APPASKS A-2 (docs/tasks/2.3.0/12): the DECLARED index whose serving tree is absent
     * while the records exist refuses LOUDLY — the silent empty answer was the
     * TME9-class concealment (the folder written by an older build without this index,
     * the renamed index, the hand-removed tree headers: the search answered «nothing»
     * instead of the truth «the index cannot serve»).
     */
    private void failIfDeclaredTreeMissing(final XdStorageClassInfo clInfo, final String indexName)
            throws XdStorageException {
        if (classDataDirExists(clInfo)) {
            // 33 READERR: the A-2 «tree missing» fired while the tree FILE may exist —
            // the references map could not resolve the record's Class-valued id (the
            // class not on this caller's classpath), so the lookup missed. Probe the
            // header file RAW: its read carries the honest per-cause message (the
            // classpath / the parse); only a file that truly cannot be found keeps the
            // original A-2 text.
            final XdStorageException honest = probeTreeFileCause(clInfo, indexName);
            if (honest != null) {
                throw honest;
            }
            throw new XdStorageException("the index '" + indexName + "' of " + clInfo.getClazz().getName()
                    + " is declared but its search tree is missing from the folder while the records"
                    + " exist — the search cannot serve; rebuild the index or re-populate the folder"
                    + " (docs/tasks/2.3.0/12 A-2)");
        }
    }

    /** 33 READERR: the raw header-file probe behind the A-2 check — returns the honest
     *  failure when the file EXISTS but cannot be read (the missing-class family names
     *  the class), null when the file is genuinely absent (the caller keeps A-2). The
     *  scan is TEXTUAL: every quoted class-shaped token goes through the trusted
     *  resolver — the first failure IS the honest cause. */
    private XdStorageException probeTreeFileCause(final XdStorageClassInfo clInfo, final String indexName) {
        final java.nio.file.Path header = treeHeaderFile(new XdStorageBTreeId(clInfo.getClazz(), indexName));
        if (header == null || !java.nio.file.Files.exists(header)) {
            return null;
        }
        final String content;
        try {
            content = new String(java.nio.file.Files.readAllBytes(header),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (final java.io.IOException readFailure) {
            return new XdStorageException("the search tree of '" + indexName + "' cannot be read: "
                    + readFailure.getMessage(), readFailure);
        }
        final java.util.regex.Matcher tokens = java.util.regex.Pattern
                .compile("'([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_$]+)+)'").matcher(content);
        while (tokens.find()) {
            final String candidate = tokens.group(1);
            if (candidate.startsWith("java.")) {
                continue;
            }
            try {
                io.github.xdstorage.utils.XdStorageClassMetadataRegistry.resolveTrusted(candidate);
            } catch (final ClassNotFoundException absent) {
                return new XdStorageException("the class '" + candidate
                        + "' is not on the caller's classpath"
                        + " — the base declares it (MODEL.yaml); open with the application's entity classes "
                        + "on the classpath", absent);
            } catch (final io.github.xdstorage.exceptions.XdStorageTrustBoundaryException foreign) {
                // the tree IS the derivable structure (SEARCH-GUIDE §9.8) — its Class-valued
                // fields copy the data's declarations; an unresolvable token here = the
                // caller's classpath, not the attacker shape (the entity-side trust gate
                // guards the data records themselves).
                return new XdStorageException("the class '" + candidate
                        + "' is not on the caller's classpath"
                        + " — the base declares it (MODEL.yaml); open with the application's entity classes "
                        + "on the classpath", foreign);
            }
        }
        return null; // every token resolves — the miss had another cause, keep A-2
    }

    /**
     * TME10-12 E12 (docs/tasks/2.3.0/08): THE NULL-ELEMENT GUARD. The overloaded null
     * (the designed MVCC invisibility vs the index damage) resolves here: when the
     * class's DATA DIRECTORY is gone from the folder, a search index entry whose record
     * cannot load is NOT skipped silently — the silent null was the TME9-class
     * concealment. The damage shape fails LOUDLY, naming the index, the class and the
     * id. The fine shape (the directory exists, the single record's file missing — a
     * stale entry) stays on the skip+counter path (the documented limitation).
     */
    private void failLoudlyIfRecordsGone(final XdStorageClassInfo clInfo,
                                         final XdStorageSearchIndexRecord record) throws XdStorageException {
        // the same spelling the 62-rebuild walk uses: the class journal dir's parent =
        // the class's data directory
        final String journalDir = String.valueOf(services.getNamingService().toFileName(
                services.getNamingService().getDataClassJournalDir(clInfo.getClazz()), clInfo.getClazz()));
        final java.io.File dataClassDir = new java.io.File(journalDir).getParentFile();
        if (dataClassDir == null || !dataClassDir.isDirectory()) {
            throw new XdStorageException("search index entry for id " + record.getId() + " of "
                    + clInfo.getClazz().getName() + " points at a record that does not exist: the class's "
                    + "data directory is gone from the folder while the search index still lists the "
                    + "record — restore the records or rebuild the index (docs/tasks/2.3.0/08 E12)");
        }
    }

    /**
     * FP-1b: the visibility read behind every shaped/count match — reads the object behind an
     * index record in the current transaction's snapshot, or returns null when the record is
     * not visible (a concurrent commit landed after the tx began). Failures mark the
     * transaction rollback-only, exactly like the legacy fetch tail.
     */
    private Object fetchVisible(final XdStoragePolicy policy, final XdStorageClassInfo clInfo,
                                final XdStorageSearchIndexRecord record, final XdStorageTransaction transaction) throws
                                        XdStorageException {
        final Object objectId = record.getId();
        try {
            if (policy == XdStoragePolicy.StoreAsClassObjects) {
                final IXdStorageDaoResource resource = services.getResourcesManager().lockResource(record
                        .getResourceId(), clInfo, transaction);
                return resource.read(objectId, transaction);
            } else if (policy == XdStoragePolicy.StoreAsSingleObject) {
                final IXdStorageDaoResource resource = services.getResourcesManager().lockObjectResource(clInfo,
                        objectId, transaction);
                return resource.read(objectId, transaction);
            }
            return null;
        } catch (final XdStorageException e) {
            // RBCAUSE: the search-read failure is the first-cause descriptor of the mark
            transaction.markRollbackOnly("search-read failure of " + clInfo.getClazz().getSimpleName(), e);
            throw new XdStorageRuntimeException(e);
        }
    }

    private <T> void handleNotEqualsPrimaryCriterions(final XdStorageTransaction transaction, final XdStorageClassInfo
            clInfo,
                                                      final XdStorageSearchIndex index, final XdStoragePolicy policy,
                                                      final Map<Object, T> result, final
                                                              List<XdStoragePair<IXdStoragePrimaryCriterion,
                                                              IXdStorageCriterion>> notEquals)
            throws XdStorageException {
        final IXdStorageSearchIndexDaoResource resource = services.getResourcesManager().lockSearchIndexResource(clInfo,
                index.getName(), transaction);
        resource.watch(transaction, new IXdStorageWatcher<XdStorageSearchIndexRecord>() {
            @Override
            public void watch(final XdStorageSearchIndexRecord object) {
                for (final XdStoragePair<IXdStoragePrimaryCriterion, IXdStorageCriterion> pair : notEquals) {
                    final IXdStoragePrimaryCriterion primaryCriterion = pair.a;
                    final IXdStorageCriterion criterion = pair.b;

                    if (primaryCriterion != null && !primaryCriterion.passed(object)) {
                        continue;
                    }
                    if (criterion == null || criterion.passed(object)) {
                        try {
                            final Object objectId = object.getId();
                            if (policy == XdStoragePolicy.StoreAsClassObjects) {
                                final IXdStorageDaoResource resource = services.getResourcesManager()
                                        .lockResource(object.getResourceId(), clInfo, transaction);
                                result.put(objectId, (T) resource.read(objectId, transaction));
                                break;
                            } else if (policy == XdStoragePolicy.StoreAsSingleObject) {
                                final IXdStorageDaoResource resource = services.getResourcesManager()
                                        .lockObjectResource(clInfo, objectId, transaction);
                                result.put(objectId, (T) resource.read(objectId, transaction));
                                break;
                            }
                        } catch (final XdStorageException e) {
                            throw new XdStorageRuntimeException(e);
                        }
                    }
                }
            }
        });
    }

    private <T> void handleEqualsPrimaryCriterion(final XdStorageTransaction transaction, final XdStorageClassInfo
            clInfo,
                                                  final XdStoragePolicy policy, final Map<Object, T> result,
                                                  final IXdStorage storage, final XdStorageBTree tree,
                                                  final IXdStoragePrimaryCriterion primaryCriterion,
                                                  final IXdStorageCriterion criterion) throws XdStorageException {

        final XdStorageSearchIndexKey key = new XdStorageSearchIndexKey(primaryCriterion.getValue(), null,
                XdStorageSearchIndexOperationType.Search);
        final List<Object> records = tree.find(key, storage, transaction);
        records.stream().forEach(rec -> {
            final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) rec;
            if (criterion == null || criterion.passed(record)) {
                final Object objectId = record.getId();
                try {
                    if (policy == XdStoragePolicy.StoreAsClassObjects) {
                        final IXdStorageDaoResource resource = services.getResourcesManager().lockResource(record
                                .getResourceId(), clInfo, transaction);
                        result.put(objectId, (T) resource.read(objectId, transaction));
                    } else if (policy == XdStoragePolicy.StoreAsSingleObject) {
                        final IXdStorageDaoResource resource = services.getResourcesManager().lockObjectResource(clInfo,
                                objectId, transaction);
                        result.put(objectId, (T) resource.read(objectId, transaction));
                    }
                } catch (final XdStorageException e) {
                    // RBCAUSE: the search-read failure is the first-cause descriptor of the mark
                    transaction.markRollbackOnly("search-read failure of " + clInfo.getClazz().getSimpleName(), e);
                    throw new XdStorageRuntimeException(e);
                }
            }
        });
    }
}
