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

package io.github.xdstorage.idgeneration;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.resource.IXdStorageDaoResource;
import io.github.xdstorage.resource.XdStorageAbstractResourcesManager;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.IXdStorageTransactionManager;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/** The engine's Long Hi-Lo id generator — the {@code long} twin of
 * {@link XdStorageIntegerIdGenerator} (persisted batches, prefetch, per-class locking). */
public class XdStorageLongIdGenerator implements IXdStorageIdGenerator {

    private static final Logger log = LoggerFactory.getLogger(XdStorageLongIdGenerator.class);

    private final long PART_OF_IDENTIFIERS = 100;
    private IXdStorage storage;
    private final XdStorageServicesLocator services;
    private final Map<Class<?>, Lock> lockers = new ConcurrentHashMap<>();
    private final Map<Class<?>, AtomicLong> counters = new ConcurrentHashMap<>();
    private final Map<Class<?>, Long> lastIdentifierOfPart = new ConcurrentHashMap<>();
    /** The per-class scan-mode: TRUE = the class has NO Hi-Lo counter record (the
     *  app-set-id/import shape — the ids occupied without the bookkeeping) → the
     *  first allocation performs the head-scan; FALSE = the healthy bookkeeping →
     *  the plain dense Hi-Lo. */
    private final Map<Class<?>, Boolean> scanMode = new ConcurrentHashMap<>();

    /** Builds the generator.
     *
     * @param provider the storage services locator (transaction/bookkeeping access) */
    public XdStorageLongIdGenerator(final XdStorageServicesLocator provider) {
        this.services = provider;
    }

    /** 62 IDEXTREME: flip this class into the occupied-probe scan branch. The scan
     *  re-walks forward from the current counter, probing each candidate through the
     *  re-entrant-safe load, and lands the first free id — the stale-counter rewind
     *  self-heals without the manual burn. The mode persists for the class's open
     *  lifetime (the same behaviour the import-shape classes have from the first
     *  allocation). */
    @Override
    public void rescanAfterCollisions(final Class<?> cl) {
        scanMode.put(cl, Boolean.TRUE);
        // THE HEAD-REWIND (the collab allocator-block-hole-reuse, live 2026-12-31):
        // without the counter reset the scan walked FORWARD from the exhausted
        // block — never returning to the holes of the passed blocks (the live
        // case: the counter=100, the block 101-200 occupied by the KB-era ids,
        // the holes 30-100 free and unreachable → the writes 400'd). The rewind
        // to 0 = the scan re-walks from the head, the probe skips the occupied
        // and lands in the free holes (the 0c0d64ca occupancy doctrine applied
        // to the whole id space, not just the fresh block).
        final AtomicLong counter = counters.get(cl);
        if (counter != null) {
            counter.set(0);
        }
        lastIdentifierOfPart.put(cl, 0L);
        log.warn("id generator: the collision retry exhausted for {} — the scan mode"
                + " engaged WITH the counter rewind to the head (the holes of the"
                + " passed blocks become reachable again)", cl.getName());
    }

