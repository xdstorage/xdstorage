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

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.btree.IXdStorageBTreeViewer;
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.resource.IXdStorageInternalListener;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.resource.XdStorageAbstractResourcesManager;
import io.github.xdstorage.resource.XdStorageObjectChange;
import io.github.xdstorage.search.data.XdStorageSearchKeyIndexRecord;
import io.github.xdstorage.search.data.XdStorageSearchIndexRecord;
import io.github.xdstorage.search.key.XdStorageSearchIndexKey;
import io.github.xdstorage.search.key.XdStorageSearchIndexOperationType;
import io.github.xdstorage.serialization.IXdStorageIOFactory;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.resource.IXdStorageJournalCheckpoint;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransactionResourceChanges;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One persisted search-index resource: the transactional owner of an index's B+tree pair —
 * the search tree keyed by the composite {@code XdStorageSearchIndexKey} (PRIMARY value +
 * object id) and the address key tree keyed by object id. Lazily creates both trees inside
 * the caller's transaction on first insert, keeps them in step with entity changes
 * (in-place entry rewrite when the PRIMARY value is unchanged, delete+insert when it
 * moves), tolerates absent entries on delete, and streams the whole index for scans.
 * Search-index resources carry no data of their own — the persisted payload lives in the
 * trees, so every phase-2/rollback hook is a no-op.
 *
 * <p>Engine-internal — not part of the public API. One instance serves many concurrent
 * transactions: per-record work runs in the caller's transaction context, tree creation
 * is guarded by an internal lock, and the commit lifecycle is inherited from the
 * resource-object contract.</p>
 */
