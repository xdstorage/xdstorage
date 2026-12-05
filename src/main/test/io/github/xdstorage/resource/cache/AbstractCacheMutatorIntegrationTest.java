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

package io.github.xdstorage.resource.cache;

import io.github.xdstorage.btree.XdStorageBTreeNode;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.resource.XdStorageObjectOperationType;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import org.junit.jupiter.api.BeforeEach;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public abstract class AbstractCacheMutatorIntegrationTest {

    protected TestCacheContext cacheContext;
    protected XdStorageTransactionWorkspace workspace;
    protected static TestListener listener;
    protected XdStorageTransaction transaction;
    protected XdStorageCacheMutator mutator;

    @BeforeEach
    void setUp() {
        workspace = new XdStorageTransactionWorkspace();
        cacheContext = new TestCacheContext(workspace);
        listener = new TestListener();

        mutator = new XdStorageCacheMutator(cacheContext);

        // Настоящий инстанс транзакции через наследника (чтобы не мокать конструктор)
        transaction = new XdStorageTransaction(
                null, // IXdStorageTransactionManager нам не нужен для тестов мутатора
                String.valueOf(Thread.currentThread().getId()),
                null,
                100L,
                "TX_INTEGRATION_TEST"
        ) {
            // Переопределяем методы критических секций, чтобы они не падали без менеджера
            @Override public void startCriticalSection(boolean r) {}
            @Override public void finishCriticalSection() {}
        };
    }

    // --- Доменный объект для тестов ---
    protected static class TestDomainEntity {
        Long id;
        String data;
        TestDomainEntity(Long id, String data) { this.id = id; this.data = data; }
    }

    // --- Реальный Listener для сбора вызовов ---
    protected static class TestListener implements IXdStorageCacheInternalListener {
        List<Object> insertCalls = new ArrayList<>();
        List<Object[]> updateCalls = new ArrayList<>();
        List<Object> deleteCalls = new ArrayList<>();

        @Override
        public void notify(XdStorageCacheCommitPhase phase, XdStorageObjectOperationType change, Object oldObject,
                Object newObject, IXdStorageTransaction transaction) {
            if (phase == XdStorageCacheCommitPhase.PREPARE_COMMIT) {
                if (change == XdStorageObjectOperationType.Insert) {
                    insertCalls.add(newObject);
                } else if (change == XdStorageObjectOperationType.Update) {
                    updateCalls.add(new Object[]{oldObject, newObject});
                } else {
                    deleteCalls.add(oldObject);
                }
            }
        }
    }

    // --- Реальный इन-memory Контекст ---
    protected static class TestCacheContext implements XdStorageCacheContext {

        @Override
        public IXdStorageCacheInternalListener internalListener() {
            return listener;
        }
        private final Map<Object, XdStorageCacheRecord> internalRecords = new ConcurrentHashMap<>();
        private final XdStorageTransactionWorkspace workspace;
        private boolean isInfra = false;
        private Class<?> entityClass = TestDomainEntity.class;

        public TestCacheContext(XdStorageTransactionWorkspace workspace) { this.workspace = workspace; }

        public void switchToDomainMode(Class<?> clazz) { this.isInfra = false; this.entityClass = clazz; }
        public void switchToInfrastructureMode(Class<?> clazz) { this.isInfra = true; this.entityClass = clazz; }

        @Override public Map<Object, XdStorageCacheRecord> records() { return internalRecords; }
        @Override public XdStorageTransactionWorkspace workspace() { return workspace; }
        @Override public boolean isInfrastructureCache() { return isInfra; }
        @Override public boolean isStructuralNodeCache() { return isInfra && entityClass == XdStorageBTreeNode.class; }
        @Override public Class<?> entityClass() { return entityClass; }
        @Override public XdStorageIsolationLevel getIsolationLevel() { return XdStorageIsolationLevel.SNAPSHOT; }
        @Override public boolean isTransactionAlive(XdStorageTransaction tx) { return true; }

        @Override
        public XdStorageObjectIdField idField() {
            return new XdStorageObjectIdField(null, null, null, null) {
                @Override
                public Object get(Object obj) {
                    if (obj instanceof TestDomainEntity) return ((TestDomainEntity) obj).id;
                    if (obj instanceof XdStorageBTreeNode) return ((XdStorageBTreeNode) obj).getId();
                    return null;
                }
            };
        }

        @Override
        public XdStorageCacheRecord createReadRecord(Object object) {
            return XdStorageCacheRecord.newReadRecord(this, idField(), object);
        }

        @Override
        public XdStorageCacheRecord createInsertRecord(Object newObject, XdStorageTransaction transaction) {
            return XdStorageCacheRecord.newInsertRecord(this, idField(), newObject, transaction);
        }

        @Override public Object materializeForCache(Object obj) { return obj; }

        @Override
        public void insert(Object obj, XdStorageTransaction tx) throws XdStorageException {
            Object id = idField().get(obj);
            XdStorageCacheRecord rec = createInsertRecord(obj, tx);
            internalRecords.put(id, rec);
            workspace.registerMutation(tx.getTransactionId(), id, rec);
            workspace.readObjectsOf(tx).put(id, new XdStorageCacheObjectChange(obj, XdStorageCacheChange.insert, tx
                    .getTimestart()));
        }
    }
}