    @Override
    public Object generate(final Class<?> cl, final IXdStorage storage, final IXdStorageTransaction transaction) throws
            XdStorageException {
        Lock locker = lockers.get(cl);
        if (locker == null) {
            lockers.putIfAbsent(cl, new ReentrantLock());
            locker = lockers.get(cl);
        }

        long identifier;
        try {
            locker.lock();

            AtomicLong counter = counters.get(cl);
            if (counter == null) {
                initIdentifiers(cl, transaction);
                counter = counters.get(cl);
            }

            // ИСПРАВЛЕНИЕ ПО ПОИНТУ Г (Prefetch Policy): the prefetch = inside the
            // head-scan/else branches below.
            // THE HEAD-SKIP (v2 of the fix): the collision-scan = ONE SHOT per class
            // per open — the FIRST allocation skips past the app-set-id-occupied head
            // (the import-restored bases: the ids occupied WITHOUT the Hi-Lo
            // bookkeeping = the counter record absent/stale). After the head = passed,
            // the plain dense Hi-Lo resumes (the density/parity preserved — the
            // stress-test contract). The per-allocation probe = the density breaker
            // (the stress-test caught it: the mock probe = the gaps).
            final boolean scan = Boolean.TRUE.equals(scanMode.get(cl));
            if (scan) {
                if (this.storage == null) {
                    this.storage = storage;
                }
                // THE SCAN BRANCH: the prefetch BEFORE every increment (the density
                // contract: the post-increment overflow = the lost id — the live-run
                // 16000-vs-16161 gap), the occupied = skipped by the probe
                long guard = 0;
                while (true) {
                    if (counter.get() + 1 >= lastIdentifierOfPart.get(cl)) {
                        takeNextPartOfIdentifiers(cl, transaction);
                    }
                    identifier = counter.incrementAndGet();
                    if (!idExists(cl, identifier, transaction)) {
                        break;   // the free id lands
                    }
                    if (++guard > 1_000_000L) {
                        throw new XdStorageException("Критический сбой Hi-Lo буфера Long: "
                                + "перебор свободных ID превысил 1 000 000 итераций");
                    }
                }
            } else {
                // THE HEALTHY-BOOKKEEPING BRANCH = the original dense Hi-Lo
                long currentVal = counter.get();
                long limit = lastIdentifierOfPart.get(cl);
                if (currentVal + 1 >= limit) {
                    takeNextPartOfIdentifiers(cl, transaction);
                }
                identifier = counter.incrementAndGet();
                if (identifier > lastIdentifierOfPart.get(cl)) {
                    log.warn("Hi-Lo buffer exhausted for {}: id {} escaped its batch",
                            cl.getName(), identifier);
                    throw new XdStorageException("Критический сбой Hi-Lo буфера Long: сгенерированный ID вышел за " +
                            "пределы пачки!");
                }
            }

        } finally {
            locker.unlock();
        }
        return identifier;
    }

    /** The id-existence probe via the storage load (the id-index seek). The direct
     *  lockIndexResource = NOT usable here: the generator runs INSIDE the caller's
     *  insert (the index resource = already locked by this tx — the re-entrant
     *  request = null, the live-run NPE). The load = goes through the services =
     *  re-entrant-safe. */
    private boolean idExists(final Class<?> cl, final long candidate,
            final IXdStorageTransaction transaction) throws XdStorageException {
        IXdStorageTransaction probeTx = transaction;
        final boolean ownTx = probeTx == null;
        if (ownTx) {
            probeTx = services.getTransactionsManager().beginTransaction(3000);
        }
        try {
            return storage.load(cl, candidate, probeTx) != null;
        } catch (final io.github.xdstorage.exceptions.XdStorageException absent) {
            return false;   // the absent id = the free candidate
        } finally {
            if (ownTx) {
                services.getTransactionsManager().rollbackTransaction(probeTx);
            }
        }
    }

