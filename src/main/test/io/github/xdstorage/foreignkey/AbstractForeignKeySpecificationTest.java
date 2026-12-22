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

import io.github.xdstorage.*;
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.fts.XdStorageStringTermsHit;
import io.github.xdstorage.resource.XdStorageAbstractResourcesManager;
import io.github.xdstorage.resource.XdStorageCanonicalInstanceRegistry;
import io.github.xdstorage.resource.XdStorageResourceNamingService;
import io.github.xdstorage.search.query.XdStorageQueryPlan;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.structure.update.IXdStorageStructureUpdater;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassMetadataRegistry;
import org.junit.jupiter.api.BeforeEach;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public abstract class AbstractForeignKeySpecificationTest {

    protected XdStorageForeignKeyRegistry registry;
    protected XdStorageForeignKeyResourcesManager resourcesManager;
    protected XdStorageForeignKeyEngine engine;
    protected XdStorageTransaction transaction;

    protected Map<XdStorageBTreeId, XdStorageBTree> databaseStorage;
    protected XdStorageCanonicalInstanceRegistry canonicalRegistry;
    protected XdStorageResourceNamingService namingService;
    protected XdStorageConfig config;

    /**
     * MASSFILL: seeds an entity into the in-memory storage so the harness's
     * {@code load(Class, id, tx)} (a plain map lookup) resolves it. The map's declared
     * key type is the tree id, but the load path looks entities up by their raw ids —
     * this helper encapsulates the unchecked cross-type put for the tests that need
     * their entities visible to the engine (e.g. the delete-veto scenarios).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    protected void seedEntity(final Object id, final Object entity) {
        ((Map) databaseStorage).put(id, entity);
    }


    @BeforeEach
    void setUp() throws Exception {
        databaseStorage = new ConcurrentHashMap<>();
        canonicalRegistry = new XdStorageCanonicalInstanceRegistry();
        namingService = new XdStorageResourceNamingService("test_db_root", "yaml");
        registry = new XdStorageForeignKeyRegistry();

        // По умолчанию foreign keys включены согласно ТЗ (defaults to true)
        config = XdStorageConfig.defaults();

        // Полная очистка глобального JVM-wide реестра метаданных СУБД перед каждым тестом
        Field classesInfoField = XdStorageClassMetadataRegistry.class.getDeclaredField("classesInfo");
        classesInfoField.setAccessible(true);
        ((Map<?, ?>) classesInfoField.get(null)).clear();

        final io.github.xdstorage.serialization.IXdStorageObjectsReader mockReader = org.mockito.Mockito.mock(io.github
                .xdstorage.serialization.IXdStorageObjectsReader.class);
        final io.github.xdstorage.serialization.IXdStorageObjectsWriter mockWriter = org.mockito.Mockito.mock(io.github
                .xdstorage.serialization.IXdStorageObjectsWriter.class);
        // Сборка локатора сервисов на реальных in-memory структурах
        final XdStorageAbstractResourcesManager[] managerHolder = new XdStorageAbstractResourcesManager[1];
        XdStorageServicesLocator services = new XdStorageServicesLocator() {
            @Override
            public IXdFileStorage getStorage() {
                return new IXdFileStorage() {
                    @Override
                    public void registerStructureUpdater(IXdStorageStructureUpdater updater) {

                    }

                    @Override
                    public <T> java.util.List<io.github.xdstorage.XdStorageVectorHit> findNearest(
                            final Class<T> vectorClass, final float[] query, final int k) {
                        return new java.util.ArrayList<>();
                    }

                    @Override
                    public <T> java.util.List<io.github.xdstorage.XdStorageVectorHit> findNearest(
                            final Class<T> vectorClass, final float[] query, final int k,
                            final io.github.xdstorage.transaction.IXdStorageTransaction tx) {
                        return new java.util.ArrayList<>();
                    }

                    @Override
                    public io.github.xdstorage.fts.XdStorageFullTextStatus fullTextStatus(Class<?> clazz) {
                        return null;   // 47 FTS: the mock storage — the status = unused here
                    }

                    @Override
                    public List<IXdStorageStructureUpdater> executeStructureUpdate(Class<?> cl)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<T> load(Class<T> cl, IXdStoragePredicate<T> predicate)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<T> load(Class<T> cl, IXdStoragePredicate<T> predicate,
                                                  IXdStorageTransaction transaction) throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<T> load(Class<T> cl, String indexName, XdStorageSearchQuery query)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<T> load(Class<T> cl, String indexName, XdStorageSearchQuery query,
                                                  IXdStorageTransaction transaction) throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName,
                                                                        String searchText, int limit)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName,
                                                                        String searchText, int limit,
                                                                        IXdStorageTransaction transaction)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName,
                                                                        String searchText, int limit,
                                                                        boolean requireAllTerms)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName,
                                                                        String searchText, int limit,
                                                                        boolean requireAllTerms,
                                                                        IXdStorageTransaction transaction)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public long count(Class<?> cl, String indexName, XdStorageSearchQuery query)
                            throws XdStorageException {
                        return 0;
                    }

                    @Override
                    public void rebuildSearchIndex(Class<?> cl, String indexName) throws XdStorageException {

                    }

                    @Override
                    public IndexVerifyReport verifySearchIndex(Class<?> cl, String indexName)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public XdStorageQueryPlan explain(Class<?> cl, String indexName, XdStorageSearchQuery query)
                            throws XdStorageException {
                        return null;
                    }

                    @Override
                    public XdStorageQueryPlan explain(Class<?> cl, String indexName, XdStorageSearchQuery query,
                                                      IXdStorageTransaction transaction) throws XdStorageException {
                        return null;
                    }

                    @Override
                    public long count(Class<?> cl, String indexName, XdStorageSearchQuery query,
                                      IXdStorageTransaction transaction) throws XdStorageException {
                        return 0;
                    }

                    @Override
                    public <T> void watch(Class<T> cl, IXdStorageWatcher<T> watcher) throws XdStorageException {

                    }

                    @Override
                    public <T> void watch(Class<T> cl, IXdStorageWatcher<T> watcher, IXdStorageTransaction transaction)
                            throws XdStorageException {

                    }

                    @Override
                    public void backupTo(Path destination) throws XdStorageException {

                    }

                    @Override public String getName() { return "InMemoryTestStorage"; }
                    @Override public io.github.xdstorage.metrics.XdStorageMetrics getMetrics() { return null; }
                    @Override public <T> void registerTrigger(io.github.xdstorage.trigger.IXdStorageTrigger<T> t) {}
                    @Override public IXdStorageTransaction beginTransaction() { return null; }
                    @Override public IXdStorageTransaction beginTransaction(long timeout) { return null; }
                    @Override public IXdStorageTransaction beginTransaction(IXdStorageTransaction tx) { return null; }
                    @Override public IXdStorageTransaction beginTransaction(IXdStorageTransaction tx, long timeout) {
                            return null; }
                    @Override public void commitTransaction(IXdStorageTransaction tx) {}
                    @Override public void rollbackTransaction(IXdStorageTransaction tx) {}
                    @Override public void save(Object object) {}
                    @Override public void save(Object obj, IXdStorageTransaction tx) {
                        if (obj instanceof XdStorageBTree) {
                            databaseStorage.put(((XdStorageBTree) obj).getId(), (XdStorageBTree) obj);
                        }
                    }
                    @Override public void save(Collection<?> o) {}
                    @Override public void save(Collection<?> o, IXdStorageTransaction tx) {}
                    @Override public boolean has(Class<?> c, Object id) { return false; }
                    @Override public boolean has(Class<?> c, Object id, IXdStorageTransaction tx) { return false; }
                    @Override public void load(Object r) {}
                    @Override public void load(Object r, IXdStorageTransaction tx) {}
                    @Override public <T> T load(Class<T> c, Object id) { return null; }
                    @SuppressWarnings("unchecked")
                    @Override public <T> T load(Class<T> cl, Object id, IXdStorageTransaction transaction) {
                        return (T) databaseStorage.get(id);
                    }
                    @Override public void load(Collection<?> r) {}
                    @Override public void load(Collection<?> r, IXdStorageTransaction tx) {}
                    @Override public <T> Collection<T> load(Class<T> c) { return null; }
                    @Override public <T> Collection<T> load(Class<T> c, IXdStorageTransaction tx) { return null; }
                    @Override public void update(Object object) {}
                    @Override public void update(Object object, IXdStorageTransaction transaction) {}
                    @Override public void update(Collection<?> o) {}
                    @Override public void update(Collection<?> o, IXdStorageTransaction tx) {}
                    @Override public void delete(Object reference) {}
                    @Override public void delete(Object reference, IXdStorageTransaction transaction) {}
                    @Override public void delete(Collection<?> r) {}
                    @Override public void delete(Collection<?> r, IXdStorageTransaction tx) {}
                    @Override public io.github.xdstorage.transaction.IXdStorageTransactionManager
                            getTransactionManager() { return null; }
                    @Override public void shutdown() {}
                    @Override public void checkpoint() {}
                };
            }

            @Override public io.github.xdstorage.resource.IXdStorageResourceNamingService getNamingService() { return
                    namingService; }
            @Override public XdStorageCanonicalInstanceRegistry getCanonicalInstances() { return canonicalRegistry; }
            @Override public io.github.xdstorage.serialization.IXdStorageIOFactory getIoFactory() {
                // A REAL YamlIOFactory (not a bare mock): the references resource's commit
                // journal replay calls XdStorageYamlIOFactory.simpleTypeHelper() — a bare
                // mock made that NPE ("commit journal cannot be replayed").
                return new io.github.xdstorage.serialization.yaml.XdStorageYamlIOFactory(
                        new io.github.xdstorage.services.XdStorageServicesLocator() {
                            @Override public io.github.xdstorage.resource.IXdStorageResourceNamingService
                                    getNamingService() { return namingService; }
                        }, null);
            }
            @Override public io.github.xdstorage.idgeneration.IXdStorageIdGenerator getIdGenerator() { return null; }
            @Override public io.github.xdstorage.resource.XdStorageAbstractResourcesManager getResourcesManager() {
                    return managerHolder[0]; }
        };

        // MASSFILL: a REAL resources manager (was: mockResourcesManager + a mockDao whose
        // read() returned non-null ALWAYS — that stub blinded every references-based FK
        // check in the harness: isParentPersistedInIndex/isChildInParentIndex saw every id
        // as "persisted", so the pending manual-ID registration and the orphan/delete
        // vetoes could never fire). The real manager creates real on-demand resources over
        // the in-memory storage above; unsaved ids honestly read as absent.
        final io.github.xdstorage.resource.XdStorageAbstractResourcesManager realResourcesManager =
                new io.github.xdstorage.resource.XdStorageResourcesManager(services, 64);
        managerHolder[0] = realResourcesManager;

        resourcesManager = new XdStorageForeignKeyResourcesManager(services, realResourcesManager);
        engine = new XdStorageForeignKeyEngine(resourcesManager, registry, true);

        // Инициализируем транзакцию с отслеживанием rollback-only статуса
        // MASSFILL/timeout-sweeper: a short timeout lets the real background sweeper mark
        // the harness transaction rollback-only mid-test — see the mirror fix in
        // AbstractForeignKeyEngineIntegrationTest.
        transaction = new XdStorageTransaction(null, "THREAD_1", null, 600000L, "TX_1") {
            private final Set<Object> registeredResources = new HashSet<>();
            @Override public void startCriticalSection(boolean r) {}
            @Override public void finishCriticalSection() {}
            @Override public boolean isResourceRegistered(io.github.xdstorage.resource.IXdStorageResourceObject res) {
                return registeredResources.contains(res.getResourceId());
            }
            @Override public void registerResource(io.github.xdstorage.resource.IXdStorageResourceObject res, int order)
                    {
                registeredResources.add(res.getResourceId());
            }
        };
    }
}
