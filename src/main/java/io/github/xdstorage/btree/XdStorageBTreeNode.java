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

package io.github.xdstorage.btree;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.exceptions.XdStorageConnectionException;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.lock.XdStorageReadWriteLock;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One node of a {@code XdStorageBTree} — and one file on disk (persisted with
 * {@code StoreAsSingleObject}). A leaf stores parallel lists of keys and records; an
 * internal node stores separator keys and child links (children == keys + 1); every node
 * keeps a next pointer stitching the ordered leaf chain that scans walk. The tree's fill
 * factor {@code t} bounds a node's occupancy ([t-1 .. 2t-1] keys): insertions split
 * overfilled nodes bottom-up, deletions borrow from a sibling or merge with one when a leaf
 * drops below the minimum, and a collapsed root hands the tree to its single child.
 *
 * <p>Thread safety: every node carries its own read/write lock. Structural mutations run
 * under write locks captured along the ancestor path by a non-blocking try-deep protocol
 * (a busy path aborts the attempt; the tree-level operation retries with a bounded budget);
 * readers couple read locks hand-over-hand and snapshot the key/record lists under the
 * lists' monitors. The same monitors exclude the disk serializer from concurrent list
 * mutation (synchronized-list wrappers, R-43).</p>
 *
 * <p>A deserialized instance may be a parser stub ({@code isReference()} == {@code true},
 * id only); stubs are replaced by the canonical instance via {@code materialize} on first
 * touch (R-53).</p>
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdStorageBTreeNode implements IXdStorageBTreeNode, io.github.xdstorage.serialization
        .IXdStorageSerializationGuard,
        io.github.xdstorage.code.IXdStorageReferenceMarked {

    private static final Logger log = LoggerFactory.getLogger(XdStorageBTreeNode.class);

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private Long id;

    /**
     * R-53: маркер ПАРСЕРНОГО СТАБА (PERFORMANCE-RECOMMENDATIONS.md §6). По умолчанию true:
     * readReference материализует ссылку через newInstance() с заполненным только id, и такой
     * инстанс обязан догружаться с диска. Реальные ноды ставят false в конструкторе.
     * Флаг ПЕРСИСТИТСЯ: геттер isReference()/сеттер setReference() образуют свойство 'reference'
     * (сканер свойств выводит имя поля из геттера), поэтому живая нода, парсированная с диска,
     * восстанавливается с false, а стаб до парсинга полей несет true по умолчанию.
     */
    private boolean reference = true;

    private XdStorageBTree tree;

    private XdStorageBTreeNode parent;

    private List<Comparable> keys;

    private List<Object> objects;

    private List<XdStorageBTreeNode> children;

    // R-38: volatile — указатель цепи читается предпрогревом без нодового лока;
    // писатели (split/join) меняют его под нодовым write-локом, читатели видят свежее значение.
    private volatile XdStorageBTreeNode nextTreeNodeOnThisLevel;

    /** Диагностика цепочки листьев (включается -Dxdstorage.chain.debug=true). */


    private static String idsOf(final List<XdStorageBTreeNode> nodes) {
        final StringBuilder sb = new StringBuilder("[");
        for (final XdStorageBTreeNode n : nodes) {
            sb.append(n != null ? n.getId() : "null").append(',');
        }
        return sb.append(']').toString();
    }

    /**
     * Returns the node's persistent id.
     *
     * @return the node's persistent id (database-assigned); {@code null} until first saved
     */
    public Long getId() {
        return id;
    }

    /**
     * Sets the node's persistent id (assigned by the database on first save).
     *
     * @param id the persistent id to set
     */
    public void setId(final Long id) {
        this.id = id;
    }

    /**
     * Parser-stub marker (R-53 contract of {@code IXdStorageReferenceMarked}): a stub
     * carries only the id and must be materialized from storage before use.
     *
     * @return {@code true} while this instance is an unloaded parser stub
     */
    @Override
    public boolean isReference() {
        return reference;
    }

    /**
     * Sets the parser-stub marker (cleared when the node is materialized from storage).
     *
     * @param reference the parser-stub marker to set ({@code false} for a live instance)
     */
    public void setReference(final boolean reference) {
        this.reference = reference;
    }

    /**
     * Returns the tree this node belongs to.
     *
     * @return the owning tree (back reference fixed up on materialization)
     */
    public XdStorageBTree getTree() {
        return tree;
    }

    /**
     * Sets the tree this node belongs to.
     *
     * @param tree the owning tree to set
     */
    public void setTree(final XdStorageBTree tree) {
        this.tree = tree;
    }

    /**
     * Returns the node's parent in the tree structure.
     *
     * @return the parent node ({@code null} for the root)
     */
    public XdStorageBTreeNode getParent() {
        return parent;
    }

    /**
     * Sets the node's parent in the tree structure.
     *
     * @param parent the parent node to set
     */
    public void setParent(final XdStorageBTreeNode parent) {
        this.parent = parent;
    }

    /**
     * The list is a synchronized wrapper: its monitor also excludes the disk serializer
     * during list iteration (R-43).
     *
     * @return the separator keys (internal node) or the entry keys (leaf, parallel to the
     *         objects list)
     */
    public List<Comparable> getKeys() {
        return keys;
    }

    /**
     * Installs the key list wrapped into a synchronized wrapper (R-43 serializer exclusion).
     *
     * @param keys the key list to set
     */
    public void setKeys(final List<Comparable> keys) {
        this.keys = keys != null ? java.util.Collections.synchronizedList(keys) : keys;
    }

    /**
     * The list is a synchronized wrapper: its monitor also excludes the disk serializer
     * during list iteration (R-43).
     *
     * @return the records stored under the keys (leaf nodes only; empty for internal nodes)
     */
    public List<Object> getObjects() {
        return objects;
    }

    /**
     * Installs the record list wrapped into a synchronized wrapper (R-43 serializer exclusion).
     *
     * @param objects the record list to set
     */
    public void setObjects(final List<Object> objects) {
        this.objects = objects != null ? java.util.Collections.synchronizedList(objects) : objects;
    }

    /**
     * The list is a synchronized wrapper: its monitor also excludes the disk serializer
     * during list iteration (R-43).
     *
     * @return the child links of an internal node (one more than the separator keys);
     *         empty for a leaf
     */
    public List<XdStorageBTreeNode> getChildren() {
        return children;
    }

    /**
     * Installs the child list wrapped into a synchronized wrapper (R-43 serializer exclusion).
     *
     * @param children the child list to set
     */
    public void setChildren(final List<XdStorageBTreeNode> children) {
        this.children = children != null ? java.util.Collections.synchronizedList(children) : children;
    }

    /**
     * The pointer is {@code volatile}: the leaf-chain prewarm reads it without the node
     * lock while split/join writers change it under the node write lock.
     *
     * @return the next leaf of the ordered leaf chain ({@code null} at the chain's tail)
     */
    public XdStorageBTreeNode getNextTreeNodeOnThisLevel() {
        return nextTreeNodeOnThisLevel;
    }

    /**
     * Sets the next leaf of the ordered leaf chain.
     *
     * @param nextTreeNodeOnThisLevel the next-leaf pointer to set
     */
    public void setNextTreeNodeOnThisLevel(final XdStorageBTreeNode nextTreeNodeOnThisLevel) {
        this.nextTreeNodeOnThisLevel = nextTreeNodeOnThisLevel;
        // R56SCAN (task 23): the structural primitive bumps the tree's epoch — the
        // chain-shape changed, the concurrent walks must re-validate and re-walk.
        // The persistence-layer nodes (the parser stubs) may carry a null tree.
        final XdStorageBTree owner = getTree();
        if (owner != null) {
            owner.bumpStructureEpoch();
        }
    }

    /**
     * Default constructor for the persistence layer: an empty node whose lists the
     * deserializer fills in.
     */
    public XdStorageBTreeNode() {
        this.keys = newSyncList();
        this.objects = newSyncList();
        this.children = newSyncList();
    }

    /**
     * Creates a live (non-stub) node of the given tree.
     *
     * @param tree   the owning tree (fill factor and uniqueness mode source)
     * @param parent the parent node ({@code null} for a node about to become the root)
     */
    public XdStorageBTreeNode(final XdStorageBTree tree, final XdStorageBTreeNode parent) {
        this.tree = tree;
        this.parent = parent;
        this.reference = false; // R-53: живая нода — не парсерный стаб
        this.keys = newSyncList();
        this.objects = newSyncList();
        this.children = newSyncList();
    }

    /**
     * R-53: материализация парсерного стаба узла на холодном открытии
     * (PERFORMANCE-RECOMMENDATIONS.md §6: B+Tree структуры нечитаемы после переоткрытия).
     *
     * Загрузка по (класс, id) возвращает канонический инстанс из инфраструктурного кэша
     * (ФАЗА 3B: единственный живой инстанс на все транзакции) — стаб ЗАМЕНЯЕТСЯ каноном,
     * а не наполняется копией через generic-fill (тот уводит бэк-референсы в пустые
     * врапперы: getTree().getT() == 0 ломало сплиты после реопена).
     * setReference(false) — самолечение баз, записанных до введения флага.
     *
     * @param liveTree   живое дерево для починки бэк-референса tree (может быть null)
     * @param liveParent живой родитель для починки бэк-референса parent (может быть null)
     * @return канонический инстанс узла (или сам stub, если он не стаб)
     */
    static XdStorageBTreeNode materialize(final XdStorageBTreeNode stub, final IXdStorage storage,
                                          final IXdStorageTransaction transaction,
                                          final XdStorageBTree liveTree, final XdStorageBTreeNode liveParent)
            throws XdStorageException {
        if (stub == null || !XdStorageObjectUtils.isReference(stub)) {
            return stub;
        }
        if (stub.getId() == null) {
            throw new XdStorageException("B+Tree parser stub without id cannot be materialized");
        }
        final XdStorageBTreeNode canonical = storage.load(XdStorageBTreeNode.class, stub.getId(), transaction);
        if (canonical == null) {
            throw new XdStorageException("B+Tree node " + stub.getId() +
                    " is referenced but missing in storage (broken structure?)");
        }
        canonical.setReference(false);
        if (liveTree != null) {
            canonical.setTree(liveTree);
            storage.update(canonical, transaction);
        }
        if (liveParent != null && (canonical.getParent() == null || XdStorageObjectUtils.isReference(canonical
                .getParent()))) {
            canonical.setParent(liveParent);
            storage.update(canonical, transaction);
        }
        return canonical;
    }

    /**
     * R-43: списки ноды создаются synchronized-обертками: монитором списка пользуется
     * и сериализатор (снимок writeCollection/writeMap) — мутации под нодовым write-локом
     * и снимок писателя взаимно исключаются, CME при выгрузке живой ноды невозможна.
     * Накладных расходов нет: мутаторы и так сериализованы нодовым write-локом.
     */
    private static <T> List<T> newSyncList() {
        return java.util.Collections.synchronizedList(new LinkedList<>());
    }

    private final XdStorageReadWriteLock lock = new XdStorageReadWriteLock();

    private List<IXdStorageBTreeNode> lockedNodes = new LinkedList<>();

    /**
     * Reports the calling thread's hold of this node's write lock.
     *
     * @return {@code true} when the calling thread holds the node write lock
     */
    @Override
    public boolean isWriteLocked() {
        return lock.isWriteLocked();
    }

    /**
     * Reports the calling thread's hold of this node's read lock.
     *
     * @return {@code true} when the calling thread holds the node read lock
     */
    @Override
    public boolean isReadLocked() {
        return lock.isReadLocked();
    }

    /**
     * Acquires the node write lock, blocking (with polling) until success or the owning
     * transaction's lock timeout expires. Mutators hold it while rebalancing this node.
     *
     * @param transaction the owning transaction providing the lock timeout ({@code null} — engine default)
     * @throws XdStorageException when the acquiring thread is interrupted while waiting
     */
    /**
     * RECIDENT (docs/tasks/2.1.0/47, the TargetedDelete family): deletes a NODE record as
     * the persistence cleanup of an in-memory merge. Idempotent for this transaction's own
     * tombstones: a merge reached a node whose record this same transaction already
     * tombstoned through an earlier stale-descent merge — the in-memory unlink already
     * happened, so the double delete is skipped loudly instead of failing the worker.
     */
    private void deleteNodeRecordIdempotent(final XdStorageBTreeNode node, final IXdStorage storage,
                                            final IXdStorageTransaction transaction) throws XdStorageException,
                                                    XdStorageConnectionException {
        try {
            storage.delete(node, transaction);
        } catch (final XdStorageException alreadyGone) {
            final String message = alreadyGone.getMessage() != null ? alreadyGone.getMessage() : "";
            if (message.contains("was deleted this transaction") || message.contains("trying to double delete")) {
                log.warn("node record {} merge cleanup skipped — already tombstoned by this transaction " +
                        "(stale-descent merge)", node.getId());
                return;
            }
            throw alreadyGone;
        }
    }

    public void lockWrite(final IXdStorageTransaction transaction) throws XdStorageException {
        try {
            lock.lockWrite(transaction);
        } catch (final InterruptedException e) {
            throw new XdStorageException(e);
        }
    }

    /**
     * Acquires the node read lock, blocking (with polling) until success or the owning
     * transaction's lock timeout expires. Readers hold it only while reading this node —
     * the walk releases it when the next node's lock is captured.
     *
     * @param transaction the owning transaction providing the lock timeout ({@code null} — engine default)
     * @throws XdStorageException when the acquiring thread is interrupted while waiting
     */
    @Override
    public void lockRead(final IXdStorageTransaction transaction) throws XdStorageException {
        try {
            lock.lockRead(transaction);
        } catch (final InterruptedException e) {
            throw new XdStorageException(e);
        }
    }

    /**
     * Attempts to capture the node write lock without waiting for other holders — the
     * primitive behind the non-blocking try-deep mutation protocol.
     *
     * @param transaction the owning transaction (part of the interface contract; not used by the try-variant)
     * @return {@code true} when the lock was captured
     */
    @Override
    public boolean tryLockWrite(final IXdStorageTransaction transaction) {
        return lock.tryLockWrite();
    }

    /**
     * Attempts to capture the node read lock without waiting for other holders.
     *
     * @param transaction the owning transaction (part of the interface contract; not used by the try-variant)
     * @return {@code true} when the lock was captured
     */
    @Override
    public boolean tryLockRead(final IXdStorageTransaction transaction) {
        return lock.tryLockRead();
    }

    /**
     * Releases one write-lock hold of the calling thread on the node lock.
     */
    @Override
    public void unlockWrite() {
        lock.unlockWrite();
    }

    /**
     * Releases one read-lock hold of the calling thread on the node lock.
     */
    @Override
    public void unlockRead() {
        lock.unlockRead();
    }

    // =========================================================================
    // R-43: СГРАНИРОВАНИЕ СЕРИАЛИЗАЦИИ. Выгрузка ноды на диск пишет ЖИВОЙ инстанс,
    // пока чужие сплиты/джойны мутируют его LinkedList-поля (CME в writeCollection).
    // Все структурные мутации ноды выполняются под ее write-локом, поэтому писатель
    // сериализует под ТЕМ ЖЕ локом — но ТОЛЬКО tryLock: БЛОКИРУЮЩАЯ версия (lockWrite
    // на время файлового IO) создавала hold-and-wait голодание под 25 воркерами
    // (держатель X ждал Y, держатель Y ждал X — таймауты 15с). Если лок занят — нода
    // сейчас мутируется: пишем без замка, CME гасится мониторными снимками коллекций
    // в писателе, а окна разрыва keys/children на середине сплита остаются редким
    // остаточным риском (микросекунды против секунд файлового IO).
    // =========================================================================
    /**
     * R-43 serialization guard: tries to take the node write lock so the disk serializer
     * writes a stable snapshot; best-effort — when the lock is busy (a mutation is in
     * flight) the serializer proceeds unlocked and relies on the collection-monitor
     * snapshots. Paired with {@link #endConsistentSerialization()}.
     */
    @Override
    public void beginConsistentSerialization() {
        tryLockWrite(null);
    }

    /**
     * R-43 serialization guard: releases the node write lock taken by
     * {@link #beginConsistentSerialization()} (no-op when it was not captured).
     */
    @Override
    public void endConsistentSerialization() {
        if (isWriteLocked()) {
            unlockWrite();
        }
    }

    private boolean tryDeepLockForInsert(final IXdStorageTransaction transaction) {
        if (!tryLockWrite(transaction)) {
            return false;
        }

        final List<IXdStorageBTreeNode> currentLocked = new ArrayList<>();
        currentLocked.add(this);

        XdStorageBTreeNode node = this.getParent(), prev = this;
        while (node != null) {
            if (prev.getKeys().size() == (2 * getTree().getT() - 1)) {
                if (!node.tryLockWrite(transaction)) {
                    currentLocked.stream().forEach(lockedNode -> {
                        lockedNode.unlockWrite();
                    });
                    return false;
                }
                currentLocked.add(node);
                prev = node;
                node = node.getParent();
                continue;
            }
            break;
        }

        if (node == null && prev.getKeys().size() == (2 * getTree().getT() - 1)) {
            if (!tree.tryLockWrite(transaction)) {
                currentLocked.stream().forEach(lockedNode -> {
                    lockedNode.unlockWrite();
                });
                return false;
            }
            currentLocked.add(tree);
        } else if (node != null) {
            if (!node.tryLockWrite(transaction)){
                currentLocked.stream().forEach(lockedNode -> {
                    lockedNode.unlockWrite();
                });
                return false;
            }
            currentLocked.add(node);
        }

        lockedNodes.addAll(currentLocked);

        return true;
    }

    private boolean tryDeepLockForDelete(final IXdStorageTransaction transaction) {
        if (!tryLockWrite(transaction)) {
            return false;
        }

        final List<IXdStorageBTreeNode> currentLocked = new ArrayList<>();
        currentLocked.add(this);

        XdStorageBTreeNode node = this.getParent(), prev = this;
        while (node != null) {
            if (prev.getKeys().size() <= getTree().getT()) {
                if (!node.tryLockWrite(transaction)) {
                    currentLocked.stream().forEach(lockedNode -> {
                        lockedNode.unlockWrite();
                    });
                    return false;
                }
                currentLocked.add(node);
                prev = node;
                node = node.getParent();
                continue;
            }
            break;
        }

        if (node == null && prev.getKeys().size() <= getTree().getT()) {
            if (!tree.tryLockWrite(transaction)) {
                currentLocked.stream().forEach(lockedNode -> {
                    lockedNode.unlockWrite();
                });
                return false;
            }
            currentLocked.add(tree);
        } else if (node != null) {
            if (!node.tryLockWrite(transaction)){
                currentLocked.stream().forEach(lockedNode -> {
                    lockedNode.unlockWrite();
                });
                return false;
            }
            currentLocked.add(node);
        }

        lockedNodes.addAll(currentLocked);

        return true;
    }

    private boolean tryLockAndAddToDeepLock(final XdStorageBTreeNode deepLockedNode, final IXdStorageTransaction
            transaction) throws XdStorageException {
        if (deepLockedNode != null && tryLockWrite(transaction)) {
            deepLockedNode.lockedNodes.add(this);
            return true;
        }
        return false;
    }

    private void lockAndAddToDeepLock(final XdStorageBTreeNode deepLockedNode, final IXdStorageTransaction transaction)
            throws XdStorageException {
        if (deepLockedNode != null) {
            lockWrite(transaction);
            deepLockedNode.lockedNodes.add(this);
        }
    }

    private void deepUnlock() {
        final List<IXdStorageBTreeNode> toUnlock = new ArrayList<>(lockedNodes);
        lockedNodes.clear();
        toUnlock.stream().forEach(lockedNode -> {
            lockedNode.unlockWrite();
        });
    }

    private XdStorageBTreeNode loadThisNode(final IXdStorage storage, final IXdStorageTransaction transaction) throws
            XdStorageException, XdStorageConnectionException {
        lockRead(transaction);
        try {
            final XdStorageBTreeNode nextTreeNode = getNextTreeNodeOnThisLevel();
            if (nextTreeNode != null && XdStorageObjectUtils.isReference(nextTreeNode)) {
                nextTreeNode.lockWrite(transaction);
                try {
                    if (XdStorageObjectUtils.isReference(nextTreeNode)) {
                        // R-53: стаб следующего листа заменяется каноническим инстансом;
                        // слот next чинится на живой канон (родителя next здесь не знаем —
                        // его починит спуск записи через loadChildOfThisNode)
                        final XdStorageBTreeNode materialized =
                                materialize(nextTreeNode, storage, transaction, getTree(), null);
                        if (materialized != nextTreeNode) {
                            setNextTreeNodeOnThisLevel(materialized);
                        }
                    }
                } finally {
                    nextTreeNode.unlockWrite();
                }
            }
            return this;
        } finally {
            unlockRead();
        }
    }

    private XdStorageBTreeNode loadChildOfThisNode(int index, final IXdStorage storage, final IXdStorageTransaction
            transaction) throws XdStorageException {
        lockRead(transaction);
        try {
            XdStorageBTreeNode child;

            // СИНХРОНИЗАЦИЯ НА ИНСТАНСЕ КОЛЛЕКЦИИ ДЕТЕЙ:
            // Блокируем чтение LinkedList на время возможных параллельных remove() операций писателя
            synchronized (getChildren()) {
                final List<XdStorageBTreeNode> childrenList = getChildren();
                if (childrenList == null || childrenList.isEmpty()) {
                    return null;
                }

                if (index < 0) {
                    index = 0;
                } else if (index >= childrenList.size()) {
                    index = childrenList.size() - 1;
                }

                child = childrenList.get(index);
            }

                if (XdStorageObjectUtils.isReference(child)) {
                    // R-53: лок держим на СТАБЕ (отдельная переменная — child ниже переприсваивается)
                    final XdStorageBTreeNode stub = child;
                    stub.lockWrite(transaction);
                    try {
                        if (XdStorageObjectUtils.isReference(stub)) {
                            // стаб ребенка заменяется каноническим инстансом по id (ФАЗА 3B
                            // идентичность), бэк-референсы чинятся на живые дерево/родителя (this)
                            XdStorageBTreeNode materialized;
                            try {
                                materialized = materialize(stub, storage, transaction, getTree(), this);
                            } catch (final XdStorageException missing) {
                                if (missing.getMessage() == null || !missing.getMessage()
                                        .contains("is referenced but missing in storage")) {
                                    throw missing;
                                }
                                // САМОЛЕЧЕНИЕ СПУСКА (разрушенное дерево после сбоя/гонки записи):
                                // файл узла потерян, но родитель на него ссылается — вместо громкого
                                // отказа спуска ставим в слот пустой лист С ТЕМ ЖЕ id и продолжаем.
                                // Потерянное поддерево = принятая потеря сбоя (матрица восстановления:
                                // «дерево разорвано → навигация самовосстанавливается, записи за
                                // разрывом теряются»); точечные операции получают чистый промах
                                // вместо каскадного отравления транзакций.
                                log.warn("B+Tree self-heal: node {} referenced by node {} is missing in storage — " +
                                        "replacing lost subtree with an empty leaf (id preserved)",
                                        stub.getId(), getId());
                                final XdStorageBTreeNode healed = new XdStorageBTreeNode(getTree(), this);
                                healed.setId(stub.getId());
                                healed.setReference(false);
                                storage.save(healed, transaction);
                                materialized = healed;
                            }
                        if (materialized != stub) {
                            synchronized (getChildren()) {
                                final List<XdStorageBTreeNode> slotChildren = getChildren();
                                if (slotChildren != null) {
                                    final int at = slotChildren.indexOf(stub);
                                    if (at >= 0) {
                                        slotChildren.set(at, materialized);
                                    }
                                }
                            }
                            // канон.child.next: стаб следующего листа разрешаем сразу
                            // (прежняя семантика child.loadThisNode после загрузки)
                            materialized.loadThisNode(storage, transaction);
                            child = materialized;
                        }
                    }
                } finally {
                    stub.unlockWrite();
                }

                synchronized (getChildren()) {
                    final List<XdStorageBTreeNode> postLoadChildren = getChildren();
                    if (postLoadChildren == null || postLoadChildren.isEmpty()) {
                        return null;
                    }
                    if (index >= postLoadChildren.size()) {
                        index = postLoadChildren.size() - 1;
                    }
                    child = postLoadChildren.get(index);
                }
            }
            return child;
        } finally {
            unlockRead();
        }
    }

    /**
     * Inserts the record under the key into the subtree rooted at this node. On a leaf the
     * key/record pair goes in under the deep write lock (ancestors pre-captured by the
     * try-deep protocol) and an overfilled node splits upward (into the parent or into a new
     * root); on an internal node the descent routes to the child by key order — an equal
     * key goes to the right subtree (B+tree canon) — coupling write locks hand-over-hand.
     * When contention defeats the attempt (busy deep lock, transiently empty child list
     * after a parallel merge) only {@code retryInsert} is set and the tree-level caller
     * retries the whole descent; the attempt budget lives there.
     *
     * @param toUnlock    the write lock to release once this node's lock is captured (the
     *                    caller's node on a coupled descent; the tree on the first hop)
     * @param key         the insertion key
     * @param object      the record to store under the key
     * @param storage     the storage facade used to persist created/changed nodes
     * @param transaction the owning transaction
     * @param retryInsert set to {@code true} when contention defeated this attempt and the
     *                    caller must retry
     * @throws XdStorageException           when a unique tree already contains the key, or a
     *                                      lock acquisition is interrupted
     * @throws XdStorageException when persisting a node fails
     * @throws io.github.xdstorage.exceptions.XdStorageConnectionException
              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    public void insert(final IXdStorageBTreeNode toUnlock, final Comparable key, final Object object, final IXdStorage
            storage, final IXdStorageTransaction transaction, final AtomicBoolean retryInsert) throws
            XdStorageException, XdStorageConnectionException {
        loadThisNode(storage, transaction);
        if (this.getChildren().isEmpty()) {
            try {
                if (!tryDeepLockForInsert(transaction)) {
                    retryInsert.set(true);
                    return;
                }
            } finally {
                if (toUnlock != null) {
                    toUnlock.unlockWrite();
                }
            }
            try {
                if (insertIntoThisNode(key, object, storage, transaction, retryInsert)) {
                    if (this.getKeys().size() >= 2 * getTree().getT()) {
                        if (this.getParent() == null) {
                            splitAndCreateNewRoot(this, storage, transaction);
                        } else {
                            splitAndInsertIntoParent(this, storage, transaction);
                        }
                    }
                }
            } catch (final XdStorageException staleDescent) {
                // RECIDENT (docs/tasks/2.1.0/47, the TargetedDelete family): this
                // transaction's OWN earlier targeted delete merged/tombstoned this node's
                // cache record, and this descent — started before the merge — is stale.
                // Re-descend from the root instead of failing the worker: the merge
                // unlinked the node from the in-memory graph, so the fresh descent lands
                // in the live sibling.
                if (staleDescent.getMessage() != null && staleDescent.getMessage()
                        .contains("was deleted this transaction")) {
                    retryInsert.set(true);
                    return;
                }
                throw staleDescent;
            } finally {
                deepUnlock();
            }
        } else {
            findChildAndInsert(toUnlock, key, object, storage, transaction, retryInsert);
        }
    }

    private void findChildAndInsert(final IXdStorageBTreeNode toUnlock, final Comparable key, final Object object, final
            IXdStorage storage, final IXdStorageTransaction transaction, final AtomicBoolean retryInsert) throws
            XdStorageException, XdStorageConnectionException {
        XdStorageBTreeNode current = this, child = null;
        try {
            current.lockWrite(transaction);
        } finally {
            toUnlock.unlockWrite();
        }

        while (current.getObjects().isEmpty()) {
            try {
                boolean isFound = false;
                final List<XdStorageBTreeNode> currentChildren = current.getChildren();
                // FKWRITE 21 (docs/tasks/2.2.0/21): THE ROUTER SCAN VIA THE ARRAYLIST
                // SNAPSHOT — taken while THIS thread holds current's WRITE lock: the
                // snapshot is consistent and stable (no mutation can interleave on a
                // write-locked node — the trap 2 of the first attempt was the snapshot
                // racing the prewarm interleave). The keys = the LinkedList up to
                // ~1000 entries on the t=500 FK trees; the indexed get(i) per iteration
                // = O(W²) per descent level (the fk-wall profile: LinkedList.node(int)
                // = 63.8% of the fk_on cascadeSave CPU). The copy = O(N) via the
                // iterator; the indexed access = O(1). The child load happens ONCE per
                // level (after the loop) — its own O(i) is fine.
                final List<Comparable> routerKeys = new ArrayList<>(current.getKeys());

                for (int i = 0; i < routerKeys.size(); ++i) {
                    final int compareResult = compareMixedKeys(key, routerKeys.get(i));
                    if (compareResult < 0) {
                        // Ключ строго меньше разделителя — гарантированно уходим налево
                        child = current.loadChildOfThisNode(i, storage, transaction);
                        isFound = true;
                        break;
                    } else if (compareResult == 0) {
                        if (tree.isMultiple()) {
                            child = current.loadChildOfThisNode(i, storage, transaction);
                        } else {
                            // МАТЕМАТИЧЕСКИЙ КАНOН Б+ ДЕРЕВА: Если ключ равен внутреннему разделителю этажа,
                            // при вставке мы обязаны направить поток в ПРАВОЕ поддерево этого разделителя (индекс i +
                            // 1)!
                            // Выполняем fail-safe проверку границ коллекции детей.
                            int targetIdx = (i + 1) < currentChildren.size() ? (i + 1)
                                    : (currentChildren.size() - 1);
                            child = current.loadChildOfThisNode(targetIdx, storage, transaction);
                        }
                        isFound = true;
                        break;
                    }
                }
                if (!isFound) {
                    child = current.loadChildOfThisNode(currentChildren.size() - 1, storage, transaction);
                }
                // ГОНКА РЕБАЛАНСИРОВКИ: параллельный merge мог транзитно опустошить список
                // детей — child бывает null. Перезапускаем спуск с корня (структура между
                // попытками меняется, retry делает прогресс); вечный цикл отсекается
                // бюджетом попыток в XdStorageBTree.insert.
                if (child == null) {
                    retryInsert.set(true);
                    return; // unlockWrite текущей ноды выполняет finally ниже
                }
                // R-40: child уже держит write-лок — ЛЮБОЙ throw до передачи лока в current
                // (конфликт MVCC-кэша в storage.update, IO-ошибка) обязан отпустить его,
                // иначе нода остается заблокированной навсегда: следующий писатель встанет
                // на child.lockWrite на полный таймаут, ДЕРЖА write-лок родителя, а третий —
                // на tree.lockWrite, держа лок родителя-на-спуске: каскад из одних таймаутов
                // (детерминированный ноль прогрессов в nested-стрессе R-37).
                // In-memory указатель parent чиним ВСЕГДА (граф дерева обязан быть связным),
                // но storage.update — только при реальной смене ЗНАЧЕНИЯ (id родителя):
                // безусловная фиксация через фасад на каждом спуске держала record горячего
                // внутреннего узла заблокированной до конца транзакции и отказывала всем
                // параллельным спускам (лавина "can not be updated" на hot path).
                child.lockWrite(transaction);
                try {
                    final boolean parentChanged = !isSameParentId(child.getParent(), current);
                    // СИНХРОНИЗАЦИЯ УКАЗАТЕЛЯ PARENT: поле могло остаться на устаревшей
                    // инстанции родителя; контейнер ребенка известен точно — это current.
                    child.setParent(current);
                    if (parentChanged) {
                        // Фиксация через фасад обязательна: parent — персистентное поле ноды
                        storage.update(child, transaction);
                    }
                } catch (final Throwable t) {
                    child.unlockWrite();
                    throw t;
                }
            } finally {
                current.unlockWrite();
            }
            current = child;
        }

        try {
            current.insert(null, key, object, storage, transaction, retryInsert);
        } finally {
            current.unlockWrite();
        }
    }

    /**
     * R-40: семантическое равенство родителя — по id (инстанции одного узла дуальны
     * после подгрузок ссылок, сравнение по ссылке всегда давало "изменился").
     */
    private static boolean isSameParentId(final XdStorageBTreeNode parentField, final XdStorageBTreeNode current) {
        if (parentField == current) {
            return true;
        }
        if (parentField == null || current == null) {
            return false;
        }
        final Long parentId = parentField.getId();
        final Long currentId = current.getId();
        return parentId != null && currentId != null && parentId.equals(currentId);
    }

    private void splitAndInsertIntoParent(final XdStorageBTreeNode deepLockedNode, final IXdStorage storage, final
            IXdStorageTransaction transaction) throws XdStorageException {
        final int t = getTree().getT();
        final boolean isLeaf = this.getChildren().isEmpty();
        final Comparable midKey = this.getKeys().get(t - 1);

        final XdStorageBTreeNode right = new XdStorageBTreeNode(getTree(), this.getParent());
        storage.save(right, transaction);

        int splitIndex = isLeaf ? (t - 1) : t;

        final ListIterator<Comparable> keyListIterator = getKeys().listIterator(splitIndex);
        final ListIterator<Object> objectListIterator = getObjects().isEmpty() ? null : getObjects()
                .listIterator(splitIndex);
        int childrenListIndex = isLeaf ? -1 : t;

        while (keyListIterator.hasNext()) {
            right.getKeys().add(keyListIterator.next());
            // R-43 (NODESNAP): сырой iterator.remove() обходил монитор списка — гонка с
            // снимком сериализатора (пустые хвосты в выгрузке ноды)
            synchronized (getKeys()) {
                keyListIterator.remove();
            }
            if (objectListIterator != null && objectListIterator.hasNext()) {
                right.getObjects().add(objectListIterator.next());
                synchronized (getObjects()) {
                    objectListIterator.remove();
                }
            }
            if (childrenListIndex != -1) {
                final XdStorageBTreeNode child = loadChildOfThisNode(childrenListIndex, storage, transaction);
                child.lockAndAddToDeepLock(deepLockedNode, transaction);
                getChildren().remove(childrenListIndex);
                child.setParent(right);
                storage.update(child, transaction);
                right.getChildren().add(child);
            }
        }
        if (childrenListIndex != -1) {
            final XdStorageBTreeNode child = loadChildOfThisNode(childrenListIndex, storage, transaction);
            child.lockAndAddToDeepLock(deepLockedNode, transaction);
            getChildren().remove(childrenListIndex);
            child.setParent(right);
            storage.update(child, transaction);
            right.getChildren().add(child);
            if (keyListIterator.hasPrevious()) {
                keyListIterator.previous();
                synchronized (getKeys()) {
                    keyListIterator.remove();
                }
            }
        }

        // Разделитель midKey УЖЕ изъят из 'this' итератором в блоке переноса последнего ребенка
        // (keyListIterator.previous() + remove()). Повторное remove(midKey) для unique-деревьев
        // молча не срабатывает, а для multiple-деревьев удаляет ВТОРОЙ равный разделитель —
        // у ноды остается keys = children - 1 (каскад: спуски мисроутят, join'ы сиротят листья).
        if (isLeaf) {
            right.setNextTreeNodeOnThisLevel(this.getNextTreeNodeOnThisLevel());
            this.setNextTreeNodeOnThisLevel(right);
        }

        right.lockAndAddToDeepLock(deepLockedNode, transaction);

        storage.update(right, transaction);
        storage.update(this, transaction);

        log.debug("B+Tree node {} split into {} (tree {})", this.getId(), right.getId(), getTree().getId());

        final List<XdStorageBTreeNode> childrenOfParent = this.getParent().getChildren();
        final List<Comparable> keysOfParent = this.getParent().getKeys();

        boolean separatorInserted = false;
        for (int i = 0; i < childrenOfParent.size(); ++i) {
            final XdStorageBTreeNode child = childrenOfParent.get(i);
            final Object childId = child.getId();
            if ((childId != null && child.getId().equals(this.getId())) || child == this) {

                // =========================================================================
                // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Ликвидация IndexOutOfBoundsException):
                // Защищаем операции вставки разделителей родительского узла fail-safe проверками!
                // Если из-за каскадного рекурсивного сплита верхних этажей коллекция детей или ключей
                // родителя была опустошена/перестроена, мы выполняем безопасное добавление элементов в хвост,
                // полностью пресекая крах LinkedList.checkPositionIndex(1) в пишущем потоке воркера!
                // =========================================================================
                if (i < keysOfParent.size()) {
                    keysOfParent.add(i, midKey);
                } else {
                    keysOfParent.add(midKey);
                }

                if ((i + 1) < childrenOfParent.size()) {
                    childrenOfParent.add(i + 1, right);
                } else {
                    childrenOfParent.add(right);
                }
                separatorInserted = true;
                break;
            }
        }
        // R-56: РАНЬШЕ — МОЛЧАЛИВЫЙ ПРОПУСК. Если split-узел не найден в детях своего
        // родителя (дуальность инстанций/устаревший parent), разделитель и right НЕ
        // вставлялись никуда и НЕ ФИКСИРОВАЛОСЬ НИКАК: right оставался в цепочке листьев,
        // но был недостижим из корня ("листьев только из цепочки") — корневой канал
        // рассинхрона структуры. Теперь — громкий отказ с дампом вместо молчаливой порчи.
        if (!separatorInserted) {
            final StringBuilder dump = new StringBuilder("[CHAIN] SPLIT-ORPHAN this=")
                    .append(this.getId()).append("@").append(System.identityHashCode(this))
                    .append(" parent=").append(this.getParent().getId()).append("@")
                    .append(System.identityHashCode(this.getParent()))
                    .append(" parentChildren=[");
            for (int i = 0; i < childrenOfParent.size(); ++i) {
                final XdStorageBTreeNode c = childrenOfParent.get(i);
                dump.append(c.getId()).append('@').append(System.identityHashCode(c)).append(i < childrenOfParent.size()
                        - 1 ? "," : "");
            }
            dump.append("] tree=").append(getTree().getId());
            throw new XdStorageException("split of node " + this.getId() + " cannot find itself in its parent "
                    + this.getParent().getId() + " (children=" + childrenOfParent.size() +
                            ") — parent pointer desynchronized");
        }

        storage.update(this.getParent(), transaction);

        // R-56: TRIPWIRE ПОСЛЕ SPLITS — раньше стоял только после join/borrow/rootCollapse.
        // Родитель после вставки разделителя обязан оставаться консистентным (children==keys+1,
        // монотонность) — ловим разъезд пары keys/children НА МЕСТЕ операции, а не на
        // следующем сэмпле валидатора, когда мутатор уже неизвестен.
        XdStorageBTreeInvariants.checkStructuralAlignment(this.getParent(), "splitIntoParent:" + this.getId());

        if (this.getParent().getKeys().size() >= 2 * t) {
            if (this.getParent().getParent() == null) {
                this.getParent().splitAndCreateNewRoot(deepLockedNode, storage, transaction);
            } else {
                this.getParent().splitAndInsertIntoParent(deepLockedNode, storage, transaction);
            }
        }
    }

    private void splitAndCreateNewRoot(final XdStorageBTreeNode deepLockedNode, final IXdStorage storage, final
            IXdStorageTransaction transaction) throws XdStorageException {
        final int t = getTree().getT();
        final boolean isLeaf = this.getChildren().isEmpty();
        final Comparable midKey = this.getKeys().get(t - 1);

        final XdStorageBTreeNode newRoot = new XdStorageBTreeNode(getTree(), null);
        storage.save(newRoot, transaction);

        newRoot.lockAndAddToDeepLock(deepLockedNode, transaction);

        getTree().setRoot(newRoot);
        storage.update(getTree(), transaction);

        this.setParent(getTree().getRoot());
        final XdStorageBTreeNode right = new XdStorageBTreeNode(getTree(), this.getParent());
        storage.save(right, transaction);

        right.lockAndAddToDeepLock(deepLockedNode, transaction);

        int splitIndex = isLeaf ? (t - 1) : t;

        final ListIterator<Comparable> keyListIterator = getKeys().listIterator(splitIndex);
        final ListIterator<Object> objectListIterator = getObjects().isEmpty() ? null : getObjects()
                .listIterator(splitIndex);
        int childrenListIndex = isLeaf ? -1 : t;

        while (keyListIterator.hasNext()) {
            right.getKeys().add(keyListIterator.next());
            // R-43 (NODESNAP): монитор списка — см. splitAndInsertIntoParent
            synchronized (getKeys()) {
                keyListIterator.remove();
            }
            if (objectListIterator != null && objectListIterator.hasNext()) {
                right.getObjects().add(objectListIterator.next());
                synchronized (getObjects()) {
                    objectListIterator.remove();
                }
            }
            if (childrenListIndex != -1) {
                final XdStorageBTreeNode child = loadChildOfThisNode(childrenListIndex, storage, transaction);
                child.lockAndAddToDeepLock(deepLockedNode, transaction);
                getChildren().remove(childrenListIndex);
                child.setParent(right);
                storage.update(child, transaction);
                right.getChildren().add(child);
            }
        }
        if (childrenListIndex != -1) {
            final XdStorageBTreeNode child = loadChildOfThisNode(childrenListIndex, storage, transaction);
            child.lockAndAddToDeepLock(deepLockedNode, transaction);
            getChildren().remove(childrenListIndex);
            child.setParent(right);
            storage.update(child, transaction);
            right.getChildren().add(child);
            if (keyListIterator.hasPrevious()) {
                keyListIterator.previous();
                synchronized (getKeys()) {
                    keyListIterator.remove();
                }
            }
        }

        // Разделитель midKey уже изъят итератором (см. комментарий в splitAndInsertIntoParent) —
        // повторный remove(midKey) ломал multiple-деревья (двойное удаление равного разделителя).
        if (isLeaf) {
            right.setNextTreeNodeOnThisLevel(this.getNextTreeNodeOnThisLevel());
            this.setNextTreeNodeOnThisLevel(right);
        }

        storage.update(right, transaction);
        storage.update(this, transaction);

        // Fail-safe защита для инициализации корня
        final List<Comparable> rootKeys = newRoot.getKeys();
        final List<XdStorageBTreeNode> rootChildren = newRoot.getChildren();

        rootKeys.add(midKey);
        rootChildren.add(this);
        rootChildren.add(right);

        storage.update(newRoot, transaction);

        // R-56: tripwire нового корня (симметрично splitIntoParent)
        XdStorageBTreeInvariants.checkStructuralAlignment(newRoot, "splitCreateRoot:" + this.getId());
    }

    private boolean insertIntoThisNode(final Comparable key, final Object object, final IXdStorage storage,
                                       final IXdStorageTransaction transaction, AtomicBoolean retryInsert) throws
                                               XdStorageException, XdStorageConnectionException {
        boolean isInserted = false;
        // RECIDENT (the BTreeStress family): the leaf's key list may be concurrently
        // emptied by another worker's merge between this descent's position scan and the
        // mutation — the IndexOutOfBounds of that race is the stale-descent signal: the
        // tree-level loop re-descends from the root and re-computes on the fresh state.
        try {
        // FKWRITE 21 (docs/tasks/2.2.0/21): THE POSITION SCAN VIA THE LIST ITERATORS —
        // one O(N) walk + the O(1) at-the-cursor insert (the LinkedList.get(i) per
        // iteration was O(N²) per insert into a big node: the fk-wall profile pinned
        // LinkedList.node(int) at 63.8% of the fk_on cascadeSave CPU on the t=500 FK
        // trees). THE CURSOR CHOREOGRAPHY (the trap 1 of the first attempt): after
        // next() the cursor sits AFTER the entry — the insert BEFORE it requires the
        // previous() step first; the add() then inserts at the exact add(i, ·)
        // position. The RECIDENT race shape changes with the iterators: a concurrent
        // emptier surfaces as ConcurrentModificationException (the modCount) instead
        // of the IndexOutOfBoundsException — BOTH are the stale-descent signal and
        // BOTH trigger the tree-level re-descend below.
        final java.util.ListIterator<Comparable> keyIt = getKeys().listIterator();
        final java.util.ListIterator<Object> objIt = getObjects().listIterator();
        while (keyIt.hasNext()) {
            final Comparable existing = keyIt.next();
            // FKWRITE 21: the OBJECTS walk is null-guarded — the KEYS drive the scan;
            // a corrupted leaf (the keys/objects divergence — the latch-leak test's
            // deliberate shape) must stay WRITABLE: the old indexed loop tolerated the
            // divergence silently, the iterator next() past the objects tail would
            // NSEE-retry-death it. The null value = the compare's neutral element.
            final boolean objAvailable = objIt.hasNext();
            final Object currentVal = objAvailable ? objIt.next() : null;
            final int compareResult = compareMixedKeys(key, existing);

            if (compareResult == 0) {
                // ИНВАРИАНТ УНИКАЛЬНОСТИ: Если дерево уникальное — двойная вставка запрещена
                if (!getTree().isMultiple()) {
                    throw new XdStorageException("trying to double insert one object of " + getTree().getId() +
                            " with id " + key);
                }

                // =========================================================================
                // СОРТИРОВКА ДУБЛИКАТОВ ПО ЗНАЧЕНИЮ (MULTI-INDEX):
                // Если ключи совпали, мы обязаны сравнить полезную нагрузку (values/objects).
                // Если новый payload меньше текущего в слоте — врезаемся прямо перед ним!
                // =========================================================================
                if (object instanceof Comparable && currentVal instanceof Comparable) {
                    if (((Comparable) object).compareTo(currentVal) < 0) {
                        keyIt.previous();
                        // R-43 (NODESNAP): итераторная мутация обязана держать монитор
                        // списка — сырой add() обходил монитор и рвал снимок сериализатора
                        // (LinkedList.toArray → ArrayIndexOutOfBoundsException при
                        // коммит-выгрузке живого листа, CI 2026-12-04).
                        synchronized (getKeys()) {
                            keyIt.add(key);
                        }
                        if (objAvailable) {
                            objIt.previous();
                        }
                        synchronized (getObjects()) {
                            objIt.add(object);
                        }
                        isInserted = true;
                        break;
                    }
                }
            } else if (compareResult < 0) {
                // Новый ключ строго меньше текущего разделителя — стандартная вставка
                keyIt.previous();
                // R-43 (NODESNAP): монитор списка — см. ветку выше
                synchronized (getKeys()) {
                    keyIt.add(key);
                }
                if (objAvailable) {
                    objIt.previous();
                }
                synchronized (getObjects()) {
                    objIt.add(object);
                }
                isInserted = true;
                break;
            }
        }

        if (!isInserted) {
            if (tree.isMultiple() && object instanceof Comparable) {
                XdStorageBTreeNode nextLeaf = this.getNextTreeNodeOnThisLevel();
                if (nextLeaf != null && compareMixedKeys(nextLeaf.getKeys().get(0), key) == 0) {
                    if (!nextLeaf.tryDeepLockForInsert(transaction)) {
                        retryInsert.set(true);
                        return false;
                    }
                    try {
                        if (nextLeaf.insertIntoThisNode(key, object, storage, transaction, retryInsert)
                                && nextLeaf.getKeys().size() >= 2 * getTree().getT()) {
                            // OVERFLOW (docs/tasks/2.2.0/33): рекурсия chain-ветки мутирует
                            // NEXTLEAF, но единственная сплит-проверка жила в листовом кадре
                            // insert() — на ЛИСТЕ ПРИЗЕМЛЕНИЯ. Терминальный лист диапазона
                            // дубликатов получал getKeys().add() вообще без проверки и рос
                            // безгранично (проба: 27 ключей при 2t-1=9; то самое
                            // «переполнение ноды», за которым лежали @Disabled
                            // duplicate-инварианты). Сплит запускается ЗДЕСЬ — на ноде,
                            // которую мутировал этот кадр, под глубоким локом, который
                            // tryDeepLockForInsert уже захватил (предки включены —
                            // родительская механика сплита безопасна). ВНИМАНИЕ: методы
                            // сплита работают на РЕИВЕРЕ (this), deepLockedNode — только
                            // регистрация локов, поэтому receiver = nextLeaf, arg =
                            // nextLeaf (зеркало insert()'овского split(this, ...)).
                            // Более глубокий хоп накрывает себя на своём кадре: когда
                            // вставка ушла глубже, nextLeaf этого кадра не изменился и
                            // проверка — no-op.
                            if (nextLeaf.getParent() == null) {
                                nextLeaf.splitAndCreateNewRoot(nextLeaf, storage, transaction);
                            } else {
                                nextLeaf.splitAndInsertIntoParent(nextLeaf, storage, transaction);
                            }
                        }
                    } finally {
                        nextLeaf.deepUnlock();
                    }
                } else {
                    getKeys().add(key);
                    getObjects().add(object);
                    isInserted = true;
                }
            } else {
                getKeys().add(key);
                getObjects().add(object);
                isInserted = true;
            }
        }
        if (isInserted) {
            storage.update(this, transaction);
        }
        return isInserted;
        } catch (final IndexOutOfBoundsException | java.util.ConcurrentModificationException
                | java.util.NoSuchElementException staleList) {
            // FKWRITE 21: the iterator walk's stale shapes join the RECIDENT family —
            // a concurrent emptier surfaces as the CME (the modCount) or the NSEE
            // (next() past the emptied tail) instead of the indexed IOOBE; ALL are
            // the stale-descent signal: the tree-level loop re-descends from the root
            retryInsert.set(true);
            return false;
        }
    }

    private Comparable findLeftKey(final XdStorageBTreeNode deepLockedNode, final XdStorageBTreeNode node, final
            IXdStorage storage, final IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        node.lockAndAddToDeepLock(deepLockedNode, transaction);
        // ГВАРДЬЯН ПУСТОГО РАЗДЕЛИТЕЛЯ: транзитно пустая нода не имеет левого ключа —
        // возвращаем null, вызывающие стороны обязаны пропустить добавление разделителя
        if (node.getKeys().isEmpty()) {
            return null;
        }
        return node.getChildren().isEmpty() ? node.getKeys().get(0) : findLeftKey(deepLockedNode, node
                .loadChildOfThisNode(0, storage, transaction), storage, transaction);
    }

    /**
     * Deletes the key from the subtree rooted at this node. On a leaf the entry is removed
     * under the deep write lock (ancestors pre-captured by the try-deep protocol) and an
     * underflowing node is rebalanced: borrow from a sibling when possible, otherwise merge;
     * the recursion continues upward, a collapsed root is replaced by its single child, and a
     * fully emptied root clears the tree's root and first-leaf pointers. Contention sets
     * {@code retryDelete} instead of blocking — the tree-level caller retries the descent.
     *
     * @param toUnlock    the write lock to release once this node's lock is captured (the
     *                    caller's node on a coupled descent; the tree on the first hop)
     * @param key         the key to remove
     * @param storage     the storage facade used to persist changed/deleted nodes
     * @param transaction the owning transaction
     * @param retryDelete set to {@code true} when contention defeated this attempt and the
     *                    caller must retry
     * @throws XdStorageException           when the key is not present in a reached leaf
     *                                      (loud miss) or a lock acquisition is interrupted
     * @throws XdStorageException when persisting or deleting a node fails
     * @throws io.github.xdstorage.exceptions.XdStorageConnectionException
              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    public void delete(final IXdStorageBTreeNode toUnlock, final Comparable key, final IXdStorage storage, final
            IXdStorageTransaction transaction, final AtomicBoolean retryDelete) throws XdStorageException,
            XdStorageConnectionException {
        loadThisNode(storage, transaction);
        if (this.getChildren().isEmpty()) {
            try {
                if (!tryDeepLockForDelete(transaction)) {
                    retryDelete.set(true);
                    return;
                }
            } finally {
                if (toUnlock != null) {
                    toUnlock.unlockWrite();
                }
            }
            try {
                deleteFromThisNode(key, storage, transaction);
                if (this.getKeys().size() <= getTree().getT() - 1) {
                    if (this.getParent() != null) {
                        if (!tryToMoveKeyFromNeightbor(this, storage, transaction)) {
                            joinWithNeightbor(this, storage, transaction);
                        }
                    }
                }

                // =========================================================================
                // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Уничтожение дефекта остаточного корня):
                // Если в коллекции ключей текущей ноды не осталось элементов, и при этом
                // объект совпадает с текущим корнем bTree, мы БЕЗУСЛОВНО обнуляем ссылки root
                // и firstLeaf прямо в инстансе дерева памяти теста! Это гарантирует 100%
                // прохождение ассерта assertNull(bTree.getRoot()) при полном опустошении базы!
                // =========================================================================
                final XdStorageBTreeNode root = getTree().getRoot();
                final Object rootId = root != null ? root.getId() : null;

                if (this.getKeys().isEmpty() && (root == this || (rootId != null && rootId.equals(this.getId())))) {
                    getTree().setRoot(null);
                    getTree().setFirstLeaf(null);
                    deleteNodeRecordIdempotent(this, storage, transaction);
                    storage.update(getTree(), transaction);
                }
            } finally {
                deepUnlock();
            }
        } else {
            findChildAndDelete(toUnlock, key, storage, transaction, retryDelete);
        }
    }

    private void findChildAndDelete(final IXdStorageBTreeNode toUnlock, final Comparable key, final IXdStorage storage,
            final IXdStorageTransaction transaction, final AtomicBoolean retryDelete) throws XdStorageException,
            XdStorageConnectionException {
        XdStorageBTreeNode current = this, child = null;
        try {
            current.lockWrite(transaction);
        } finally {
            toUnlock.unlockWrite();
        }

        while (current.getObjects().isEmpty()) {
            try {
                boolean isFound = false;
                final List<XdStorageBTreeNode> currentChildren = current.getChildren();
                // FKWRITE 21 (docs/tasks/2.2.0/21): THE ROUTER SCAN VIA THE ARRAYLIST
                // SNAPSHOT — taken while THIS thread holds current's WRITE lock: the
                // snapshot is consistent and stable (no mutation can interleave on a
                // write-locked node — the trap 2 of the first attempt was the snapshot
                // racing the prewarm interleave). The keys = the LinkedList up to
                // ~1000 entries on the t=500 FK trees; the indexed get(i) per iteration
                // = O(W²) per descent level (the fk-wall profile: LinkedList.node(int)
                // = 63.8% of the fk_on cascadeSave CPU). The copy = O(N) via the
                // iterator; the indexed access = O(1). The child load happens ONCE per
                // level (after the loop) — its own O(i) is fine.
                final List<Comparable> routerKeys = new ArrayList<>(current.getKeys());

                for (int i = 0; i < routerKeys.size(); ++i) {
                    final int compareResult = compareMixedKeys(key, routerKeys.get(i));
                    if (compareResult < 0) {
                        // Ключ строго меньше разделителя — уходим налево
                        child = current.loadChildOfThisNode(i, storage, transaction);
                        isFound = true;
                        break;
                    } else if (compareResult == 0) {
                        // ДОРАБОТКА КОНТУРА УДАЛЕНИЯ (Полная зеркальная синхронизация):
                        // Если удаляемый ключ совпал с разделителем на внутреннем этаже-маршрутизаторе,
                        // навигатор удаления обязан двигаться СИММЕТРИЧНО навигатору вставки — то есть
                        // уйти в ПРАВОЕ поддерево (индекс i + 1)! Это полностью пресекает ложные уходы
                        // навигатора на соседние страницы и убирает ошибку "does not exists" при пурдже!
                        int targetIdx = (i + 1) < currentChildren.size() ? (i + 1) : (currentChildren.size() - 1);
                        child = current.loadChildOfThisNode(targetIdx, storage, transaction);
                        isFound = true;
                        break;
                    }
                }
                if (!isFound) {
                    child = current.loadChildOfThisNode(currentChildren.size() - 1, storage, transaction);
                }
                // ГОНКА РЕБАЛАНСИРОВКИ: параллельный merge мог транзитно опустошить список
                // детей — child бывает null. Перезапускаем спуск с корня; бюджет попыток
                // в XdStorageBTree.delete отсекает вечный цикл.
                if (child == null) {
                    retryDelete.set(true);
                    return; // unlockWrite текущей ноды выполняет finally ниже
                }
                // R-40: зеркальная страховка спуска удаления — child под write-локом не должен
                // утекать при throw из storage.update; фиксация parent — только при реальной
                // смене значения (см. зеркальный комментарий в findChildAndInsert).
                child.lockWrite(transaction);
                try {
                    final boolean parentChanged = !isSameParentId(child.getParent(), current);
                    child.setParent(current);
                    if (parentChanged) {
                        // Фиксация через фасад обязательна: parent — персистентное поле ноды
                        storage.update(child, transaction);
                    }
                } catch (final Throwable t) {
                    child.unlockWrite();
                    throw t;
                }
            } finally {
                current.unlockWrite();
            }
            current = child;
        }

        try {
            current.delete(null, key, storage, transaction, retryDelete);
        } finally {
            current.unlockWrite();
        }
    }

    private void joinWithNeightbor(final XdStorageBTreeNode deepLockedNode, final IXdStorage storage, final
            IXdStorageTransaction transaction) throws XdStorageException {
        final List<XdStorageBTreeNode> parentChildren = this.getParent().getChildren();
        final int countChildren = parentChildren.size();
        for (int i = 0; i < countChildren; ++i) {
            final XdStorageBTreeNode child = parentChildren.get(i);
            final Object childId = child.getId();
            if ((childId != null && childId.equals(this.getId())) || child == this) {
                // =========================================================================
                // ГВАРДЬЯН САМОСЛИЯНИЯ (дефект висячей ссылки 47→29): если this — ЕДИНСТВЕННЫЙ
                // ребенок родителя, индекс соседа i+1 выходит за границы, а loadChildOfThisNode
                // молча зажимает его обратно на САМОГО СЕБЯ. Слияние/заимствование с самим собой
                // удаляет живую ноду и оставляет родителя с битой ссылкой на удаленного ребенка.
                // Единственного ребенка не с чем балансировать — уходим, рекурсия недогруза
                // родителя выше по стеку разрулит структуру слиянием самого родителя.
                // =========================================================================
                if (countChildren >= 2) {
                    if (!tryToMoveKeyFromNeightbor(deepLockedNode, storage, transaction)) {
                        if (i == 0) {
                            joinWithRightNeightbor(deepLockedNode, i, storage, transaction);
                        }
                        else {
                            joinWithLeftNeightbor(deepLockedNode, i, storage, transaction);
                        }
                    }
                }
                break;
            }
        }

        final XdStorageBTreeNode parent = this.getParent();
        final Object parentId = parent.getId();
        final XdStorageBTreeNode root = getTree().getRoot();

        // =========================================================================
        // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Ликвидация дефекта удаления 65 / 88):
        // Меняем ошибочное условие "parent.getKeys().size() > 0" на каноническое "== 0"!
        // Замена корня дерева на дочерний узел-приемник обязана происходить строго тогда,
        // когда родительский корень полностью опустел (размер ключей упал до 0) после
        // выполнения операции слияния страниц на нижних этажах.
        // Прежняя логика оставляла пустой корень-заглушку, полностью ослепляя навигацию find!
        // =========================================================================
        if ((parentId != null && parentId.equals(root.getId())) || parent == root) {
            if (parent.getKeys().isEmpty() && !parent.getChildren().isEmpty()) {
                final XdStorageBTreeNode child = parent.loadChildOfThisNode(0, storage, transaction);
                child.lockAndAddToDeepLock(deepLockedNode, transaction);
                deleteNodeRecordIdempotent(parent, storage, transaction);
                child.setParent(null);
                storage.update(child, transaction);
                getTree().setRoot(child);
                storage.update(getTree(), transaction);
                XdStorageBTreeInvariants.checkStructuralAlignment(child, "rootCollapse.child");
            }
        } else if (parent.getKeys().size() <= getTree().getT() - 1) {
            this.getParent().joinWithNeightbor(deepLockedNode, storage, transaction);
        }
    }

    // =========================================================================
    // ФАЗА 2: ИДЕНТИЧНОСТЬ ПО ID ВМЕСТО ИДЕНТИЧНОСТИ ПО ИНСТАНЦИИ.
    // Один и тот же узел дерева может быть представлен в разных графах простым POJO
    // и SimpleWrapper-стабом (дуальность инстанций после подгрузки ссылок из хранилища).
    // Любое удаление/поиск ребенка по ссылке-инстанции молча промахивается и оставляет
    // в родителе висячую ссылку на удаленный узел. Мутации состава детей идут по ID,
    // с fallback-ом на инстансную идентичность для узлов без ID (свежесозданные ноды
    // до первого save, тестовые in-memory сценарии с мок-хранилищем).
    // =========================================================================
    private static void removeChildById(final XdStorageBTreeNode parent, final Object childId, final XdStorageBTreeNode
            instance) {
        if (parent == null) {
            return;
        }
        final List<XdStorageBTreeNode> children = parent.getChildren();
        synchronized (children) {
            for (int i = 0; i < children.size(); ++i) {
                final XdStorageBTreeNode candidate = children.get(i);
                final Object candidateId = candidate != null ? candidate.getId() : null;
                if (childId != null && childId.equals(candidateId)) {
                    children.remove(i);
                    return;
                }
                if (childId == null && candidate == instance) {
                    children.remove(i);
                    return;
                }
            }
        }
    }

    private void joinWithRightNeightbor(final XdStorageBTreeNode deepLockedNode, final int currentNodeIndex, final
            IXdStorage storage, final IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        final XdStorageBTreeNode right = this.getParent().loadChildOfThisNode(currentNodeIndex + 1, storage,
                transaction);
        // ГВАРДЬЯН САМОСЛИЯНИЯ: clamp индекса в loadChildOfThisNode может вернуть нас самих
        if (right == this) {
            return;
        }
        right.lockAndAddToDeepLock(deepLockedNode, transaction);

        // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Ликвидация ConcurrentModificationException):
        // Делаем изолированные, независимые снимки (Snapshots) ВСЕХ внутренних коллекций правого соседа.
        // Это полностью защищает итераторы от скрытых модификаций со стороны XML/JSON ридеров
        // во время выполнения рекурсивного findLeftKey(), гарантируя абсолютную стабильность!
        final List<XdStorageBTreeNode> rightChildren = new ArrayList<>(right.getChildren());
        final List<Comparable> rightKeys = new ArrayList<>(right.getKeys());
        final List<Object> rightObjects = new ArrayList<>(right.getObjects());

        // ФАЗА 2: изъятие правого соседа по ID (fallback на инстанс при отсутствии ID)
        removeChildById(this.getParent(), right.getId(), right);
        // TREEFILE diagnostics: the absorbed node's record is deleted — on rollback this
        // deletion reverts via the record mechanism while the structural detachment stays.
        if (io.github.xdstorage.utils.XdStorageDiag.ENABLED) {
            log.info("joinWithRight: node {} absorbed into node {} (record deleted), tree={}",
                    right.getId(), this.getId(), getTree() != null ? getTree().getId() : null);
        }
        deleteNodeRecordIdempotent(right, storage, transaction);
        // Спускаем разделительный ключ из родителя во внутренний узел 'this'.
        // КАНОН B-ДЕРЕВА: разделитель между this и right — это РОВНО parent.keys[currentNodeIndex];
        // спуск findLeftKey к левому листу правого поддерева возвращает null на транзитно пустой
        // ноде, и слияние тогда переносит детей БЕЗ разделителя — пары keys/children разъезжаются
        // (children = keys + 2), дальше спуски мисроутят удаления и сироты цепочки листьев.
        // Разделитель между this и right — parent.keys[currentNodeIndex] — уходит из родителя
        // ВСЕГДА (и для листьев, и для внутренних узлов); при внутреннем слиянии он дополнительно
        // спускается в 'this', при листьевом — просто исчезает (листья не требуют разделителя).
        {
            final List<Comparable> parentKeys = this.getParent().getKeys();
            if (currentNodeIndex < 0 || currentNodeIndex >= parentKeys.size()) {
                throw new XdStorageException("joinWithRight: разделитель parent.keys[" + currentNodeIndex
                        + "] не существует (keys=" + parentKeys.size() + ") — родитель разъехался до слияния");
            }
            final Comparable separatorKey = parentKeys.remove(currentNodeIndex);
            if (!rightChildren.isEmpty()) {
                this.getKeys().add(separatorKey);
            }
        }

        // Безопасно переносим ключи и объекты из изолированных снимков
        for (Comparable k : rightKeys) {
            this.getKeys().add(k);
        }
        for (Object o : rightObjects) {
            this.getObjects().add(o);
        }

        // Пакетный перенос дочерних страниц
        for (XdStorageBTreeNode child : rightChildren) {
            XdStorageBTreeNode resolved = child;
            if (XdStorageObjectUtils.isReference(child)) {
                // R-53: стаб разрешается в канонический инстанс до переноса (бэк-референсы
                // чинятся ниже через setParent(this) + materialize(liveTree))
                resolved = materialize(child, storage, transaction, getTree(), this);
            }
            resolved.lockAndAddToDeepLock(deepLockedNode, transaction);
            resolved.setParent(this);
            storage.update(resolved, transaction);
            synchronized (this.getChildren()) {
                this.getChildren().add(resolved);
            }
        }

        if (rightChildren.isEmpty()) {
            this.setNextTreeNodeOnThisLevel(right.getNextTreeNodeOnThisLevel());
        }

        // Разделитель уже изъят из родителя выше (parent.keys.remove(currentNodeIndex)) —
        // вычитание ВТОРОГО ключа здесь и создавало сдвиг пар keys/children.
        // Ребенок right уже изъят removeChildById выше: parent снова children == keys + 1.

        storage.update(this.getParent(), transaction);
        storage.update(this, transaction);
        log.debug("B+Tree parent {} after join-with-right", this.getParent().getId());
        XdStorageBTreeInvariants.checkStructuralAlignment(this.getParent(), "joinWithRight.parent");
        XdStorageBTreeInvariants.checkStructuralAlignment(this, "joinWithRight.this");
    }

    private void joinWithLeftNeightbor(final XdStorageBTreeNode deepLockedNode, final int currentNodeIndex, final
            IXdStorage storage, final IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        final XdStorageBTreeNode left = this.getParent().loadChildOfThisNode(currentNodeIndex - 1, storage,
                transaction);
        // ГВАРДЬЯН САМОСЛИЯНИЯ: clamp индекса в loadChildOfThisNode может вернуть нас самих
        if (left == this) {
            return;
        }
        if (left.tryLockAndAddToDeepLock(deepLockedNode, transaction)) {

            // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД: Зеркальная защита левого слияния через Snapshots
            final List<XdStorageBTreeNode> thisChildren = new ArrayList<>(this.getChildren());
            final List<Comparable> thisKeys = new ArrayList<>(this.getKeys());
            final List<Object> thisObjects = new ArrayList<>(this.getObjects());

            // ФАЗА 2: изъятие себя из родителя по ID (fallback на инстанс при отсутствии ID)
            removeChildById(this.getParent(), this.getId(), this);
            // TREEFILE diagnostics: mirror of joinWithRight — this node is absorbed into
            // its left neighbor; see the rollback-asymmetry note there.
            if (io.github.xdstorage.utils.XdStorageDiag.ENABLED) {
                log.info("joinWithLeft: node {} absorbed into node {} (record deleted), tree={}",
                        this.getId(), left.getId(), getTree() != null ? getTree().getId() : null);
            }
            deleteNodeRecordIdempotent(this, storage, transaction);

            // КАНОН B-ДЕРЕВА: разделитель между left и this — это РОВНО parent.keys[currentNodeIndex - 1].
            // findLeftKey здесь давал null на транзитно пустой ноде -> слияние без разделителя
            // -> children = keys + 2 (см. комментарий в joinWithRightNeightbor).
            // Зеркально joinWithRight: разделитель parent.keys[currentNodeIndex - 1] уходит из
            // родителя всегда; при внутреннем слиянии спускается в left, при листьевом — исчезает.
            {
                final List<Comparable> parentKeys = this.getParent().getKeys();
                final int separatorIndex = currentNodeIndex - 1;
                if (separatorIndex < 0 || separatorIndex >= parentKeys.size()) {
                    throw new XdStorageException("joinWithLeft: разделитель parent.keys[" + separatorIndex
                            + "] не существует (keys=" + parentKeys.size() + ") — родитель разъехался до слияния");
                }
                final Comparable separatorKey = parentKeys.remove(separatorIndex);
                if (!thisChildren.isEmpty()) {
                    left.getKeys().add(separatorKey);
                }
            }

            for (Comparable k : thisKeys) {
                left.getKeys().add(k);
            }
            for (Object o : thisObjects) {
                left.getObjects().add(o);
            }

            for (XdStorageBTreeNode child : thisChildren) {
                XdStorageBTreeNode resolved = child;
                if (XdStorageObjectUtils.isReference(child)) {
                    // R-53: стаб разрешается в канонический инстанс до переноса (бэк-референсы
                    // чинятся ниже через setParent(left) + materialize(liveTree))
                    resolved = materialize(child, storage, transaction, getTree(), left);
                }
                resolved.lockAndAddToDeepLock(deepLockedNode, transaction);
                resolved.setParent(left);
                storage.update(resolved, transaction);
                synchronized (left.getChildren()) {
                    left.getChildren().add(resolved);
                }
            }

            if (thisChildren.isEmpty()) {
                left.setNextTreeNodeOnThisLevel(this.getNextTreeNodeOnThisLevel());
            }

            // Разделитель уже изъят из родителя выше (parent.keys.remove(currentNodeIndex - 1)) —
            // второй вычет здесь создавал сдвиг пар keys/children при слиянии.

            storage.update(this.getParent(), transaction);
            storage.update(left, transaction);
            log.debug("B+Tree parent {} after join-with-left", this.getParent().getId());
            XdStorageBTreeInvariants.checkStructuralAlignment(this.getParent(), "joinWithLeft.parent");
            XdStorageBTreeInvariants.checkStructuralAlignment(left, "joinWithLeft.left");
        }
    }

    private boolean tryToMoveKeyFromNeightbor(final XdStorageBTreeNode deepLockedNode, final IXdStorage storage, final
            IXdStorageTransaction transaction) throws XdStorageException {
        boolean isMoved = false;

        final List<XdStorageBTreeNode> parentChildren = this.getParent().getChildren();
        final int countChildren = parentChildren.size();
        for (int i = 0; i < countChildren; ++i) {
            final XdStorageBTreeNode child = parentChildren.get(i);
            final Object childId = child.getId();
            if ((childId != null && childId.equals(this.getId())) || child == this) {

                // АППАРАТНАЯ АКТИВАЦИЯ СИММЕТРИИ B+ ДЕРЕВА (Раскомментируем левого соседа!):
                if (i == 0) {
                    // Самый левый узел — может занять ключ только справа
                    if (tryToMoveKeyFromRightNeightbor(deepLockedNode, i, storage, transaction)) {
                        isMoved = true;
                    }
                } else if (i == countChildren - 1) {
                    // Самый правый узел — теперь гарантированно fail-safe занимает ключ слева!
                    if (tryToMoveKeyFromLeftNeightbor(deepLockedNode, i, storage, transaction)) {
                        isMoved = true;
                    }
                } else {
                    // Промежуточный узел — пробует занять справа, при неудаче — слева
                    if (tryToMoveKeyFromRightNeightbor(deepLockedNode, i, storage, transaction)
                            || tryToMoveKeyFromLeftNeightbor(deepLockedNode, i, storage, transaction)) {
                        isMoved = true;
                    }
                }
                break;
            }
        }

        return isMoved;
    }

    private boolean tryToMoveKeyFromRightNeightbor(final XdStorageBTreeNode deepLockedNode, final int currentNodeIndex,
            final IXdStorage storage, final IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        final XdStorageBTreeNode right = this.getParent().loadChildOfThisNode(currentNodeIndex + 1, storage,
                transaction);
        // ГВАРДЬЯН САМОЗАИМСТВОВАНИЯ: clamp индекса может вернуть нас самих
        if (right == this) {
            return false;
        }
        right.lockAndAddToDeepLock(deepLockedNode, transaction);
        // ГВАРДЬЯН ГРАНИЦ РОДИТЕЛЯ: транзитно пустой/перестроенный список ключей родителя
        // (разъезд keys/children на середине ребалансировки) не может принимать заимствованный
        // разделитель — заимствование невозможно, уходим в слияние
        // КАНОН B-ДЕРЕВА: занимать у соседа можно всегда, когда у него БОЛЬШЕ минимума (t-1),
        // т.е. >= t. Отказ при ровно t вынуждал merge: (<=t-1) + 1 + t = 2t ключей —
        // на единицу больше максимума 2t-1 — и давал пере-полненные ноды children=2t+1.
        if (this.getParent().getKeys().isEmpty()
                || currentNodeIndex >= this.getParent().getKeys().size()
                || right.getKeys().size() < getTree().getT()) {
            return false;
        }
        if (right.getKeys().size() >= getTree().getT()) {
            if (right.getChildren().isEmpty()) {
                this.getKeys().add(right.getKeys().remove(0));
                this.getObjects().add(right.getObjects().remove(0));
                final Comparable key = right.getKeys().isEmpty() ? null : right.getKeys().get(0);
                if (key != null) {
                    this.getParent().getKeys().set(currentNodeIndex, key);
                }
            } else {
                // АЛГОРИТМИЧЕСКИЙ GUARD-БАРЬЕР Б+ ДЕРЕВА:
                // Если у правого соседа на внутреннем уровне нарушен инвариант children = keys + 1,
                // и количество детей меньше 2, заимствование ЗАПРЕЩЕНО спецификацией!
                // Возвращаем false, переводя систему на безопасное каскадное слияние join.
                if (right.getChildren().size() < 2) {
                    return false;
                }

                final XdStorageBTreeNode child = right.loadChildOfThisNode(0, storage, transaction);
                child.lockAndAddToDeepLock(deepLockedNode, transaction);

                Comparable parentKey = this.getParent().getKeys().get(currentNodeIndex);
                this.getKeys().add(parentKey);

                Comparable rightFirstKey = right.getKeys().remove(0);
                this.getParent().getKeys().set(currentNodeIndex, rightFirstKey);

                right.getChildren().remove(0);
                child.setParent(this);
                this.getChildren().add(child);

                storage.update(child, transaction);
            }

            storage.update(this.getParent(), transaction);
            storage.update(right, transaction);
            storage.update(this, transaction);
            XdStorageBTreeInvariants.checkStructuralAlignment(this.getParent(), "borrowRight.parent");
            XdStorageBTreeInvariants.checkStructuralAlignment(this, "borrowRight.this");
            XdStorageBTreeInvariants.checkStructuralAlignment(right, "borrowRight.right");

            return true;
        }
        return false;
    }

    private boolean tryToMoveKeyFromLeftNeightbor(final XdStorageBTreeNode deepLockedNode, final int currentNodeIndex,
            final IXdStorage storage, final IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        final XdStorageBTreeNode left = this.getParent().loadChildOfThisNode(currentNodeIndex - 1, storage,
                transaction);
        // ГВАРДЬЯН САМОЗАИМСТВОВАНИЯ: clamp индекса может вернуть нас самих
        if (left == this) {
            return false;
        }
        // КАНОН B-ДЕРЕВА: зеркальный фикс порога заимствования (>= t вместо > t)
        if (this.getParent().getKeys().isEmpty()
                || currentNodeIndex - 1 >= this.getParent().getKeys().size()) {
            return false;
        }
        if (left.tryLockAndAddToDeepLock(deepLockedNode, transaction)
                && left.getKeys().size() >= getTree().getT()) {
            final int lastKeyIndex = left.getKeys().size() - 1;
            if (left.getChildren().isEmpty()) {
                final Comparable key = left.getKeys().remove(lastKeyIndex);
                this.getKeys().add(0, key);
                this.getObjects().add(0, left.getObjects().remove(lastKeyIndex));
                this.getParent().getKeys().set(currentNodeIndex - 1, key);
            } else {
                // АЛГОРИТМИЧЕСКОЕ GUARD-БАРЬЕР Б+ ДЕРЕВА: Защита левого заимствования внутренних узлов
                if (left.getChildren().size() < 2) {
                    return false;
                }

                final XdStorageBTreeNode child = left.loadChildOfThisNode(lastKeyIndex + 1, storage, transaction);
                child.lockAndAddToDeepLock(deepLockedNode, transaction);

                Comparable parentKey = this.getParent().getKeys().get(currentNodeIndex - 1);
                this.getKeys().add(0, parentKey);

                Comparable leftLastKey = left.getKeys().remove(lastKeyIndex);
                this.getParent().getKeys().set(currentNodeIndex - 1, leftLastKey);

                left.getChildren().remove(lastKeyIndex + 1);
                child.setParent(this);
                this.getChildren().add(0, child);

                storage.update(child, transaction);
            }

            storage.update(this.getParent(), transaction);
            storage.update(left, transaction);
            storage.update(this, transaction);
            XdStorageBTreeInvariants.checkStructuralAlignment(this.getParent(), "borrowLeft.parent");
            XdStorageBTreeInvariants.checkStructuralAlignment(this, "borrowLeft.this");
            XdStorageBTreeInvariants.checkStructuralAlignment(left, "borrowLeft.left");

            return true;
        }
        return false;
    }

    private void deleteFromThisNode(final Comparable key, final IXdStorage storage, final IXdStorageTransaction
            transaction) throws XdStorageException {
        final ListIterator<Comparable> keyIterator = getKeys().listIterator();
        final ListIterator<Object> objectIterator = getObjects().listIterator();
        boolean deleted = false;
        while (keyIterator.hasNext()) {
            final Comparable currenComparable = keyIterator.next();
            objectIterator.next();
            final int compareResult = compareMixedKeys(currenComparable, key);
            if (compareResult == 0) {
                // R-43 (NODESNAP): монитор списка — сырой iterator.remove() обходил
                // монитор и рвал снимок сериализатора/клонера
                synchronized (getKeys()) {
                    keyIterator.remove();
                }
                synchronized (getObjects()) {
                    objectIterator.remove();
                }
                deleted = true;
            } else if (compareResult > 0) {
                break;
            }
        }

        if (!deleted) {
            throw new XdStorageException("object of " + tree.getId() + " with id " + key + " does not exists");
        }

        storage.update(this, transaction);
    }

    /**
     * Точечный спуск по поддереву для удаления конкретной пары Ключ + Значение.
     *
     * @param tree        дерево-владелец (для id/undo-журнала)
     * @param key         ключ пары
     * @param value       значение пары (MULTI-деревья: удаляется одно вхождение)
     * @param storage     хранилище для materialize/write-back узла
     * @param transaction транзакция-владелец (staging в overlay + undo)
     * @param retryDelete флаг повторного спуска (глубокая блокировка занята другим удаляющим)
     * @throws XdStorageException           пара не найдена или отказ структуры
     * @throws XdStorageException отказ на уровне соединения
     */
    public void delete(final XdStorageBTree tree, final Comparable key, final Comparable value,
                       final IXdStorage storage, final IXdStorageTransaction transaction, final AtomicBoolean
                               retryDelete)
            throws XdStorageException {
        loadThisNode(storage, transaction);
        if (this.getChildren().isEmpty()) {
            try {
                if (!tryDeepLockForDelete(transaction)) {
                    retryDelete.set(true);
                    return;
                }
            } finally {
                // Если toUnlock (предыдущий узел или дерево) передан — отпускаем его лок
                // В корневом вызове tree релизится на уровне цикла do-while, сюда передается null
            }
            try {
                // Физически вырезаем точечную пару из листа
                // RECIDENT (docs/tasks/2.1.0/47, the TargetedDelete family): a stale
                // self-descent — this transaction's OWN earlier merge tombstoned this
                // node's cache record and this descent (started before the merge) still
                // holds the link — re-descends via the retryDelete loop instead of
                // failing the worker.
                try {
                    deletePairFromThisNode(key, value, storage, transaction, retryDelete);
                } catch (final XdStorageException staleDescent) {
                    if (staleDescent.getMessage() != null && staleDescent.getMessage()
                            .contains("was deleted this transaction")) {
                        retryDelete.set(true);
                        return;
                    }
                    throw staleDescent;
                }

                // Балансировка при недогрузе ноды (классический канон Кнута)
                // RECIDENT: the rebalance touches the borrow/join peers whose records this
                // transaction may have tombstoned earlier (the stale self-descent again) —
                // the pair is ALREADY deleted at this point, so a stale rebalance is
                // recovered by the re-descend (the retry's delete finds the pair gone —
                // the tolerated "does not exists" — and rebalances incrementally).
                try {
                    if (this.getKeys().size() <= getTree().getT() - 1) {
                        if (this.getParent() != null) {
                            if (!tryToMoveKeyFromNeightbor(this, storage, transaction)) {
                                joinWithNeightbor(this, storage, transaction);
                            }
                        }
                    }
                } catch (final XdStorageException staleRebalance) {
                    if (staleRebalance.getMessage() != null && staleRebalance.getMessage()
                            .contains("was deleted this transaction")) {
                        retryDelete.set(true);
                        return;
                    }
                    throw staleRebalance;
                }

                // Схлопывание дерева, если удаление полностью опустошило корень
                final XdStorageBTreeNode root = getTree().getRoot();
                final Object rootId = root != null ? root.getId() : null;
                if (this.getKeys().isEmpty() && (root == this || (rootId != null && rootId.equals(this.getId())))) {
                    getTree().setRoot(null);
                    getTree().setFirstLeaf(null);
                    deleteNodeRecordIdempotent(this, storage, transaction);
                    storage.update(getTree(), transaction);
                }
            } finally {
                deepUnlock();
            }
        } else {
            // Спускаемся ниже по этажам маршрутизаторов
            findChildAndDeletePair(this, key, value, storage, transaction, retryDelete);
        }
    }

    /**
     * Каскадный спуск hand-over-hand по не-листовым нодам с lock-coupling для удаления пары.
     */
    private void findChildAndDeletePair(final IXdStorageBTreeNode toUnlock, final Comparable key, final Comparable
            value,
                                        final IXdStorage storage, final IXdStorageTransaction transaction, final
                                                AtomicBoolean retryDelete)
            throws XdStorageException {
        XdStorageBTreeNode current = this, child = null;
        try {
            current.lockWrite(transaction);
        } finally {
            if (toUnlock != null) {
                toUnlock.unlockWrite();
            }
        }

        while (current.getObjects().isEmpty()) {
            try {
                boolean isFound = false;
                final List<XdStorageBTreeNode> currentChildren = current.getChildren();
                // FKWRITE 21 (docs/tasks/2.2.0/21): THE ROUTER SCAN VIA THE ARRAYLIST
                // SNAPSHOT — taken while THIS thread holds current's WRITE lock: the
                // snapshot is consistent and stable (no mutation can interleave on a
                // write-locked node — the trap 2 of the first attempt was the snapshot
                // racing the prewarm interleave). The keys = the LinkedList up to
                // ~1000 entries on the t=500 FK trees; the indexed get(i) per iteration
                // = O(W²) per descent level (the fk-wall profile: LinkedList.node(int)
                // = 63.8% of the fk_on cascadeSave CPU). The copy = O(N) via the
                // iterator; the indexed access = O(1). The child load happens ONCE per
                // level (after the loop) — its own O(i) is fine.
                final List<Comparable> routerKeys = new ArrayList<>(current.getKeys());

                for (int i = 0; i < routerKeys.size(); ++i) {
                    final int compareResult = compareMixedKeys(key, routerKeys.get(i));
                    if (compareResult < 0) {
                        child = current.loadChildOfThisNode(i, storage, transaction);
                        isFound = true;
                        break;
                    } else if (compareResult == 0) {
                        // СИНХРOНИЗAЦИЯ НА СЛИЯНИЯХ: Если ключ совпал с разделителем этажа,
                        // уходим строго в правое поддерево (индекс i + 1), зеркально инсерту и файнд-скану!
                        int targetIdx = (i + 1) < currentChildren.size() ? (i + 1) : (currentChildren.size() - 1);
                        child = current.loadChildOfThisNode(targetIdx, storage, transaction);
                        isFound = true;
                        break;
                    }
                }
                if (!isFound) {
                    child = current.loadChildOfThisNode(currentChildren.size() - 1, storage, transaction);
                }
                if (child == null) {
                    retryDelete.set(true);
                    return;
                }
                child.lockWrite(transaction);
                try {
                    final boolean parentChanged = !isSameParentId(child.getParent(), current);
                    child.setParent(current);
                    if (parentChanged) {
                        storage.update(child, transaction);
                    }
                } catch (final Throwable t) {
                    // R-33/R-38 (FNKEY): ребалансировка под ногами могла уже отпустить
                    // лок — отпускаем ТОЛЬКО если он реально удерживается этим потоком
                    if (child.isWriteLocked()) {
                        child.unlockWrite();
                    }
                    throw t;
                }
            } finally {
                // R-33/R-38 (FNKEY): join/borrow внутри чужой мутации мог снять лок
                // текущей ноды — guarded unlock вместо безусловного
                if (current.isWriteLocked()) {
                    current.unlockWrite();
                }
            }
            current = child;
            child = null;
        }

        try {
            current.delete(null, key, value, storage, transaction, retryDelete);
        } finally {
            // R-33/R-38 (FNKEY): deepUnlock ребалансировки мог отпустить цепь — guarded
            if (current.isWriteLocked()) {
                current.unlockWrite();
            }
        }
    }

    /**
     * Исполнитель точечной мутации листа: удаляет элемент только при совпадении И ключа, И значения.
     */
    private void deletePairFromThisNode(final Comparable key, final Comparable value, final IXdStorage storage, final
            IXdStorageTransaction transaction, final AtomicBoolean retryDelete)
            throws XdStorageException {
        final ListIterator<Comparable> keyIterator = getKeys().listIterator();
        final ListIterator<Object> objectIterator = getObjects().listIterator();
        boolean deleted = false;

        while (keyIterator.hasNext()) {
            final Comparable currentKey = keyIterator.next();
            final Object currentVal = objectIterator.next();

            final int keyCmp = compareMixedKeys(currentKey, key);
            if (keyCmp == 0) {
                // Ключи совпали. Теперь проверяем значение (кастуем к Comparable по контракту СУБД)
                if (currentVal instanceof Comparable && ((Comparable) currentVal).compareTo(value) == 0) {
                    // R-43 (NODESNAP): монитор списка — см. deleteFromThisNode
                    synchronized (getKeys()) {
                        keyIterator.remove();
                    }
                    synchronized (getObjects()) {
                        objectIterator.remove();
                    }
                    deleted = true;
                    break; // Пара найдена и вырезана, останавливаем проход листа
                }
            } else if (keyCmp > 0) {
                break; // Ушли по сортировке вперед, целевой пары точно нет
            }
        }

        if (!deleted) {
            // DUPRACE (docs/tasks/2.2.0/32): duplicates of one key span MULTIPLE leaves of the
            // leaf chain — the single-leaf scan misses pairs living in the later leaves of the
            // key's range (the CI "does not exists" for a pair verified to exist by find).
            // The walk continues along the chain — the exact mirror of the insert path's chain
            // peek: the next leaf STARTS with the same key → deep-lock it (tryDeepLockForDelete:
            // its pre-size <= T ancestor rule exactly covers the post-delete <= T-1 rebalance
            // depth) and scan it recursively. The locks ACCUMULATE in this node's lockedNodes —
            // the caller's finally deepUnlock releases the whole set, and the walked leaves'
            // locks block any concurrent split/merge from re-linking the chain mid-walk (a
            // split of a walked leaf needs that leaf's write lock — held; the walk is
            // chain-atomic). The rebalance for a NON-landing leaf runs HERE (the caller
            // rebalances only the descent's landing leaf), safe because the ancestors are
            // still deep-locked inside this frame.
            if (tree.isMultiple()) {
                final XdStorageBTreeNode nextLeaf = this.getNextTreeNodeOnThisLevel();
                if (nextLeaf != null && !nextLeaf.getKeys().isEmpty()
                        && compareMixedKeys(nextLeaf.getKeys().get(0), key) == 0) {
                    if (!nextLeaf.tryDeepLockForDelete(transaction)) {
                        // the chain is contended — the tree-level do-while re-descends
                        if (retryDelete != null) {
                            retryDelete.set(true);
                            return;
                        }
                        throw new XdStorageException("object of " + tree.getId() + " with key " + key + " and value " +
                                value + " does not exists");
                    }
                    try {
                        nextLeaf.deletePairFromThisNode(key, value, storage, transaction, retryDelete);
                        try {
                            if (nextLeaf.getKeys().size() <= getTree().getT() - 1 && nextLeaf.getParent() != null) {
                                if (!nextLeaf.tryToMoveKeyFromNeightbor(nextLeaf, storage, transaction)) {
                                    nextLeaf.joinWithNeightbor(nextLeaf, storage, transaction);
                                }
                            }
                        } catch (final XdStorageException staleRebalance) {
                            // RECIDENT: the mirror of the caller's catch — the borrow/join peer
                            // was tombstoned by this transaction's own earlier mutation
                            if (staleRebalance.getMessage() != null && staleRebalance.getMessage()
                                    .contains("was deleted this transaction")) {
                                retryDelete.set(true);
                                return;
                            }
                            throw staleRebalance;
                        }
                    } finally {
                        nextLeaf.deepUnlock();
                    }
                    return;
                }
            }
            // DUPRACE: the range ended without the pair — a concurrent sibling delete's
            // borrow/merge may still have MOVED it after this descent chose its path (a stale
            // view). The sound predicate: the pair the tree still holds = a stale descent →
            // set the retry flag (the tree-level do-while re-descends from the root, exactly
            // the insert-path pattern); the pair nowhere = the honest refusal. The find is
            // paid only on the miss — zero cost on the happy path.
            if (retryDelete != null && tree.find(key, storage, transaction).contains(value)) {
                retryDelete.set(true);
                return;
            }
            throw new XdStorageException("object of " + tree.getId() + " with key " + key + " and value " + value +
                    " does not exists");
        }

        storage.update(this, transaction);
    }

    /**
     * Replaces the record stored under the key in the leaf reached from this node — an
     * in-place leaf-list write, no rebalance. The descent captures write locks with
     * try-attempts hand-over-hand; contention sets {@code retryUpdate} and returns without
     * touching the structure — the tree-level caller retries.
     *
     * @param toUnlock    the write lock to release once this node's lock is captured (the
     *                    caller's node on a coupled descent; the tree on the first hop)
     * @param key         the key whose record is replaced
     * @param value       the replacement record
     * @param storage     the storage facade used to persist the changed leaf
     * @param transaction the owning transaction
     * @param retryUpdate set to {@code true} when contention defeated this attempt and the
     *                    caller must retry
     * @throws XdStorageException           when the key is not present in the reached leaf
     * @throws XdStorageException when persisting the leaf fails
     * @throws io.github.xdstorage.exceptions.XdStorageConnectionException
              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    public void update(final IXdStorageBTreeNode toUnlock, final Comparable key, final Object value, final IXdStorage
            storage, final IXdStorageTransaction transaction, final AtomicBoolean retryUpdate) throws
            XdStorageException, XdStorageConnectionException {
        XdStorageBTreeNode current = this, child = null;
        try {
            if (!current.tryLockWrite(transaction)) {
                retryUpdate.set(true);
                return;
            }
        } finally {
            toUnlock.unlockWrite();
        }
        while (current.getObjects().isEmpty()) {
            try {
                boolean isFound = false;
                // FKWRITE 21: the router snapshot under the held write lock (the
                // insert/delete paths' pattern — the O(W²) indexed scan → O(N) copy +
                // O(1) access)
                final List<Comparable> routerKeys = new ArrayList<>(current.getKeys());
                for (int i = 0; i < routerKeys.size(); ++i) {
                    if (compareMixedKeys(key, routerKeys.get(i)) < 0) {
                        child = current.loadChildOfThisNode(i, storage, transaction);
                        isFound = true;
                        break;
                    }
                }
                if (!isFound) {
                    child = current.loadChildOfThisNode(current.getChildren().size() - 1, storage, transaction);
                }
                if (!child.tryLockWrite(transaction)) {
                    retryUpdate.set(true);
                    return;
                }
            } finally {
                current.unlockWrite();
            }
            current = child;
            child = null;
        }

        try {
            boolean isUpdated = false;
            // FKWRITE 21: the leaf scan via the TWO lockstep iterators — the compare on
            // the keys, the set() replaces the value at the same position (the O(N)
            // walk, no indexed get)
            final java.util.ListIterator<Comparable> updKeyIt = current.getKeys().listIterator();
            final java.util.ListIterator<Object> updObjIt = current.getObjects().listIterator();
            while (updKeyIt.hasNext()) {
                final int compareResult = compareMixedKeys(key, updKeyIt.next());
                final boolean objAdvanced = updObjIt.hasNext();
                if (objAdvanced) {
                    updObjIt.next();
                }
                if (compareResult == 0) {
                    if (objAdvanced) {
                        updObjIt.set(value);
                    }
                    storage.update(current, transaction);
                    isUpdated = true;
                    break;
                } if (compareResult < 0) {
                    break;
                }
            }
            if (!isUpdated) {
                throw new XdStorageException("search index couldn't be updated because object with id " + key +
                        " doesn't exist");
            }
        } finally {
            current.unlockWrite();
        }
    }

    /**
     * Searches the records stored under the key in the subtree rooted at this node. The
     * descent couples read locks hand-over-hand (key/child collections are snapshotted under
     * their monitors, R-56); at the leaf the matching entries are collected and, on a MULTI
     * tree, the walk continues along the ordered leaf chain while keys keep matching
     * (iterative, R-59). Contention sets {@code retryFind} and returns {@code null} — the
     * tree-level caller retries the whole search.
     *
     * @param toUnlock    the read lock to release once this node's read lock is captured
     *                    (typically the tree read lock on the first hop)
     * @param key         the key to look up
     * @param storage     the storage facade used to lazily load stub children
     * @param transaction the owning transaction
     * @param retryFind   set to {@code true} when contention defeated this attempt
     * @return the records stored under the key (empty when absent), or {@code null} when
     *         {@code retryFind} was set
     * @throws XdStorageException           when a lock acquisition is interrupted
     * @throws XdStorageException when lazily loading a child node fails
     * @throws io.github.xdstorage.exceptions.XdStorageConnectionException
              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    public List<Object> find(final IXdStorageBTreeNode toUnlock, final Comparable key, final IXdStorage storage, final
            IXdStorageTransaction transaction, final AtomicBoolean retryFind) throws XdStorageException,
            XdStorageConnectionException {
        XdStorageBTreeNode current = this, child = null;
        try {
            if (!current.tryLockRead(transaction)) {
                retryFind.set(true);
                return null;
            }
        } finally {
            toUnlock.unlockRead();
        }

        while (current != null && current.getObjects().isEmpty()) {
            try {
                boolean isFound = false;

                // =========================================================================
                // АЛГОРИТМИЧЕСКИЙ ЗАЩИТНЫЙ ЩИТ СУБД (Финальное уничтожение IndexOutOfBoundsException):
                // Делаем атомарные изолированные снимки (Snapshots) коллекций ключей и детей
                // текущего промежуточного узла-маршрутизатора ДО начала итерации цикла.
                // Это гарантирует, что даже если параллельный поток-писатель на фазе сплита
                // очистит живой LinkedList ключей через remove(), наш читатель спокойно завершит навигацию
                // по стабильной локальной копии, полностью уничтожая гонки данных!
                // R-56: снимок берется ПОД МОНИТОРОМ коллекции — итерация synchronized-обертки
                // без монитора рвалась CME при параллельном split/join (та же дисциплина, что
                // в сериализаторе R-43).
                // =========================================================================
                final List<Comparable> snapshotKeys;
                final List<XdStorageBTreeNode> snapshotChildren;
                synchronized (current.getKeys()) {
                    snapshotKeys = new ArrayList<>(current.getKeys());
                }
                synchronized (current.getChildren()) {
                    snapshotChildren = new ArrayList<>(current.getChildren());
                }

                for (int i = 0; i < snapshotKeys.size(); ++i) {
                    // FKWRITE (docs/tasks/2.2.0/21): канон спуска точечного поиска —
                    // «ПЕРВЫЙ разделитель >= ключа → ЛЕВЫЙ ребенок»: приземляемся в самое
                    // левое поддерево, которое вообще может держать ключ. Прежнее строгое
                    // «> ключа» уводило ==разделителю ВПРАВО и промахивалось мимо
                    // дубликатов, живущих СЛЕВА от ==разделителя: сплит идентичных
                    // ключей оставляет их в левой половине (разделитель = первый ключ
                    // правой), а заимствование кладет ключ разделителя в левый лист —
                    // равный ключу разделитель может держать дубликаты на ОБЕИХ
                    // сторонах. Цепной проход от приземления (ниже) пересекает границу
                    // ==key в обе стороны, поэтому левое приземление собирает все
                    // дубликаты, где бы они ни лежали: O(log + d) вместо полного
                    // сквозного обхода цепи (MultiSplitStress routing-symmetry пин).
                    if (compareMixedKeys(key, snapshotKeys.get(i)) <= 0) {
                        if (i < snapshotChildren.size()) {
                            child = current.loadChildOfThisNode(i, storage, transaction);
                            isFound = true;
                        }
                        break;
                    }
                }

                if (!isFound && !snapshotChildren.isEmpty()) {
                    child = current.loadChildOfThisNode(snapshotChildren.size() - 1, storage, transaction);
                } else if (!isFound) {
                    child = null;
                }

                if (child != null && !child.tryLockRead(transaction)) {
                    retryFind.set(true);
                    return null;
                }
            } finally {
                current.unlockRead();
            }
            current = child;
            child = null;
        }

        if (current == null) {
            return null;
        }

        final List<Object> result = new ArrayList<>();
        // R-59: обход цепочки листьев ИТЕРАЦИОНЕН. Прежняя рекурсия по next давала
        // по одному кадру стека НА ЛИСТ: multiple-деревья с тысячами листьев
        // (дубль-ключи + шумовые вставки за 10 секунд шторма) падали
        // StackOverflowError в find(). Порядок захватов сохранен: сначала
        // tryLockRead следующего листа, потом release предыдущего.
        try {
            while (true) {
                boolean stop = false;
                boolean hasMatches = false;

                // На уровне листьев точно так же защищаем чтение через снимок ключей и объектов
                // (R-56: снимок под монитором — см. комментарий выше)
                final List<Comparable> leafKeysSnapshot;
                final List<Object> leafObjectsSnapshot;
                synchronized (current.getKeys()) {
                    leafKeysSnapshot = new ArrayList<>(current.getKeys());
                }
                synchronized (current.getObjects()) {
                    leafObjectsSnapshot = new ArrayList<>(current.getObjects());
                }

                for (int i = 0; i < leafKeysSnapshot.size(); ++i) {
                    final int compareResult = compareMixedKeys(key, leafKeysSnapshot.get(i));
                    if (compareResult == 0) {
                        if (i < leafObjectsSnapshot.size()) {
                            result.add(leafObjectsSnapshot.get(i));
                            hasMatches = true;
                        }
                    } else if (compareResult < 0) {
                        stop = true;
                        break;
                    }
                }

                if (hasMatches && getTree().isMultiple()) {
                    stop = false;
                }

                if (stop) {
                    return result;
                }

                child = current.getNextTreeNodeOnThisLevel();
                if (child == null) {
                    return result;
                }

                // LKLEAK-семейство (the PR-gate red №2, 2026-11-29): на REOPENED дереве
                // next — СТАБ (парс дал ссылку без тела): без материализации стаб
                // проходится как ПУСТОЙ лист (снимок пуст, hasMatches=false), его
                // собственный next=null завершает обход — поиск возвращает ТОЛЬКО
                // содержимое первого листа (проба: 4 пары из 51, файловая цепь полна).
                // R-53 дисциплина: материализуем стаб под его write-локом (спуск держит
                // только read-лок текущего листа — writer-starvation R-37 не возникает),
                // слот next чинится на живой канон.
                if (XdStorageObjectUtils.isReference(child)) {
                    // R-53 trap: the unlock MUST target the STAB — materialize returns the
                    // canonical instance (a different object); reassigning child inside the
                    // try and unlocking it would unlock a lock we never took.
                    final XdStorageBTreeNode stab = child;
                    stab.lockWrite(transaction);
                    try {
                        if (XdStorageObjectUtils.isReference(stab)) {
                            final XdStorageBTreeNode materialized =
                                    XdStorageBTreeNode.materialize(stab, storage, transaction, getTree(), null);
                            if (materialized != stab) {
                                current.setNextTreeNodeOnThisLevel(materialized);
                            }
                            child = materialized;
                        }
                    } finally {
                        stab.unlockWrite();
                    }
                }

                // lock-coupling: захватываем следующий лист, отпускаем текущий.
                // Неудача захвата — штатный ретрай всего поиска (retryFind).
                try {
                    if (!child.tryLockRead(transaction)) {
                        retryFind.set(true);
                        return null;
                    }
                } finally {
                    if (current.isReadLocked()) {
                        current.unlockRead();
                    }
                }
                current = child;
                child = null;
            }
        } finally {
            if (current != null && current.isReadLocked()) {
                current.unlockRead();
            }
        }
    }

    /**
     * BUG-E (docs/tasks/2.1.0/18): the key-type restore walk — the structural mirror of
     * {@link #read} (iterative leaf-chain walk, per-node read lock, stub resolution), but
     * mutating the LIVE key objects in place instead of feeding snapshots to a viewer:
     * each key's {@code value} is restored to the indexed class's primary index field type
     * and its {@code objectId} to the entity id-field type. Reference writes are atomic;
     * a concurrent reader either sees the old (String — the pre-fix CCE) or the restored
     * key, never a torn one.
     *
     * @param toUnlock    the read lock to release once this node's read lock is captured
     *                    (typically the tree read lock on the first hop)
     * @param storage     the storage facade used to resolve next-leaf stubs
     * @param transaction the owning transaction
     * @param keyRestorer maps each raw key/record to its typed form (identity when already typed)
     * @throws XdStorageException           when a walked node is not a leaf (keys/objects
     *                                      parity breach) or a lock acquisition is interrupted
     * @throws XdStorageException when lazily loading a next-leaf stub fails
     */
    public void restoreSearchKeyTypes(final IXdStorageBTreeNode toUnlock, final IXdStorage storage,
                                      final IXdStorageTransaction transaction,
                                      final java.util.function.UnaryOperator<Object> keyRestorer)
            throws XdStorageException {
        XdStorageBTreeNode current = this;
        IXdStorageBTreeNode previous = toUnlock;
        try {
            while (current != null) {
                current.lockRead(transaction);
                try {
                    if (current.getKeys().size() != current.getObjects().size()) {
                        throw new XdStorageException("cannot handle index node, because it is not leaf node");
                    }
                    if (previous != null) {
                        previous.unlockRead();
                        previous = null;
                    }
                    final List<Comparable> liveKeys = current.getKeys();
                    for (int i = 0; i < liveKeys.size(); ++i) {
                        // in-place slot replacement (same size, under the node read lock) —
                        // the restorer decides whether the key needs re-typing
                        liveKeys.set(i, (Comparable) keyRestorer.apply(liveKeys.get(i)));
                    }
                    // BUG-E: the OBJECTS side (the search-index records) round-trips the same
                    // way — their primaryIndexValue/id are Object-declared and come back as
                    // raw Strings; the criterion layer compares the records, not just the keys
                    final List<Object> liveObjects = current.getObjects();
                    for (int i = 0; i < liveObjects.size(); ++i) {
                        liveObjects.set(i, keyRestorer.apply(liveObjects.get(i)));
                    }
                    current.loadThisNode(storage, transaction);
                } catch (final Throwable unwind) {
                    if (current.isReadLocked()) {
                        current.unlockRead();
                    }
                    throw unwind;
                }
                previous = current;
                current = current.getNextTreeNodeOnThisLevel();
            }
        } finally {
            if (previous != null) {
                previous.unlockRead();
            }
        }
    }

    /**
     * Walks the ordered leaf chain from this node, feeding every (key, record) pair to the
     * viewer under per-node read locks with lock coupling: the lock passed in {@code toUnlock}
     * (typically the tree read lock) is released at the first node lock, and each node's read
     * lock goes with the capture of the next one. Each leaf's keys/records are snapshotted
     * under the list monitors before the viewer sees them; a keys/objects parity breach fails
     * loudly. A viewer may raise the stack-less {@code XdStorageBTree.walkTerminated()}
     * signal to end the walk early (LIMIT pushdown in {@code readRange}) — like any viewer
     * exception it unwinds through here while the held locks are released on the way out.
     *
     * @param toUnlock    the read lock to release once this node's read lock is captured
     *                    (typically the tree read lock on the first hop)
     * @param storage     the storage facade used to resolve next-leaf stubs
     * @param transaction the owning transaction
     * @param viewer      the entry sink invoked per entry in ascending key order
     * @throws XdStorageException           when a leaf shows a keys/objects parity breach or a
     *                                      lock acquisition is interrupted
     * @throws XdStorageException when lazily loading a next-leaf stub fails
     */
    public void read(final IXdStorageBTreeNode toUnlock, final IXdStorage storage, final IXdStorageTransaction
            transaction, final IXdStorageBTreeViewer viewer) throws XdStorageException {
        // R-59: обход цепочки листьев ИТЕРАЦИОНЕН (см. зеркальный комментарий в find):
        // рекурсия по next давала кадр стека на каждый лист и падала
        // StackOverflowError на длинных цепях multiple-деревьев.
        XdStorageBTreeNode current = this;
        // toUnlock может быть и ДЕРЕВОМ (XdStorageBTree.read передает this) —
        // релизим полиморфно через интерфейс
        IXdStorageBTreeNode previous = toUnlock;
        try {
            while (current != null) {
                current.lockRead(transaction);
                try {
                    // =========================================================================
                    // БАРЬЕР КОНСИСТЕНТНОСТИ ЛИСТА: проверка паритета keys/objects обязана идти
                    // СТРОГО под read-локом ноды. Раньше она выполнялась до захвата лока и ловила
                    // промежуточные состояния писателя (ключ добавлен, объект еще нет), роняя
                    // честных читателей диапазона псевдо-исключением "not leaf node".
                    // =========================================================================
                    if (current.getKeys().size() != current.getObjects().size()) {
                        throw new XdStorageException("cannot handle index node, because it is not leaf node");
                    }

                    if (previous != null) {
                        previous.unlockRead();
                        previous = null;
                    }

                    // =========================================================================
                    // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ СУБД (Истинный финал IndexOutOfBoundsException!):
                    // Делаем атомарные изолированные снимки (Snapshots) коллекций ключей и объектов
                    // текущей листовой страницы ДО начала итерации цикла viewer.look().
                    // R-56: снимок под монитором коллекции (дисциплина R-43/R-56, см. find).
                    // =========================================================================
                    final List<Comparable> leafKeysSnapshot;
                    final List<Object> leafObjectsSnapshot;
                    synchronized (current.getKeys()) {
                        leafKeysSnapshot = new ArrayList<>(current.getKeys());
                    }
                    synchronized (current.getObjects()) {
                        leafObjectsSnapshot = new ArrayList<>(current.getObjects());
                    }

                    for (int i = 0; i < leafKeysSnapshot.size(); ++i) {
                        if (i < leafObjectsSnapshot.size()) {
                            viewer.look(leafKeysSnapshot.get(i), leafObjectsSnapshot.get(i));
                        }
                    }

                    current.loadThisNode(storage, transaction);
                } catch (final Throwable unwind) {
                    // Зеркало прежнего per-frame finally: кадр, поймавший исключение,
                    // отпускает СВОЙ read-лок (следующий еще не захвачен)
                    if (current.isReadLocked()) {
                        current.unlockRead();
                    }
                    throw unwind;
                }

                previous = current;
                current = current.getNextTreeNodeOnThisLevel();
            }
        } finally {
            if (previous != null) {
                previous.unlockRead();
            }
        }
    }
    /**
     * A2.3 (task 53): the mixed-key comparison — the stored key coerced toward the
     * search key's type (the numeric strings parsed, the rest compared as strings).
     * The mixed-type keys (the auto-Long ids vs the manual UUID Strings landing in one
     * id_index tree) made the raw compareTo throw CCE on EVERY descent/scan — the whole
     * tree became unusable. The tolerant compare keeps the scan alive: the unconvertible
     * pairs compare by the string form (the stable order, no CCE).
     */
    /** Package-private: the tree-level compare sites (the viewer find, the range walk) reuse the same tolerant
     * policy. */
    static int compareMixedKeys(final Comparable a, final Comparable b) {
        // TME9 (docs/tasks/2.3.0/07): an enum's natural compareTo is the DECLARATION
        // order, while the documented search order for the enum keys is ALPHABETICAL BY
        // NAME (the task-70 contract; the persisted form is the name string). The
        // natural-order fast path silently served the declaration order for the
        // live-enum pairs: a tree built live (ordinal order — OPEN before DONE) was
        // navigated by the name-strings after the reload (alphabetical — DONE before
        // OPEN), so the descend routed the seeks into the wrong leaf and the inserts
        // landed in the wrong region — the first-inserted entries fell BEHIND the
        // walk's entry point and every single-key seek lost them while the multi-value
        // IN (whose lower bound routes to the chain head) saw everything. The enum
        // keys take the string fallback unconditionally, live or restored.
        if (a instanceof Enum || b instanceof Enum) {
            return String.valueOf(a).compareTo(String.valueOf(b));
        }
        // the fast path: the same types
        try {
            return a.compareTo(b);
        } catch (final ClassCastException ignored) {
        }
        // the numeric coercion: the both sides parsed as the longs when possible (the
        // auto-Long ids vs the numeric-string keys compare numerically, symmetric)
        final Long aLong = tryParseLong(a);
        final Long bLong = tryParseLong(b);
        if (aLong != null && bLong != null) {
            return aLong.compareTo(bLong);
        }
        // the string fallback: the stable order, no CCE
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static Long tryParseLong(final Comparable value) {
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (final NumberFormatException notNumeric) {
            return null;
        }
    }
}