    private void initIdentifiers(final Class<?> cl, final IXdStorageTransaction tx) throws XdStorageException {
        final Class<?> clRecord = XdStorageLongIdCounterRecord.class;
        final long[] newLastIdentifierOfPart = new long[1];

        java.util.concurrent.Callable<Void> task = () -> {
            final IXdStorageTransactionManager transactionsManager = services.getTransactionsManager();
            final XdStorageAbstractResourcesManager resourcesManager = services.getResourcesManager();
            final IXdStorageTransaction transaction = transactionsManager.beginTransaction(3 * 1000);
            try {
                final XdStorageClassInfo clRecordInfo = XdStorageObjectUtils.getClassInfo(clRecord);
                final IXdStorageDaoResource resource = resourcesManager.lockStructureResource(clRecordInfo,
                        (XdStorageTransaction) transaction);

                XdStorageLongIdCounterRecord record = (XdStorageLongIdCounterRecord) resource.read(cl,
                        (XdStorageTransaction) transaction);
                if (record == null) {
                    // THE IMPORT-SHAPE: no bookkeeping while the ids may be occupied —
                    // the head-scan mode for the first allocation
                    scanMode.put(cl, Boolean.TRUE);
                    newLastIdentifierOfPart[0] = PART_OF_IDENTIFIERS;
                    record = new XdStorageLongIdCounterRecord();
                    record.setCl(cl);
                    record.setCounter(newLastIdentifierOfPart[0]);
                    resource.insert(record, (XdStorageTransaction) transaction);
                } else {
                    scanMode.put(cl, Boolean.FALSE);
                    newLastIdentifierOfPart[0] = record.getCounter() + PART_OF_IDENTIFIERS;
                    record.setCounter(newLastIdentifierOfPart[0]);
                    resource.update(record, (XdStorageTransaction) transaction);
                }

                transaction.commit();
            } catch (Throwable t) {
                transaction.rollback();
                throw t; // Пробрасываем исходное исключение СУБД без искажения типа
            }
            return null;
        };

        try {
            if (services != null && services.getExecutor() != null) {
                services.getExecutor().submit(task).get();
            } else {
                task.call();
            }
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            // ИСПРАВЛЕНИЕ КОНТРАКТА ТИПОВ: Если исходной причиной является легитимный Exception СУБД,
            // мы КАТЕГОРИЧЕСКИ запрещаем оборачивать его, пробрасывая в оригинальном виде!
            if (cause instanceof XdStorageException) throw (XdStorageException) cause;
            if (cause instanceof io.github.xdstorage.exceptions.XdStorageRuntimeException) throw (io.github.xdstorage
                    .exceptions.XdStorageRuntimeException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new XdStorageException("Критический сбой инициализации Hi-Lo буфера Long", cause);
        }

        counters.put(cl, new AtomicLong(newLastIdentifierOfPart[0] - PART_OF_IDENTIFIERS));
        lastIdentifierOfPart.put(cl, newLastIdentifierOfPart[0]);
    }

    private void takeNextPartOfIdentifiers(final Class<?> cl, final IXdStorageTransaction tx) throws XdStorageException
            {
        final Class<?> clRecord = XdStorageLongIdCounterRecord.class;
        final long newLastIdentifierOfPart = lastIdentifierOfPart.get(cl) + PART_OF_IDENTIFIERS;

        java.util.concurrent.Callable<Void> task = () -> {
            final IXdStorageTransactionManager transactionsManager = services.getTransactionsManager();
            final XdStorageAbstractResourcesManager resourcesManager = services.getResourcesManager();
            final IXdStorageTransaction transaction = transactionsManager.beginTransaction(3 * 1000);
            try {
                final XdStorageClassInfo clRecordInfo = XdStorageObjectUtils.getClassInfo(clRecord);
                final IXdStorageDaoResource resource = resourcesManager.lockStructureResource(clRecordInfo,
                        (XdStorageTransaction) transaction);

                final XdStorageLongIdCounterRecord record = (XdStorageLongIdCounterRecord) resource.read(cl,
                        (XdStorageTransaction) transaction);
                if (record != null) {
                    record.setCounter(newLastIdentifierOfPart);
                    resource.update(record, (XdStorageTransaction) transaction);
                }
                transaction.commit();
            } catch (Throwable t) {
                transaction.rollback();
                throw t;
            }
            return null;
        };

        try {
            if (services != null && services.getExecutor() != null) {
                services.getExecutor().submit(task).get();
            } else {
                task.call();
            }
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof XdStorageException) throw (XdStorageException) cause;
            if (cause instanceof io.github.xdstorage.exceptions.XdStorageRuntimeException) throw (io.github.xdstorage
                    .exceptions.XdStorageRuntimeException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new XdStorageException("Критический сбой расширения пачки Hi-Lo Long", cause);
        }

        lastIdentifierOfPart.put(cl, newLastIdentifierOfPart);
    }
}