public class XdStorageSearchIndexResource implements IXdStorageSearchIndexResourceObject,
        IXdStorageSearchIndexDaoResource, IXdStorageJournalCheckpoint {

    private static final Logger log = LoggerFactory.getLogger(XdStorageSearchIndexResource.class);

    /** The engine's service locator (storage, canonical instances registry). */
    protected final XdStorageServicesLocator services;

    /** The resources manager that issued this resource and owns its lifecycle. */
    protected final XdStorageAbstractResourcesManager manager;

    /** The declared index name this resource persists (the B+tree id's index part). */
    protected final String indexName;

    /** The storage-wide unique resource id of this index resource. */
    protected final Object resourceId;

    // W-4b (docs/tasks/2.1.0/49): search-index journal support
    /** Whether this resource uses the O(delta) journal write path (default OFF → soak → flip). */
    private final boolean searchIndexJournal;

    /** The search-index commit journal file path (created when journal is enabled). */
    private java.nio.file.Path searchIndexJournalFile;

    /** JRNLNAME: older-named search-index journals present at resolution (replay sources / superseded twins). */
    private java.util.List<java.nio.file.Path> supersededSearchIndexJournals;

    /** The journal size-threshold for open-time checkpoint (16 MB default). */
    private final long searchIndexJournalCheckpointBytes;

    /** Whether this resource has been prepared (loaded from disk and replayed). */
    private final java.util.concurrent.atomic.AtomicBoolean prepared = new java.util.concurrent.atomic
            .AtomicBoolean(false);

    /** Reentrant lock guarding prepare/commit against concurrent access. */
    private final java.util.concurrent.locks.Lock journalLock = new java.util.concurrent.locks.ReentrantLock();

    /** The search-tree B+Tree instance (canonical instance loaded from disk at open). */
    private XdStorageBTree searchTree;

    /** The key-tree B+Tree instance (canonical instance loaded from disk at open). */
    private XdStorageBTree keyTree;

    /** Class metadata of the indexed entity class (its declared indexes and id field). */
    protected final XdStorageClassInfo objectClInfo;

    /** Class metadata of the key-tree record type the resource persists. */
    protected final XdStorageClassInfo clInfo;

    /** The id field of the key-tree record type. */
    protected final XdStorageObjectIdField idField;

    /**
     * Creates the resource for one declared index of one entity class.
     * Resolves the commit-journal file when search-index journaling is enabled.
     *
     * @param services     the engine's service locator
     * @param manager      the resources manager issuing this resource
     * @param indexName    the declared index name this resource persists
     * @param resourceId   the storage-wide unique resource id
     * @param objectClInfo the metadata of the indexed entity class
     * @param factory      the serialization factory for the record reader/writer
     */
    public XdStorageSearchIndexResource(final XdStorageServicesLocator services,
                                        final XdStorageAbstractResourcesManager manager,
                                        final String indexName, final Object resourceId,
                                        final XdStorageClassInfo objectClInfo, final IXdStorageIOFactory factory) {
        this.services = services;
        this.manager = manager;
        this.indexName = indexName;
        this.resourceId = resourceId;
        this.objectClInfo = objectClInfo;
        this.clInfo = XdStorageObjectUtils.getClassInfo(XdStorageSearchKeyIndexRecord.class);
        this.idField = clInfo.getIdField();
        // W-4b: enable journal if the storage config permits (default OFF — soak → flip)
        final io.github.xdstorage.XdStorageConfig storageConfig = services.getStorageConfig();
        this.searchIndexJournal = storageConfig != null && storageConfig.isSearchIndexJournalWrites();
        this.searchIndexJournalCheckpointBytes = storageConfig != null
                ? storageConfig.getJournalCheckpointBytes()
                : 16L * 1024 * 1024;  // 16 MB default
        // JRNLNAME: search-index journals live in the indexes/ subdirectory (same as the base);
        // legacy resolutions are also supported (stacked + sibling spellings)
        this.supersededSearchIndexJournals = java.util.Collections.emptyList();
        if (searchIndexJournal) {
            final io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal.Resolution resolution =
                    io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal.resolveForIndexBase(
                            getFileName(), services.getNamingService() == null ? null
                                    : services.getNamingService().toFileName(
                                            services.getNamingService().getDataClassJournalDir(objectClInfo
                                                    .getClazz()), objectClInfo.getClazz()));
            this.searchIndexJournalFile = resolution.file;
            this.supersededSearchIndexJournals = resolution.superseded;
        } else {
            this.searchIndexJournalFile = null;
        }
    }

    @Override
    public Object getResourceId() {
        return resourceId;
    }

    @Override
    public Class<?> getObjectsClass() {
        return clInfo.getClazz();
    }

    /**
     * Returns 0 — the search-index resource holds no records of its own; the persisted
     * payload lives in the B+tree pairs (search tree keyed by composite key and address
     * key tree keyed by object id) that this resource manages. The resource is a
     * transactional facade over those trees.
     *
     * @return {@code 0} — no records of this resource type are stored here
     */
    @Override
    public long getObjectsCount() {
        return 0;
    }

    @Override
    public boolean hasChanges(final XdStorageTransaction transaction) throws XdStorageException {
        return false;
    }

    /**
     * The backing file name of this index resource: the recorded id resolved against the
     * OPEN folder (PORTREL — the anchor join / the legacy tail cut). The index file is
     * named by the INDEXED class's directory — that class is the legacy cut boundary
     * (the base {@code clInfo} here is the search-record class).
     *
     * @return the resource's file name
     */
    public String getFileName() {
        // PORTREL: the anchor join / the legacy tail cut; the index file is named by the
        // INDEXED class's directory — that class is the legacy cut boundary (the base
        // clInfo here is the search-record class)
        return io.github.xdstorage.resource.XdStorageResourceNamingService.resolveRecordedFileName(
                services.getNamingService(), resourceId,
                objectClInfo == null ? null : objectClInfo.getClazz());
    }

    /**
     * Prepares the resource for use: if search-index journal is enabled,
     * loads the B+Tree pair from the canonical registry (creating empty trees
     * if none exist), replays the search-index journal against them, and
     * applies the open-time size-threshold checkpoint. The trees are then
     * ready for normal operation — inserts, updates, deletes go to the
     * canonical tree and are journaled.
     *
     * @throws XdStorageException when the journal cannot be replayed
     * @throws XdStorageException when tree persistence fails
     */
    public void prepare(final XdStorageTransaction transaction)
            throws XdStorageException {
        if (prepared.get()) {
            return;
        }

        if (!searchIndexJournal) {
            prepared.set(true);
            return;
        }

        try {
            if (!journalLock.tryLock(30, java.util.concurrent.TimeUnit.SECONDS)) {
                log.warn("search-index resource {} prepare: lock timeout — prepared will be lazy",
                        getFileName());
                return;
            }
        } catch (final java.lang.InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new XdStorageException("search-index resource " + resourceId + " prepare interrupted",
                    e);
        }

        try {
            if (prepared.get()) {
                return;
            }

            final IXdStorage storage = services.getStorage();
            final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);
            final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), "key_" + indexName);

            // TASK 18 (the reload-aware creation): the fresh JVM registry = empty,
            // but the PERSISTED tree may exist (the previous session committed it
            // with the index inserts) — the blind create+save = the whole-tree
            // INSERT into the occupied id = the FCW («concurrent modification
            // one object of class XdStorageBTree», the C3 flip attempt
            // 2026-12-29). The load-first: the persisted tree = reloaded as the
            // canonical; only the truly-absent = the fresh create + the persist.
            searchTree = (XdStorageBTree) services.getCanonicalInstances().get(XdStorageBTree.class, searchBTreeId);
            if (searchTree == null) {
                searchTree = (XdStorageBTree) storage.load(XdStorageBTree.class,
                        searchBTreeId, transaction);
            }
            if (searchTree == null) {
                searchTree = new XdStorageBTree(searchBTreeId, false,
                        objectClInfo.getIndexes().get(indexName).getIndexFillingValue());
                // Persist the empty tree to disk so it survives a shutdown
                storage.save(searchTree, transaction);
            }
            services.getCanonicalInstances().register(XdStorageBTree.class, searchBTreeId, searchTree);

            // Create or load the key tree (canonical instance) — the same
            // reload-aware creation as the search tree above
            keyTree = (XdStorageBTree) services.getCanonicalInstances().get(XdStorageBTree.class, keyBTreeId);
            if (keyTree == null) {
                keyTree = (XdStorageBTree) storage.load(XdStorageBTree.class,
                        keyBTreeId, transaction);
            }
            if (keyTree == null) {
                keyTree = new XdStorageBTree(keyBTreeId, false,
                        objectClInfo.getIndexes().get(indexName).getIndexFillingValue());
                storage.save(keyTree, transaction);
            }
            services.getCanonicalInstances().register(XdStorageBTree.class, keyBTreeId, keyTree);

            // Replay the search-index journal into the live trees
            replaySearchIndexJournal(storage);

            prepared.set(true);
        } finally {
            journalLock.unlock();
        }
    }

    /**
     * W-4b: recovery replay of the search-index journal against the live
     * canonical B+Tree pair. ADDKEY records insert, DELKEY records delete.
     * The replay is idempotent (the tree's own insert/delete handles
     * duplicates silently).
     *
     * @throws XdStorageException when the journal cannot be read
     * @throws XdStorageException when tree I/O fails
     */
    private void replaySearchIndexJournal(final IXdStorage storage)
            throws XdStorageException {
        // 31-IDXCONC (the fold-window mitigation, 2026-12-18): the WRITER folds
        // (settles/checkpoints) the search-index journal by the atomic replace —
        // but the MOUNT's cached path can catch the transient window (the entry
        // replaced/renamed mid-read) and fail the read. The fold = fast: the
        // MOUNT (read-only) retries a few times before the loud refusal — the
        // false «cannot be replayed» (the 48- IDXJREPLAY CI finding) disappears.
        final boolean mount = services.getStorageConfig() != null
                && services.getStorageConfig().isReadOnlyMount();
        final int attempts = mount ? 3 : 1;
        java.io.IOException last = null;
        for (int attempt = 0; attempt < attempts; attempt++) {
            try {
                replaySearchIndexJournalOnce(storage);
                return;
            } catch (final java.io.IOException readFailure) {
                last = readFailure;
                if (mount && attempt + 1 < attempts) {
                    log.warn("search-index resource {} journal read failed ({}; the writer fold window?) "
                            + "— the mount retry {}/{}", getFileName(), readFailure.getMessage(),
                            attempt + 2, attempts);
                    try {
                        Thread.sleep(100);
                    } catch (final InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new XdStorageException("interrupted during the journal retry", ie);
                    }
                }
            }
        }
        throw new XdStorageException("search-index journal of resource " + resourceId
                + " cannot be replayed", last);
    }

    /** The single replay pass (the retry body — see replaySearchIndexJournal). */
    private void replaySearchIndexJournalOnce(final IXdStorage storage)
            throws java.io.IOException, XdStorageException {
        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);
        final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), "key_" + indexName);

        if (searchIndexJournalFile == null) {
            return;  // journal disabled
        }

        try {
            final List<io.github.xdstorage.serialization.XdStorageSearchIndexJournalRecord> records =
                    io.github.xdstorage.serialization.search.XdStorageSearchIndexJournal
                            .readForReplay(searchIndexJournalFile);

            int addCount = 0, delCount = 0, treeMissCount = 0;
            for (final io.github.xdstorage.serialization.XdStorageSearchIndexJournalRecord rec : records) {
                XdStorageBTree target = null;

                if (searchBTreeId.toString().equals(rec.treeId)) {
                    target = searchTree;
                } else if (keyBTreeId.toString().equals(rec.treeId)) {
                    target = keyTree;
                }

                if (target == null) {
                    treeMissCount++;
                    continue;  // record belongs to an unknown tree — skip
                }

                if (rec.isAddKey()) {
                    final XdStorageSearchIndexKey key = new XdStorageSearchIndexKey(
                            rec.key, rec.objectId,
                            io.github.xdstorage.search.key.XdStorageSearchIndexOperationType.Insert);
                    target.insert(key, new io.github.xdstorage.search.data.XdStorageSearchKeyIndexRecord(
                            rec.objectId, rec.key), storage, null);
                    addCount++;
                } else if (rec.isDelKey()) {
                    final XdStorageSearchIndexKey key = new XdStorageSearchIndexKey(
                            rec.key, rec.objectId,
                            io.github.xdstorage.search.key.XdStorageSearchIndexOperationType.Delete);
                    target.delete(key, storage, null);
                    delCount++;
                }
            }

            if (addCount > 0 || delCount > 0) {
                log.debug("search-index resource {} replayed journal: {} ADDKEY, {} DELKEY ({} tree-miss)",
                        getFileName(), addCount, delCount, treeMissCount);
            }

            // JRNLNAME: settle after replay — migrate legacy namings into the canonical same-dir location
            if (!supersededSearchIndexJournals.isEmpty()) {
                try {
                    final Path settleTarget = io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal
                            .dataJournalFileFor(getFileName(),
                                    services.getNamingService() == null ? null
                                            : services.getNamingService().toFileName(
                                                    services.getNamingService().getDataClassJournalDir(objectClInfo
                                                            .getClazz()), objectClInfo.getClazz()));
                    final Path settled = settleTarget == null
                            ? io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal
                                    .searchIndexJournalSettleAfterReplay(searchIndexJournalFile,
                                            supersededSearchIndexJournals, getFileName())
                            : io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal
                                    .settleAfterReplay(searchIndexJournalFile, supersededSearchIndexJournals,
                                            settleTarget);
                    this.searchIndexJournalFile = settled;
                } catch (final java.io.IOException e) {
                    log.warn("search-index journal settle-after-replay failed for {}: {} (safe: replay is idempotent)",
                            getFileName(), e.getMessage());
                }
            }

            // W-4c (task 48): open-time guard — silently checkpoint if too big
            checkpointSearchIndexJournalIfTooBig();

        } catch (final java.io.IOException e) {
            throw e;   // the wrapper's retry loop classifies (the fold-window retry)
        }
    }

    /**
     * W-4c (task 48): open-time guard — silently checkpoints the search-index
     * journal if it exceeds the threshold after replay. No WARN per task spec.
     */
    private void checkpointSearchIndexJournalIfTooBig() {
        if (searchIndexJournalFile == null) {
            return;
        }
        try {
            final long size = java.nio.file.Files.size(searchIndexJournalFile);
            if (size >= searchIndexJournalCheckpointBytes) {
                log.debug("search-index resource {} open-time guard: journal {} bytes > {} threshold — silent " +
                        "checkpoint",
                        getFileName(), size, searchIndexJournalCheckpointBytes);
                checkpointSearchIndexJournal();
            }
        } catch (final java.io.IOException e) {
            log.warn("search-index resource {} open-time guard checkpoint failed (safe: journal replays at next " +
                    "open): {}",
                    getFileName(), e.getMessage());
        }
    }

    /**
     * W-4c (task 48): shutdown checkpoint — full tree rewrite + journal reset.
     */
    private void checkpointSearchIndexJournal() {
        if (searchIndexJournalFile == null) {
            return;
        }
        try {
            log.info("search-index resource {} shutdown checkpoint: full tree rewrite + journal reset",
                    getFileName());
            // Write empty trees to disk (clears the data)
            if (searchTree != null) {
                try {
                    services.getStorage().save(searchTree, null);
                } catch (final XdStorageException e) {
                    log.warn("search-index resource {} shutdown checkpoint tree save failed (safe): {}",
                            getFileName(), e.getMessage());
                }
            }
            if (keyTree != null) {
                try {
                    services.getStorage().save(keyTree, null);
                } catch (final XdStorageException e) {
                    log.warn("search-index resource {} shutdown checkpoint tree save failed (safe): {}",
                            getFileName(), e.getMessage());
                }
            }
            // Delete the journal file
            java.nio.file.Files.deleteIfExists(searchIndexJournalFile);
        } catch (final java.io.IOException e) {
            log.warn("search-index resource {} shutdown checkpoint failed (safe: journal replays at next open): {}",
                    getFileName(), e.getMessage());
        }
    }

    /**
     * W-4b: commit phase-1 for the search-index journal.
     * The journal is written directly in the insert/update/delete methods
     * (which are called from the engine's commit protocol). This method
     * is a no-op placeholder for the resource contract.
     */
    @Override
    public void performFirstPhaseCommit(final XdStorageTransaction transaction,
                                        final XdStorageTransactionResourceChanges record)
            throws XdStorageException {
        // no-op — journal is written in insert/update/delete methods
    }

    @Override
    public void performSecondPhaseCommit(final XdStorageTransaction transaction, final
            XdStorageTransactionResourceChanges record) throws XdStorageException {
        // do nothing
    }

    @Override
    public void rollbackPerformingFirstPhaseCommit(final XdStorageTransaction transaction, final
            Collection<XdStorageObjectChange> changes) throws XdStorageException {
        // do nothing
    }

    @Override
    public void rollback(final XdStorageTransaction transaction) throws XdStorageException {
        // do nothing
    }

    /**
     * W-4c (task 48): shutdown checkpoint for the search-index journal.
     * Best-effort: deletes the journal file. The tree data is already
     * persisted via the normal save path. Never throws.
     */
    @Override
    public boolean checkpointJournalOnShutdown() {
        if (searchIndexJournalFile == null) {
            return false;
        }
        try {
            // Unprepared resource — journal belongs to NEXT open's replay
            if (!prepared.get()) {
                return false;
            }
            // Busy? (live commit in progress) — leave journal for replay
            if (!journalLock.tryLock(5, java.util.concurrent.TimeUnit.SECONDS)) {
                return false;
            }
            try {
                final java.io.File jf = searchIndexJournalFile.toFile();
                if (!jf.exists() || jf.length() == 0) {
                    return false;  // empty journal — nothing to checkpoint
                }
                java.nio.file.Files.deleteIfExists(searchIndexJournalFile);
                log.info("search-index resource {} shutdown checkpoint: journal deleted",
                        getFileName());
                return true;
            } finally {
                journalLock.unlock();
            }
        } catch (final java.io.IOException e) {
            log.warn("search-index resource {} shutdown checkpoint failed (safe: journal replays at next open): {}",
                    getFileName(), e.getMessage());
            return false;
        } catch (final java.lang.InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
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
        manager.releaseResource(this);
    }

    private final Lock createTreeLock = new ReentrantLock();

    @Override
    public void insert(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) object;
        final IXdStorage storage = services.getStorage();

        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);
        final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), "key_" + indexName);

        // Локальное ленивое чтение дерева в рамках текущей транзакции пользователя
        XdStorageBTree tree = storage.load(XdStorageBTree.class, searchBTreeId, transaction);
        // ФАЗА 3B: реестр канонических инстансов — живое дерево могло потерять запись кэша
        // (откат создателя/eviction), но граф остается каноническим: восстанавливаем ссылку
        if (tree == null) {
            tree = (XdStorageBTree) services.getCanonicalInstances().get(XdStorageBTree.class, searchBTreeId);
            if (tree != null) {
                log.warn("search tree {} adopted from the canonical instance registry (cache record lost)",
                        searchBTreeId);
            }
        }

        // =========================================================================
        // КАНОНИЧЕСКОЕ ИСПРАВЛЕНИЕ (Полная ликвидация сторонних потоков и транзакций):
        // Если дерева поиска на диске еще нет, мы инициализируем и сохраняем его
        // СТРОГО в рамках текущей пользовательской транзакции! Никаких Executor и autonomousTx.
        // Блокировка createTreeLock защищает структуру в куче Java от гонок инициализации.
        // =========================================================================
        if (tree == null) {
            createTreeLock.lock();
            try {
                // Повторно проверяем внутри критической секции в контексте текущей транзакции
                tree = storage.load(XdStorageBTree.class, searchBTreeId, transaction);
                if (tree == null) {
                    final XdStorageSearchIndex searchIndex = objectClInfo.getIndexes().get(indexName);
                    log.info("search trees {} and {} created for class {}", searchBTreeId, keyBTreeId, objectClInfo
                            .getClazz().getName());

                    // Создаем и каскадно сохраняем дерево адресации ключей в ТЕКУЩУЮ транзакцию
                    XdStorageBTree subKeyTree = new XdStorageBTree(keyBTreeId, false, searchIndex
                            .getIndexFillingValue());
                    storage.save(subKeyTree, transaction);

                    // Создаем и каскадно сохраняем основное дерево поиска в ТЕКУЩУЮ транзакцию
                    tree = new XdStorageBTree(searchBTreeId, false, searchIndex.getIndexFillingValue());
                    storage.save(tree, transaction);

                    // Обновляем метаданные самого индексного ресурса
                    storage.update(tree, transaction);
                    storage.update(subKeyTree, transaction);
                }
            } finally {
                createTreeLock.unlock();
            }
        }

        // Загружаем дерево ключей адресации в контексте текущей транзакции
        XdStorageBTree keyTree = storage.load(XdStorageBTree.class, keyBTreeId, transaction);
        if (tree == null || keyTree == null) {
            throw new XdStorageException("Сбой инициализации индексной структуры: деревья поиска не найдены");
        }
        restoreSearchKeyTypesIfNeeded(tree, storage, transaction);
        restoreSearchKeyTypesIfNeeded(keyTree, storage, transaction);

        // Идемпотентность: search-insert вызывается на КАЖДОМ save() объекта. Повторная
        // запись уже проиндексированного объекта — no-op (обратная запись в key-дереве есть).
        final List<Object> alreadyIndexed = keyTree.find((Comparable) record.getId(), storage, transaction);
        if (alreadyIndexed != null && !alreadyIndexed.isEmpty()) {
            return;
        }

        final XdStorageSearchKeyIndexRecord hashIndexRecord = new XdStorageSearchKeyIndexRecord(record.getId(), record
                .getPrimaryIndexValue());

        // Атомарно пишем данные в индексы в рамках ЕДИНОЙ транзакции.
        // RECIDENT/R-36 (docs/tasks/2.1.0/47): the entry-lock contention bursts are
        // absorbed INSIDE the btree (the retry wraps only the tree-level entry lock —
        // a clean boundary before any in-place mutation).
        keyTree.insert((Comparable) record.getId(), hashIndexRecord, storage, transaction);
        // R-57: компенсация при откате — keyTree по id записи
        transaction.registerIndexKeyForRollback(keyTree, (Comparable) record.getId());
        final XdStorageSearchIndexKey searchIndexKey = new XdStorageSearchIndexKey(record.getPrimaryIndexValue(), record
                .getId(), XdStorageSearchIndexOperationType.Insert);
        tree.insert(searchIndexKey, XdStorageObjectUtils.getWrappedObjectOrSameObject(record), storage, transaction);
        // R-57: и поисковое дерево по составному ключу
        transaction.registerIndexKeyForRollback(tree, searchIndexKey);
        // W-4b: journal the ADDKEY
        appendSearchIndexJournal(XdStorageSearchIndexOperationType.Insert,
                String.valueOf(record.getPrimaryIndexValue()), String.valueOf(record.getId()));
    }

    public void update(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) object;

        final IXdStorage storage = services.getStorage();

        final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), "key_" + indexName);

        // Fail-safe загрузка дерева ключей
        XdStorageBTree keyTree = storage.load(XdStorageBTree.class, keyBTreeId, transaction);
        if (keyTree == null) {
            // =========================================================================
            // ИНФРАСТРУКТУРНЫЙ МОСТ: Если MVCC-барьер скрыл глобальное дерево индексов,
            // загружаем его без транзакционного паспорта напрямую с диска, чтобы спасти Писателя!
            // =========================================================================
            keyTree = storage.load(XdStorageBTree.class, keyBTreeId);
        }
        if (keyTree == null) {
            // ФАЗА 3B: реестр канонических инстансов — живое дерево могло потерять запись кэша
            // (откат создателя/eviction); граф остается каноническим — восстанавливаем ссылку.
            keyTree = (XdStorageBTree) services.getCanonicalInstances().get(XdStorageBTree.class, keyBTreeId);
            if (keyTree != null) {
                log.warn("search key tree {} adopted from the canonical instance registry (cache record lost)",
                        keyBTreeId);
            }
        }
        if (keyTree == null) {
            throw new XdStorageException("object with id " + record.getId() + " does not exists");
        }

        final List<Object> findResult = keyTree.find((Comparable) record.getId(), storage, transaction);
        if (findResult == null || findResult.isEmpty()) {
            throw new XdStorageException("object with id " + record.getId() + " does not exists in index keys");
        }

        final XdStorageSearchKeyIndexRecord oldHashIndexRecord = (XdStorageSearchKeyIndexRecord) findResult.get(0);
        final Object oldPrimaryFieldValue = oldHashIndexRecord.getValue(), newPrimaryFieldValue = record
                .getPrimaryIndexValue();

        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);

        // Fail-safe загрузка основного дерева поиска
        XdStorageBTree tree = storage.load(XdStorageBTree.class, searchBTreeId, transaction);
        if (tree == null) {
            tree = storage.load(XdStorageBTree.class, searchBTreeId); // Загружаем глобальный мета-объект напрямую
        }
        if (tree == null) {
            // ФАЗА 3B: реестр канонических инстансов — живое дерево могло потерять запись кэша
            // (откат создателя/eviction); граф остается каноническим — восстанавливаем ссылку.
            tree = (XdStorageBTree) services.getCanonicalInstances().get(XdStorageBTree.class, searchBTreeId);
            if (tree != null) {
                log.warn("search tree {} adopted from the canonical instance registry (cache record lost)",
                        searchBTreeId);
            }
        }
        if (tree == null) {
            throw new XdStorageException("object with id " + record.getId() + " does not exists");
        }
        restoreSearchKeyTypesIfNeeded(keyTree, storage, transaction);
        restoreSearchKeyTypesIfNeeded(tree, storage, transaction);

        if ((oldPrimaryFieldValue == null && newPrimaryFieldValue == null)
                || (oldPrimaryFieldValue != null && oldPrimaryFieldValue.equals(newPrimaryFieldValue))) {
            final XdStorageSearchIndexKey searchIndexKey = new XdStorageSearchIndexKey(oldHashIndexRecord.getValue(),
                    oldHashIndexRecord.getObjectId(), XdStorageSearchIndexOperationType.Update);
            tree.update(searchIndexKey, record, storage, transaction);
        } else {
            final XdStorageSearchKeyIndexRecord newHashIndexRecord = new XdStorageSearchKeyIndexRecord(record.getId(),
                    record.getPrimaryIndexValue());

            // КАНОНИЧЕСКОЕ ИСПРАВЛЕНИЕ (покрыто тестами переименования): ключ key-дерева - ид объекта
            // (Comparable), а НЕ XdStorageSearchIndexKey. Прежний каст бросал ClassCastException на
            // КАЖДОМ update со сменой первичного значения (переименование), ломая перенос ключа.
            keyTree.update((Comparable) record.getId(), newHashIndexRecord, storage, transaction);

            final XdStorageSearchIndexKey searchIndexKeyToDelete = new XdStorageSearchIndexKey(oldHashIndexRecord
                    .getValue(), oldHashIndexRecord.getObjectId(), XdStorageSearchIndexOperationType.Delete);
            // TMEFIX 82 E3: the OLD search key = the DELETE compensation (the rollback
            // RE-INSERTS the old key → the record). The old registerIndexKeyForRollback
            // routed it to the insert-compensation list whose rollback DELETES the key —
            // a no-op (the key was already deleted by the update), so the rollback never
            // restored the old value's index entry (the filed E3 shape).
            transaction.registerIndexKeyDeleteForRollback(tree, searchIndexKeyToDelete, record);
            tree.delete(searchIndexKeyToDelete, storage, transaction);
            final XdStorageSearchIndexKey searchIndexKeyToInsert = new XdStorageSearchIndexKey(newHashIndexRecord
                    .getValue(), newHashIndexRecord.getObjectId(), XdStorageSearchIndexOperationType.Insert);
            // R-57 + TMEFIX 82 E3: the new key = the INSERT compensation (the rollback
            // DELETES the new key — the undo of the insert). This registration is correct.
            transaction.registerIndexKeyForRollback(tree, searchIndexKeyToInsert);
            tree.insert(searchIndexKeyToInsert, record, storage, transaction);
        }
        // W-4b: journal the update (DELKEY old + ADDKEY new)
        appendSearchIndexJournal(XdStorageSearchIndexOperationType.Delete,
                String.valueOf(oldHashIndexRecord.getValue()), String.valueOf(oldHashIndexRecord.getObjectId()));
        appendSearchIndexJournal(XdStorageSearchIndexOperationType.Insert,
                String.valueOf(record.getPrimaryIndexValue()), String.valueOf(record.getId()));
    }

    @Override
    public void delete(final Object object, final XdStorageTransaction transaction) throws XdStorageException {

        final XdStorageSearchIndexRecord record = (XdStorageSearchIndexRecord) object;

        final IXdStorage storage = services.getStorage();

        final XdStorageBTreeId keyBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), "key_" + indexName);

        XdStorageBTree keyTree = storage.load(XdStorageBTree.class, keyBTreeId, transaction);
        if (keyTree == null) {
            keyTree = storage.load(XdStorageBTree.class, keyBTreeId);
        }
        if (keyTree == null) {
            return;
        }

        restoreSearchKeyTypesIfNeeded(keyTree, storage, transaction);

        final List<Object> findResult = keyTree.find((Comparable) record.getId(), storage, transaction);
        if (findResult.isEmpty()) {
            return;
        }

        final XdStorageSearchKeyIndexRecord oldHashIndexRecord = (XdStorageSearchKeyIndexRecord) findResult.get(0);
        // TMEFIX 82 E4: the DELETE compensation — the rollback RE-INSERTS the id → the
        // record into the keyTree (the old registerIndexKeyForRollback routed the id to
        // the insert-compensation list, whose rollback DELETES it — the undo-of-insert
        // semantics applied to a deletion left the keyTree without the id after every
        // rolled-back delete)
        transaction.registerIndexKeyDeleteForRollback(keyTree, (Comparable) record.getId(),
                oldHashIndexRecord);
        keyTree.delete((Comparable) record.getId(), storage, transaction);

        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);

        XdStorageBTree tree = storage.load(XdStorageBTree.class, searchBTreeId, transaction);
        if (tree == null) {
            tree = storage.load(XdStorageBTree.class, searchBTreeId); // Инфраструктурный фолбэк-запрос
        }
        if (tree == null) {
            return;
        }
        restoreSearchKeyTypesIfNeeded(tree, storage, transaction);

        final XdStorageSearchIndexKey searchIndexKey = new XdStorageSearchIndexKey(oldHashIndexRecord.getValue(),
                oldHashIndexRecord.getObjectId(), XdStorageSearchIndexOperationType.Insert);
        // TMEFIX 82 E4: the search-tree composite key DELETE compensation — the rollback
        // re-inserts (value, objectId) → the record into the search tree (never registered
        // before: the search tree's delete was un-compensated, so a rolled-back delete
        // left the search index without the entry while the key tree was restored)
        transaction.registerIndexKeyDeleteForRollback(tree, searchIndexKey, record);
        // MASSFILL (the purge family): the search tree and the key tree can diverge under
        // torn-fill rollbacks (the R-57 compensations are per-tree). The delete's GOAL is
        // the composite key's absence — "does not exists" means the goal already holds.
        // Absorb instead of failing the caller's per-element recovery (a skipped subtree
        // used to leave live children under deleted parents — a guaranteed FK veto).
        try {
            tree.delete(searchIndexKey, storage, transaction);
        } catch (final XdStorageException absent) {
            if (absent.getMessage() == null || !absent.getMessage().contains("does not exists")) {
                throw absent;
            }
            log.warn("search tree composite key already absent for {}#{} — absorbed (the goal state holds)",
                    objectClInfo.getClazz().getSimpleName(), record.getId());
            return;
        }
        // R-57: компенсация при откате — search tree по составному ключу (registered AFTER
        // the successful delete: an absorbed delete has nothing to compensate)
        transaction.registerIndexKeyForRollback(tree, searchIndexKey);
        // W-4b: journal the DELKEY (search tree)
        appendSearchIndexJournal(XdStorageSearchIndexOperationType.Delete,
                String.valueOf(oldHashIndexRecord.getValue()), String.valueOf(oldHashIndexRecord.getObjectId()));
    }

    public <T> void watch(final XdStorageTransaction transaction, final IXdStorageWatcher<T> watcher) throws
            XdStorageException {
        final IXdStorage storage = services.getStorage();

        final XdStorageBTreeId searchBTreeId = new XdStorageBTreeId(objectClInfo.getClazz(), indexName);

        final XdStorageBTree tree = storage.load(XdStorageBTree.class, searchBTreeId, transaction);
        if (tree != null) {
            tree.read(storage, transaction, new IXdStorageBTreeViewer() {
                @Override
                public void look(Comparable comparable, Object value) throws XdStorageException {

                    watcher.watch((T) value);
                }
            });
        }
    }

    @Override
    public IXdStorageSearchIndexDaoResource getDao() {
        return this;
    }

    // W-4b: append a search-index journal record (ADDKEY/DELKEY) to the journal file
    private void appendSearchIndexJournal(final XdStorageSearchIndexOperationType op,
                                          final String key, final String objectId) {
        if (!searchIndexJournal || searchIndexJournalFile == null) {
            return;
        }
        try {
            if (!journalLock.tryLock(10, java.util.concurrent.TimeUnit.SECONDS)) {
                log.warn("search-index resource {} journal append timed out (live commit in progress), skipping " +
                        "journal",
                        getFileName());
                return;
            }
            try {
                final java.util.List<io.github.xdstorage.serialization.XdStorageSearchIndexJournalRecord> records =
                        java.util.Collections.singletonList(
                                new io.github.xdstorage.serialization.XdStorageSearchIndexJournalRecord(
                                        -1, getFileName(), op.name(), key, objectId));
                // SRCHJNL (docs/tasks/2.2.0/48): the journal honors durableWrites like
                // the main journals — the search-index guarantee stated in the EMBEDDING
                // durability matrix
                io.github.xdstorage.serialization.search.XdStorageSearchIndexJournal.append(
                        searchIndexJournalFile, -1, records,
                        services.getStorageConfig().isJournalFsync());
            } finally {
                journalLock.unlock();
            }
        } catch (final java.lang.InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("search-index resource {} journal append interrupted (safe: tree was mutated)",
                    getFileName());
        } catch (final java.io.IOException e) {
            log.warn("search-index resource {} journal append failed (safe: tree was mutated): {}",
                    getFileName(), e.getMessage());
        }
    }

    /**
     * BUG-E (docs/tasks/2.1.0/18): the resource's OWN tree instances (insert/update/delete/
     * watch load them independently of the search manager) need the same one-time key-type
     * restore after a reopen — otherwise the first DELETE/INSERT seek on a numeric search
     * index crashes on raw-String persisted keys. The CAS once-guard lives on the tree
     * instance, so duplicate invocations across instances converge on the canonical nodes.
     */
    private void restoreSearchKeyTypesIfNeeded(final XdStorageBTree tree, final IXdStorage storage,
                                               final XdStorageTransaction transaction)
            throws XdStorageException {
        final XdStorageSearchIndex searchIndex = objectClInfo.getIndexes().get(indexName);
        if (searchIndex == null || searchIndex.getPrimaryField() == null) {
            return;
        }
        tree.restoreSearchKeyTypes(
                io.github.xdstorage.utils.XdStorageKeyTypeRestore.searchEntryRestorer(
                        searchIndex.getPrimaryField().field.getType(),
                        objectClInfo.getIdField().field.getType()),
                storage, transaction);
    }

    @Override
    public void registerListener(IXdStorageInternalListener listener, IXdStorageTransaction transaction) {
        // do nothing
    }
}
