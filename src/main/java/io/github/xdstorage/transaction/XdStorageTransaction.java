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

package io.github.xdstorage.transaction;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.resource.IXdStorageResourceObject;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The engine's transaction implementation: the unit of atomicity over the storage's resources,
 * driven to completion by {@code XdStorageTransactionManager} (two-phase commit, rollback,
 * rollback-only sweeps). The application-facing contract is {@code IXdStorageTransaction}; this
 * class adds the internals the manager and the resources need — critical sections, nested
 * (internal) transaction tracking, the commit serial and the per-transaction commit queues.
 *
 * <p>Thread-safety: one transaction may be used from many threads at once. The manager counts
 * active threads per transaction, and a rollback requested from another thread is deferred until
 * every active thread has left; state that must stay consistent is guarded by the critical
 * section or by atomics. Nested transactions suspend on their parent and cascade rollback-only
 * downward-only — a nested rollback never poisons the parent. Timeouts are enforced lazily (at
 * lock waits, latches and the manager's sweeps), not by an expiry timer.
 *
 * <p>Engine-internal — not part of the public API.
 */
public class XdStorageTransaction implements IXdStorageTransaction {

    private static final Logger log = LoggerFactory.getLogger(XdStorageTransaction.class);

    private final IXdStorageTransactionManager manager;

    private final long timeout;

    private final String transactionThreadId;

    private final String transactionId;

    private final Long timestart;

    /**
     * Снапшот-номер транзакции: значение глобального счетчика коммитов на момент НАЧАЛА транзакции.
     * Граница видимости SNAPSHOT: запись видна в старой версии, пока ее commitSerial больше снапшот-номера.
     * Для моков (без конструктора) остается null — кэш откатывается к timestart-сравнению.
     */
    private final Long snapshotSerial;

    /**
     * Глобальный счетчик фактических коммитов (порядок коммитов, независимый от часов).
     * Начинается с 1: значение 0 зарезервировано как «нет номера» — Mockito-моки транзакций
     * возвращают 0L для неснаппированного Long, и кэш откатывает их к timestart-сравнению.
     */
    private static final AtomicLong COMMIT_SEQUENCE = new AtomicLong(1);

    /**
     * F1 (docs/tasks/2.4.0/01): реестр АКТИВНЫХ снимков — snapshotSerial каждой живой
     * транзакции со счетчиком ссылок. Кормит GC цепочек версий записей: полка хранения =
     * минимум по этому реестру. Регистрация — в конструкторе, снятие — в markFinished
     * (единственная терминальная точка менеджера). Моки не регистрируются.
     */
    private static final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.atomic.LongAdder>
            ACTIVE_SNAPSHOT_SERIALS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Полка хранения цепочек версий: минимальный активный snapshotSerial. Читатель,
     * стоящий ровно на полке, берет якорь — новейший узел на/ниже полки; мусор — строго
     * старше якоря. Нет активных читателей — Long.MAX_VALUE.
     *
     * @return the minimum active snapshot serial, or Long.MAX_VALUE with no readers
     */
    public static long minActiveSnapshotSerial() {
        long minimum = Long.MAX_VALUE;
        for (final Long serial : ACTIVE_SNAPSHOT_SERIALS.keySet()) {
            if (serial != null && serial > 0 && serial < minimum) {
                minimum = serial;
            }
        }
        return minimum;
    }

    /**
     * Allocates the next global commit serial — the engine-wide order of commits, independent of
     * wall clocks. Feeds the snapshot visibility boundary: a record written under serial N
     * becomes visible to readers whose snapshot is at least N.
     *
     * @return the next value of the global commit counter
     */
    public static long nextCommitSerial() {
        return COMMIT_SEQUENCE.incrementAndGet();
    }

    private final Set<Object> resourcesIds;

    /**
     * The resources this transaction has registered, keyed by resource id; the commit iterates
     * an isolated snapshot of it.
     */
    protected final Map<Object, IXdStorageResourceObject> resources;

    /**
     * Resources with pending changes, queued in first-phase commit order (by registration
     * priority); drained at the start of phase 1.
     */
    protected final Queue<ComparableResourceObject> forCommit;

    /**
     * Resources write-locked during the current commit; released after phase 2 or a failed-commit
     * rollback.
     */
    protected final List<IXdStorageResourceObject> lockedResources;

    // R-57: индексные ключи, успешно вставленные в живые Б+Деревья этой транзакцией, —
    // подлежат КОМПЕНСИРУЮЩЕМУ удалению при откате (деревья мутируются ин-плейс и
    // не откатываются record-механизмом; без компенсации индекс вечно указывает на
    // несуществующие записи — "cannot load by reference" у читателей сканов).
    private final java.util.List<Object[]> indexKeyDeletesForRollback =
            new java.util.ArrayList<>();

    /**
     * TREEFILE (docs/tasks/2.1.0/41): деревья, перезагруженные с закоммиченных файлов при
     * откате этой транзакции (recoverInfraFromCommittedFiles). Перезагрузка вернула ключи
     * и структуру дерева в до-транзакционное состояние ЦЕЛИКОМ — ключевые компенсации
     * для таких деревьев избыточны и пропускаются. Ключи набора — сами инстансы деревьев
     * (identity): компенсационные списки держат те же инстансы.
     */
    private final java.util.Set<Object> infraReloadedTrees =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private final java.util.List<Object[]> indexKeysForRollback =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private final AtomicReference<TransactionState> transactionState = new AtomicReference<>(TransactionState
            .InProcess);

    private final XdStorageTransaction globalTransaction;

    private final Set<String> internalTransactions = Collections.synchronizedSet(new HashSet<>());

    private final AtomicBoolean hasInternalTransactions = new AtomicBoolean(false);

    private final AtomicBoolean rollbackOnly = new AtomicBoolean(false);

    /**
     * RBCAUSE (docs/tasks/2.1.0/34): the FIRST-CAUSE record of the rollback-only mark —
     * the first mark wins (atomically), later marks only increment the repeat counter of
     * the recorded cause. {@code null} while the transaction is not marked.
     */
    private final AtomicReference<XdStorageRollbackOnlyCause> rollbackOnlyCause =
            new AtomicReference<>();

    private final AtomicLong critical = new AtomicLong(0);

    /** R-40: запас сверх таймаута внутренней tx, после которого родитель принудительно ее sweeping-откатывает. */
    private static final long INTERNAL_SWEEP_GRACE_MILLIS = 500;

    /**
     * 2.2.0/12: how long a parent's commit waits for a nested transaction that runs on
     * ANOTHER thread and is still inside its own timeout, before sweeping it. A cross-thread
     * nested transaction is outside the thread-bound contract; this bound keeps the parent
     * from holding its record locks for the nested transaction's whole timeout.
     */
    private static final long CROSS_THREAD_ABANDON_MILLIS = 5000;

    /**
     * R-45: serial коммита ЭТОЙ транзакции (0 = не коммитится). Резервируется ОДИН на всю
     * транзакцию ДО начала фаз коммита: все ее записи получают один и тот же номер, поэтому
     * читатель со снапшотом >= serial видит ЛИБО все эффекты транзакции, ЛИБО ни одного —
     * атомарность видимости между ресурсами (раньше у каждой записи был свой serial, и
     * читатель между фазами разных ресурсов видел смесь: новую систему со ссылками на
     * еще невидимые планеты — "cannot load by reference" в GraphPhantom).
     */
    private final AtomicLong commitSerial = new AtomicLong(0);

    /**
     * R-45: reserves this transaction's commit serial, once, before the commit phases start.
     * Every record this transaction writes then carries the same serial, so a snapshot reader
     * sees either all of the transaction's effects or none of them — atomic visibility across
     * resources. A no-op when a serial is already assigned.
     */
    public void assignCommitSerial() {
        commitSerial.compareAndSet(0, XdStorageTransaction.nextCommitSerial());
    }

    /** R-45: serial коммита; 0 — транзакция не в фазе коммита.
     *
     * @return the commit serial, or {@code 0} while the transaction is not committing
     */
    public long getCommitSerial() {
        return commitSerial.get();
    }

    /**
     * Creates a transaction. Root transactions pass {@code globalTransaction == null}; a nested
     * one receives its parent and is suspended on it by the manager right after creation.
     *
     * @param manager             the owning transaction manager
     * @param transactionThreadId the id string of the thread the transaction is bound to
     * @param globalTransaction   the parent transaction of a nested transaction, {@code null}
     *                            for a root transaction
     * @param timeout             the transaction timeout in milliseconds (enforced lazily)
     * @param transactionId       the unique transaction id
     */
    protected XdStorageTransaction(final IXdStorageTransactionManager manager, final String transactionThreadId,
                                   final XdStorageTransaction globalTransaction, final long timeout, final String
                                           transactionId) {
        this.manager = manager;
        this.transactionThreadId = transactionThreadId;
        this.globalTransaction = globalTransaction;
        this.timeout = timeout;
        this.transactionId = transactionId;
        this.timestart = System.nanoTime();
        this.snapshotSerial = COMMIT_SEQUENCE.get();
        this.resourcesIds = Collections.synchronizedSet(new HashSet<>());
        this.resources = new ConcurrentHashMap<>();
        this.forCommit = new PriorityBlockingQueue<>();
        this.lockedResources = new ArrayList<>();
        // F1: активный читатель регистрирует снимок — полка GC не поднимется выше его
        // номера, пока транзакция не дойдет до markFinished.
        if (snapshotSerial != null && snapshotSerial > 0) {
            ACTIVE_SNAPSHOT_SERIALS.computeIfAbsent(snapshotSerial,
                    key -> new java.util.concurrent.atomic.LongAdder()).increment();
        }
    }

    /** Снапшот-номер транзакции; null для мок-транзакций, созданных мимо конструктора.
     *
     * @return the commit-counter value observed when the transaction began, or {@code null} for
     *         mock transactions created without the constructor
     */
    public Long getSnapshotSerial() {
        return snapshotSerial;
    }

    @Override
    public IXdStorageTransactionManager<?> getTransactionManager() {
        return manager;
    }

    @Override
    public IXdStorage getStorage() {
        return manager.getStorage();
    }

    /**
     * Marks the transaction finished and wakes every thread waiting in
     * {@link #waitForFinish()}. Called by the manager once the commit, rollback or sweep has
     * fully released the transaction's resources.
     */
    public void markFinished() {
        // F1: читатель снят с учета — его снимок больше не держит версии цепочек.
        if (snapshotSerial != null && snapshotSerial > 0) {
            final java.util.concurrent.atomic.LongAdder readers = ACTIVE_SNAPSHOT_SERIALS.get(snapshotSerial);
            if (readers != null) {
                readers.decrement();
                if (readers.sum() <= 0) {
                    ACTIVE_SNAPSHOT_SERIALS.remove(snapshotSerial, readers);
                }
            }
        }
        synchronized (transactionState) {
            transactionState.set(TransactionState.Finished);
            transactionState.notifyAll();
        }
    }

    /**
     * Blocks until the transaction is finished (see {@link #markFinished()}). The manager uses
     * it when beginning a transaction after a rollback-only one: the new transaction must not
     * start before the old one has released its locks. An interrupt while waiting fails with
     * {@code XdStorageRuntimeException}.
     */
    public void waitForFinish() {
        synchronized (transactionState) {
            while (transactionState.get() != TransactionState.Finished) {
                try {
                    transactionState.wait();
                } catch (InterruptedException e) {
                    throw new XdStorageRuntimeException("invalid state of transaction " + transactionId, e);
                }
            }
        }
    }

    /**
     * The parent of a nested transaction.
     *
     * @return the parent transaction, or {@code null} for a root transaction
     */
    public XdStorageTransaction getGlobalTransaction() {
        return globalTransaction;
    }

    /**
     * The parent transaction's id.
     *
     * @return the parent transaction's id, or {@code null} for a root transaction
     */
    public String getGlobalTransactionId() {
        return globalTransaction != null ? globalTransaction.getTransactionId() : null;
    }

    /**
     * Registers a nested ("internal") transaction on this parent: the parent must wait for it
     * before its own commit/rollback (see {@link #skipOrWaitForInternalTransactions()}). Called
     * by the manager right after the nested transaction is created.
     *
     * @param internalTransactionId the id of the nested transaction
     */
    public final void suspend(final String internalTransactionId) {
        synchronized (hasInternalTransactions) {
            internalTransactions.add(internalTransactionId);
            hasInternalTransactions.set(true);
        }
    }

    /**
     * Waits until every registered nested transaction has resumed, force-sweeping the abandoned
     * ones first. A nested transaction that died on an exception before its own commit/rollback
     * would block the parent here forever while still holding its record locks, so the parent
     * sweeps: internal transactions still bound to the current thread (their scope escaped) and
     * internal transactions past their timeout (plus a small grace) are marked rollback-only and
     * handed to the manager's asynchronous rollback sweeper, which releases the suspension via
     * {@link #resume(String)}.
     */
    public final void skipOrWaitForInternalTransactions() {
        if (hasInternalTransactions.get()) {
            synchronized (hasInternalTransactions) {
                while (hasInternalTransactions.get()) {
                    // R-40: ЗАЧИСТКА БРОШЕННЫХ ВНУТРЕННИХ ТРАНЗАКЦИЙ. Если вложенная tx умерла
                    // по исключению, не дойдя до commit/rollback, ее suspend() на родителе
                    // никогда не снимется штатно: родитель навеки зависает здесь, оставаясь
                    // "живым" держателем своих record-локов — все чужие обновления его узлов
                    // отказывают вечно (детерминированный ноль прогрессов nested-стресса R-37).
                    // Истекшая по таймауту внутренняя tx отправляется в штатный откат
                    // (registerRollbackOnlyTransaction — асинхронный уборщик с барьером
                    // активных потоков), который и снимет suspend через resume().
                    boolean swept = false;
                    for (final String internalId : internalTransactions.toArray(new String[0])) {
                        final XdStorageTransaction internal = (XdStorageTransaction) manager.getTransaction(internalId);
                        if (internal == null) {
                            // Запись-мусор: tx уже завершена, но resume не дошел — снимаем сами
                            resume(internalId);
                            swept = true;
                            continue;
                        }
                        // R-41: внутренняя tx, привязанная к ТЕКУЩЕМУ потоку, брошена этим же
                        // потоком (исключение из nested-области до commit/rollback) — завершить
                        // ее некому; ждем только 3.5с зомби-окна, отравляющего чужие спуски.
                        if (!internal.isRollbackOnly() && ((XdStorageTransactionManager) manager)
                                .isTransactionBoundToCurrentThread(internalId)) {
                            log.warn("Parent transaction {} force-sweeps internal transaction {} abandoned on the " +
                                    "same thread (exception escaped its scope)",
                                    transactionId, internalId);
                            // RBCAUSE: cascadedFrom = родитель-уборщик — жертва знает, КТО ее смыл
                            internal.markSelfAndChildrenRollbackOnlyCascaded(
                                    "parent force-sweep of same-thread abandoned internal tx " + internalId, null, this
                                            .transactionId);
                            swept = true;
                            continue;
                        }
                        final long ageMillis = (System.nanoTime() - internal.getTimestart()) / 1_000_000;
                        if (ageMillis > internal.getTimeout() + INTERNAL_SWEEP_GRACE_MILLIS && !internal
                                .isRollbackOnly()) {
                            log.warn("Parent transaction {} force-sweeps expired internal transaction {} (age {} ms " +
                                    "> timeout {} ms) — it was abandoned without commit/rollback",
                                    transactionId, internalId, ageMillis, internal.getTimeout());
                            // Отравление цепочки: первый вызов каскадно помечает parent (ACID:
                            // упавшая вложенная tx обязана откатить родителя), второй — саму
                            // внутреннюю tx (ее globalTransaction уже rollback-only).
                            final String sweepSite = "parent force-sweep of expired internal tx " + internalId
                                    + " (age " + ageMillis + " ms > timeout " + internal.getTimeout() + " ms)";
                            internal.markRollbackOnly(sweepSite, null);
                            if (!internal.isRollbackOnly()) {
                                internal.markRollbackOnly(sweepSite, null);
                            }
                            manager.registerRollbackOnlyTransaction(internal);
                            swept = true;
                        }
                        // 2.2.0/12: what is left here is a nested transaction on ANOTHER thread that
                        // is still inside its own timeout (the same-thread and the expired cases are
                        // handled above). A parent that commits while its nested transaction runs
                        // elsewhere is outside the thread-bound contract; waiting out the nested
                        // transaction's whole timeout (60 s in the stress shapes) held the parent's
                        // record locks all that time. Past CROSS_THREAD_ABANDON_MILLIS it is swept
                        // like the abandoned cases — cascaded, so the parent is marked too.
                        if (ageMillis > CROSS_THREAD_ABANDON_MILLIS && !internal.isRollbackOnly()) {
                            log.warn("Parent transaction {} force-sweeps internal transaction {} running on "
                                    + "another thread (age {} ms > {} ms, inside its own timeout {} ms)",
                                    transactionId, internalId, ageMillis, CROSS_THREAD_ABANDON_MILLIS,
                                    internal.getTimeout());
                            internal.markSelfAndChildrenRollbackOnlyCascaded(
                                    "parent force-sweep of a cross-thread internal tx " + internalId,
                                    null, this.transactionId);
                            swept = true;
                        }
                    }
                    if (!swept) {
                        try {
                            hasInternalTransactions.wait(100);
                        } catch (final InterruptedException e) {
                            throw new XdStorageRuntimeException(e);
                        }
                    }
                }
            }
        }
    }

    /**
     * Removes a finished nested transaction from this parent's wait set; when the last one is
     * gone, threads waiting in {@link #skipOrWaitForInternalTransactions()} are woken.
     *
     * @param internalTransactionId the id of the finished nested transaction
     */
    public final void resume(final String internalTransactionId) {
        synchronized (hasInternalTransactions) {
            internalTransactions.remove(internalTransactionId);
            if (internalTransactions.isEmpty()) {
                hasInternalTransactions.set(false);
                hasInternalTransactions.notifyAll();
            }
        }
    }

    public long getTimeout() {
        return timeout;
    }

    @Override
    public String getTransactionThreadId() {
        return transactionThreadId;
    }

    @Override
    public String getTransactionId() {
        return transactionId;
    }

    @Override
    public long getTimestart() {
        return timestart;
    }

    /**
     * Enters a critical section, refusing when the transaction is already rollback-only: a
     * normal operation fails fast instead of doing doomed work. Convenience overload of
     * {@link #startCriticalSection(boolean)} with {@code rollback == false}.
     *
     * @throws XdStorageException declared on the entry contract; the current implementation
     *                            signals the rollback-only case with a runtime exception instead
     */
    public void startCriticalSection() throws XdStorageException {
        startCriticalSection(false);
    }

    /**
     * Enters a critical section: increments the active-operation counter so a rollback-only mark
     * requested by another thread waits (inside {@code setRollbackOnly()}) instead of yanking
     * the state away under a running operation. With {@code rollback == false} (the normal case)
     * an already rollback-only transaction fails fast with {@code XdStorageRuntimeException};
     * the rollback machinery itself passes {@code true} to enter regardless.
     *
     * @param rollback whether the caller is the rollback machinery itself (bypasses the
     *                 rollback-only fast fail)
     */
    public void startCriticalSection(boolean rollback) {
        synchronized (critical) {
            // Если транзакция УЖЕ помечена как rollback-only, и это не вызов самого отката,
            // мгновенно прерываем операцию легитимным исключением СУБД!
            if (!rollback && rollbackOnly.get())
                throw buildRollbackOnlyFailure("transaction " + transactionId +
                        " marked as rollback only and will be rolled back");
            critical.incrementAndGet();
        }
    }

    /**
     * Leaves the critical section opened by {@code startCriticalSection(...)}; when the last one
     * ends, a competing thread waiting to set the rollback-only flag is woken.
     */
    public void finishCriticalSection() {
        synchronized (critical) {
            if (critical.decrementAndGet() == 0) {
                critical.notifyAll();
            }
        }
    }

    @Override
    public boolean isRollbackOnly() {
        return rollbackOnly.get();
    }

    private void setRollbackOnly() {
        setRollbackOnly("unspecified", null, null);
    }

    /**
     * RBCAUSE: the single flag-setting chokepoint — records the first-cause at the mark
     * decision (before any wait: the cause belongs to the decision, not to the moment the
     * flag physically lands), then flips the flag.
     *
     * @param site         the marking-site descriptor
     * @param cause        the root exception at the mark site (nullable)
     * @param cascadedFrom the transaction whose failure cascaded into this mark (nullable)
     */
    private void setRollbackOnly(final String site, final Throwable cause, final String cascadedFrom) {
        recordRollbackOnlyMark(site, cause, cascadedFrom);
        synchronized (critical) {
            // ИСПРАВЛЕНИЕ: Проверяем, выполняется ли операция в контексте текущего транзакционного потока.
            // Если поток совпадает с transactionThreadId (или текущим Thread.currentThread()),
            // мы КАТЕГОРИЧЕСКИ запрещаем вызывать блокирующий critical.wait(), который усыплял поток сам в себе!
            // Взводим флаг отката атомарно, полностью ликвидируя внутритранзакционные дедлоки!
            final String currentThreadStr = String.valueOf(Thread.currentThread().getId());
            if (transactionThreadId != null && (transactionThreadId.equals(currentThreadStr) || transactionThreadId
                    .contains(currentThreadStr))) {
                rollbackOnly.set(true);
                return;
            }

            // Для сторонних конкурирующих потоков сохраняем дефолтное безопасное ожидание
            while (critical.get() > 0) {
                try {
                    critical.wait(50); // Добавляем жесткий таймаут для предотвращения бесконечного зависания узлов
                } catch (InterruptedException e) {
                    // do nothing
                }
            }
            rollbackOnly.set(true);
        }
    }

    /**
     * RBCAUSE: first-cause-wins capture. The first mark records its cause atomically and
     * logs ONE WARN (site + root exception + tx id); later marks only increment the
     * recorded cause's repeat counter — never the log.
     */
    private void recordRollbackOnlyMark(final String site, final Throwable cause, final String cascadedFrom) {
        final long txAgeMillis = (System.nanoTime() - timestart) / 1_000_000L;
        final XdStorageRollbackOnlyCause first =
                new XdStorageRollbackOnlyCause(site != null ? site : "unspecified", cause, cascadedFrom, transactionId,
                        txAgeMillis);
        if (rollbackOnlyCause.compareAndSet(null, first)) {
            if (cause != null) {
                log.warn("transaction {} marked as rollback only by {} (tx-age {} ms): {}",
                        transactionId, first.getSite(), txAgeMillis, cause.getMessage(), cause);
            } else {
                log.warn("transaction {} marked as rollback only by {} (tx-age {} ms){}",
                        transactionId, first.getSite(), txAgeMillis,
                        cascadedFrom != null ? " — cascaded from " + cascadedFrom : "");
            }
        } else {
            rollbackOnlyCause.get().incrementRepeatMarks();
        }
    }

    /**
     * RBCAUSE: builds a rollback-only failure exception from the transaction's original
     * message, appending the first-cause summary and chaining the root exception as the
     * cause (when the failure itself carries none of its own).
     *
     * @param baseMessage the historical failure message
     * @return the exception to throw
     */
    private XdStorageRuntimeException buildRollbackOnlyFailure(final String baseMessage) {
        return XdStorageRollbackOnlyCause.buildFailure(baseMessage, rollbackOnlyCause.get());
    }

    @Override
    public XdStorageRollbackOnlyCause getRollbackOnlyCause() {
        return rollbackOnlyCause.get();
    }

    @Override
    public void commit() {
        manager.commitTransaction(this);
    }

    @Override
    public void rollback() {
        manager.rollbackTransaction(this);
    }

    /**
     * A snapshot of the resources this transaction has registered (touched).
     *
     * @return a fresh collection of the registered resources
     */
    public Collection<IXdStorageResourceObject> getResources() {
        return new ArrayList<>(resources.values());
    }

    /**
     * Whether the resource is already registered in this transaction.
     *
     * @param resource the resource to test
     * @return {@code true} when the resource was registered by {@link #registerResource}
     */
    public boolean isResourceRegistered(final IXdStorageResourceObject resource) {
        return resourcesIds.contains(resource.getResourceId());
    }

    /**
     * Registers a touched resource for this transaction: adds it to the registry and queues it
     * for the commit (ordered by {@code commitOrder}, which fixes the first-phase commit order
     * across resources). Fails on a rollback-only transaction.
     *
     * @param resource    the resource the transaction touched
     * @param commitOrder the resource's position in the two-phase commit order
     * @throws XdStorageException when the transaction is marked rollback-only
     */
    public void registerResource(final IXdStorageResourceObject resource, final int commitOrder) throws
            XdStorageException {
        synchronized (critical) {
            if (rollbackOnly.get()) {
                final XdStorageRuntimeException failure = buildRollbackOnlyFailure(
                        "transaction " + transactionId + " marked as rollback only and will be rolled back");
                throw new XdStorageException(failure.getMessage(), failure.getCause());
            }

            resourcesIds.add(resource.getResourceId());
            resources.put(resource.getResourceId(), resource);
            forCommit.add(new ComparableResourceObject(resource, commitOrder));  // use priority queue
        }
    }

    /**
     * Runs the two-phase commit over the registered resources, driving the state holder through
     * its phases. Phase 1 drains the commit queue, write-locks every changed resource and lets
     * each write its changes (still invisible to other transactions); phase 2 lets every
     * registered resource clean caches and confirm versions. The per-resource change records of
     * phase 1 are collected into {@code firstPhaseCommittedResources} so a later failure can be
     * rolled back. On the first error the remaining work is skipped and the error is rethrown
     * (as {@code XdStorageRuntimeException} wrapping the cause) after the record is filled.
     *
     * @param state                        the commit-phase holder advanced during the two phases
     * @param firstPhaseCommittedResources receives the change record of every resource that
     *                                     completed phase 1
     * @throws XdStorageException declared on the commit contract; failures here surface as
     *                            {@code XdStorageRuntimeException} wrapping the cause
     */
    public void commitInternal(final XdStorageCommitTransactionStateHolder state,
                               final Map<Object, XdStorageTransactionResourceChanges> firstPhaseCommittedResources)
                                       throws XdStorageException {

        final XdStorageRuntimeException[] exceptions = new XdStorageRuntimeException[]{null};
        final AtomicBoolean hasError = new AtomicBoolean();

        // TREEOVERLAY (task 53): применяем стейдженные операции деревьев ДО drain'а очереди
        // ресурсов — применение регистрирует infra-ресурсы деревьев в TX через мутатор, и
        // только так они попадают в acquisition/фазы (записи файлов — их собственные phase-1)
        try {
            io.github.xdstorage.btree.XdStorageBTree.applyAllOverlays(this);
        } catch (final XdStorageException e) {
            // EXSURF 78: the ConnectionException is a subtype now — this catch covers it;
            // the checked failure flows to the commit path's single normalization point
            throw e;
        }

        // Переводим транзакцию в состояние подготовки коммита (Phase 1 Commit)
        state.setState(XdStorageCommitTransactionState.PREPARING);

        // ИСПРАВЛЕНИЕ МНОГОПОТОЧНОСТИ: Категорически убираем хрупкий forCommit.iterator() и it.remove()!
        // Итератор PriorityBlockingQueue не предназначен для удаления элементов "на лету" под нагрузкой.
        // Применяем пуленепробиваемый паттерн Queue Drain: сливаем элементы очереди через poll()
        // во временный локальный список, гарантируя 100% изоляцию от ConcurrentModificationException.
        final List<ComparableResourceObject> activeChangesResources = new ArrayList<>();
        ComparableResourceObject checkObject;

        // RECIDENT (docs/tasks/2.1.0/47): the LOCK acquisition order is the REVERSE of the
        // execution order. The commit locks all its changed resources up-front and holds
        // them through both phases; with the forward order a transaction acquires its
        // unique resources first and then WAITS for the shared ones (the class-wide
        // index/tree resources) while holding them — every waiter behind it inherits the
        // stall, and the queue latency cascades past the transaction budgets. The reversed
        // acquisition (the shared resources first, the unique last) means a transaction
        // only holds anything while its remaining waits are on unique/fast resources; the
        // order stays uniform across all transactions, so it remains deadlock-free. The
        // PHASE EXECUTION order below is unchanged (the durability semantics preserved).
        final List<ComparableResourceObject> acquisitionOrder = new ArrayList<>();
        while ((checkObject = forCommit.poll()) != null) {
            acquisitionOrder.add(checkObject);
        }
        // TREEOVERLAY / the convoy fix (task 53, layer 3): the READ-ONLY resources skip
        // the commit locks and the phases. A resource enters forCommit at EVERY lock
        // (registerResource at lockResource/lockIndexResource) — including the pure reads
        // (the node materializations on the find paths, the data-read cache warming).
        // Locking them serializes UNRELATED writers on the shared node/tree resources
        // (the FKBENCH t=10 convoy: the node-3.yaml commit-lock timeouts). A read-only
        // resource has nothing to write (phase-1) and nothing to publish (phase-2); its
        // read-created cache records are cleaned by the tx release/rollback through the
        // resources map, which is unaffected by this filter. The FK resource ALWAYS stays:
        // its phase-1 runs the integrity validations (the vetoes) even without write
        // changes.
        final List<ComparableResourceObject> filteredAcquisition = new ArrayList<>(acquisitionOrder.size());
        for (final ComparableResourceObject entry : acquisitionOrder) {
            final IXdStorageResourceObject candidate = entry.resource;
            final boolean fkValidationResource = candidate instanceof io.github.xdstorage.foreignkey
                    .IXdStorageForeignKeyResource;
            boolean hasWrites;
            try {
                hasWrites = candidate.hasChanges(this);
            } catch (final XdStorageException hasChangesFailure) {
                hasWrites = true; // the conservative default: lock and phase it
            }
            if (hasWrites || fkValidationResource) {
                filteredAcquisition.add(entry);
            } else {
                log.debug("commit of tx {}: read-only resource {} skipped (no write changes)",
                        transactionId, candidate.getResourceId());
            }
        }
        // TREEOVERLAY (task 53, the convoy fix): the acquisition order must be a TOTAL
        // order — the commit-order values tie across the whole INDEX band (all the
        // tree/node resources share one order), and the tie's arbitrary order differed
        // between the transactions: A held node-3 waiting node-12 while B held node-12
        // waiting node-3 — a deadlock broken only by the lock timeouts (the FKBENCH
        // 12s waits = 4 × the 3s lock timeout cycles). The tie-break by the resource id
        // (globally unique) makes the acquisition order identical in every transaction:
        // the convoy becomes a queue, never a cycle.
        filteredAcquisition.sort((a, b) -> {
            final int byPriority = -a.compareTo(b); // the reverse of the natural (execution) order
            if (byPriority != 0) {
                return byPriority;
            }
            return String.valueOf(a.resource.getResourceId())
                    .compareTo(String.valueOf(b.resource.getResourceId()));
        });

        for (final ComparableResourceObject entry : filteredAcquisition) {
            final IXdStorageResourceObject res = entry.resource;
            // RECIDENT (docs/tasks/2.1.0/47): a commit-lock timeout here is PRE-PHASE — no
            // mutation exists yet, the retry is clean. The drain-level bounded retry rides
            // out the contention spikes instead of failing workers whose turn is next.
            int lockRetry = 0;
            while (true) {
                try {
                    res.lockForCommit(this);
                    break;
                } catch (final XdStorageRuntimeException lockTimeout) {
                    final String message = lockTimeout.getMessage() != null ? lockTimeout.getMessage() : "";
                    if (lockRetry >= 2 || !message.contains("cannot be locked for commit")) {
                        throw lockTimeout;
                    }
                    ++lockRetry;
                    log.warn("commit of tx {}: resource {} lock contention (round {}) — retrying the drain",
                            transactionId, res.getResourceId(), lockRetry);
                    try {
                        Thread.sleep(50L * lockRetry);
                    } catch (final InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw lockTimeout;
                    }
                }
            }
            lockedResources.add(res);
            activeChangesResources.add(entry);
        }
        // restore the execution order for the phases
        Collections.sort(activeChangesResources);

        // Выполняем первую фазу коммита (запись изменений на диск) строго для отфильтрованных ресурсов
        XdStorageCommitSeams.fire(XdStorageCommitSeams.Point.BEFORE_FIRST_APPEND, this, null);
        // TXJOURNAL (docs/tasks/2.3.0/19): BEGIN — the commit enters the coordinator
        // journal (the v2 protocol): the tx is "committing" from the first append on.
        final boolean txJournalActive = manager instanceof XdStorageTransactionManager
                && !activeChangesResources.isEmpty();
        if (txJournalActive) {
            final io.github.xdstorage.services.XdStorageServicesLocator txServices =
                    ((XdStorageTransactionManager) manager).getServices();
            if (txServices.getStorageConfig().isAtomicCommits()) {
                try {
                    io.github.xdstorage.transaction.XdStorageTxJournalV2.begin(
                            io.github.xdstorage.transaction.XdStorageTxJournalV2.journalFile(
                                    txServices.getStorageFolder() == null ? "." : txServices
                                            .getStorageFolder()),
                            getCommitSerial(), transactionId);
                } catch (final java.io.IOException beginFailure) {
                    // the journal failure must not silently drop the coordinator record —
                    // soundness over availability, exactly like the commit marker below
                    throw new XdStorageRuntimeException("commit of transaction " + transactionId
                            + " failed to write its BEGIN to the tx journal (v2)", beginFailure);
                }
            }
        }
        for (final ComparableResourceObject resObject : activeChangesResources) {
            if (hasError.get()) {
                break;
            }

            try {
                final IXdStorageResourceObject res = resObject.resource;
                final XdStorageTransactionResourceChanges record = new XdStorageTransactionResourceChanges(res);
                firstPhaseCommittedResources.put(res.getResourceId(), record);
                res.performFirstPhaseCommit(this, record);
                // COMMITMARK: the seam BETWEEN appends — the state a crash right here
                // leaves is exactly "the earlier appends on disk, this one and the rest not"
                XdStorageCommitSeams.fire(XdStorageCommitSeams.Point.AFTER_RESOURCE_APPEND, this,
                        String.valueOf(res.getResourceId()));
                // TXJOURNAL: ENTRY — this resource's phase-1 append landed; the reference
                // (the per-resource journal keeps the detail)
                if (txJournalActive) {
                    final io.github.xdstorage.services.XdStorageServicesLocator txEntryServices =
                            ((XdStorageTransactionManager) manager).getServices();
                    if (txEntryServices.getStorageConfig().isAtomicCommits()) {
                        try {
                            io.github.xdstorage.transaction.XdStorageTxJournalV2.entry(
                                    io.github.xdstorage.transaction.XdStorageTxJournalV2.journalFile(
                                            txEntryServices.getStorageFolder() == null ? "." : txEntryServices
                                                    .getStorageFolder()),
                                    transactionId, res.getResourceId());
                        } catch (final java.io.IOException entryFailure) {
                            throw new XdStorageRuntimeException("commit of transaction " + transactionId
                                    + " failed to write its ENTRY for " + res.getResourceId()
                                    + " to the tx journal (v2)", entryFailure);
                        }
                    }
                }
            } catch (final Throwable e) {
                if (hasError.get()) {
                    break;
                }
                hasError.set(true);
                exceptions[0] = new XdStorageRuntimeException(e);
            }
        }

        if (exceptions[0] != null) {
            // TREEOVERLAY (task 53): отказ коммита ПОСЛЕ apply — undo применённых
            // операций + discard. ВАЖНО ЗДЕСЬ: rollback-only TX (в veto-пути) делает
            // rollback() через EARLY-RETURN менеджера — rollbackInternal НЕ вызывается,
            // и без этого undo применённые удаления деревьев остаются навсегда.
            try {
                io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
            } catch (final Throwable undoFailure) {
                log.error("TREEOVERLAY: undo of applied overlays failed during commit failure", undoFailure);
            }
            io.github.xdstorage.btree.XdStorageBTree.discardAllOverlays(this);
            throw exceptions[0];
        }

        // RBCOMMIT (docs/tasks/2.1.0/45): a rollback-only mark that landed mid-commit (a
        // timeout enforced at one of this transaction's own lock waits, a validation veto
        // fired on the committing thread) aborts the commit BETWEEN the phases — loudly,
        // with the recorded first-cause, so the failure compensation below runs against a
        // consistent phase-1 state instead of letting the phases finalize records a
        // compensating rollback has already reverted.
        if (rollbackOnly.get()) {
            // TREEOVERLAY (task 53): rollback-only между фазами — undo применённых
            // (компенсация ниже идет по firstPhaseCommittedResources, overlay-undo не входит)
            io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
            io.github.xdstorage.btree.XdStorageBTree.discardAllOverlays(this);
            throw buildRollbackOnlyFailure("commit aborted between phases: transaction " + transactionId
                    + " was marked as rollback only while its commit was in flight");
        }

        // COMMITMARK (docs/tasks/2.2.0/50, COMMIT_ATOMICITY_DESIGN.md option A): THE
        // COMMIT POINT. Phase 1 appended every touched resource's batch (each trailer
        // reads as prepared); ONE record to <folder>/tx-commit.yaml — appended HERE,
        // fsynced under durableWrites BEFORE phase 2 — is the transaction's single
        // durable point of no return. Recovery applies a prepared batch only when its
        // transaction is in that journal: a crash between the appends (any seam below)
        // leaves the transaction wholly absent, not half applied. The marker is skipped
        // for an empty phase 1 (nothing was appended — no prepared batches exist) and
        // never reached on the rollback-only abort above (the gate throws before it).
        if (!firstPhaseCommittedResources.isEmpty() && manager instanceof XdStorageTransactionManager) {
            final io.github.xdstorage.services.XdStorageServicesLocator commitServices =
                    ((XdStorageTransactionManager) manager).getServices();
            if (commitServices.getStorageConfig().isAtomicCommits()) {
                XdStorageCommitSeams.fire(XdStorageCommitSeams.Point.BEFORE_COMMIT_MARKER, this, null);
                try {
                    io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.appendCommitMarker(
                            io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.commitJournalFile(
                                    commitServices.getStorageFolder() == null ? "." : commitServices
                                            .getStorageFolder()),
                            getCommitSerial(), transactionId,
                            commitServices.getStorageConfig().isJournalFsync());
                    // D1 (the soak-found defect): register in the LIVE committed set — the
                    // re-prepares (the eviction reload, the retention re-prepare) replay
                    // against the cached set; without this the post-open commits were
                    // invisible to them
                    commitServices.recordCommittedTransaction(transactionId);
                    // TXJOURNAL: EOF + COMMITTED — the durable commit point of the v2
                    // coordinator (fsynced here in the durableWrites mode; the phase-2
                    // base mutations follow only under this marker)
                    io.github.xdstorage.transaction.XdStorageTxJournalV2.eofAndCommit(
                            io.github.xdstorage.transaction.XdStorageTxJournalV2.journalFile(
                                    commitServices.getStorageFolder() == null ? "." : commitServices
                                            .getStorageFolder()),
                            getCommitSerial(), transactionId,
                            commitServices.getStorageConfig().isJournalFsync());
                } catch (final java.io.IOException markerFailure) {
                    // soundness over cleverness: without its marker the commit MUST NOT
                    // proceed to phase 2 — the prepared batches would be skipped at
                    // recovery, silently losing the transaction while commit() returned.
                    throw new XdStorageRuntimeException("commit of transaction " + transactionId
                            + " failed to write its commit marker to the commit journal — the transaction "
                            + "is not committed (its prepared batches will be skipped at recovery)",
                            markerFailure);
                }
                XdStorageCommitSeams.fire(XdStorageCommitSeams.Point.AFTER_COMMIT_MARKER, this, null);
            }
        }

        state.setState(XdStorageCommitTransactionState.PREPARED);

        // performing second phase commit (финальная очистка кэшей и подтверждение версий)
        firstPhaseCommittedResources.values().forEach(change -> {
            if (hasError.get()) {
                return;
            }

            try {
                IXdStorageResourceObject<?> resource = change.getResource();
                final XdStorageTransactionResourceChanges record = new XdStorageTransactionResourceChanges(resource);
                resource.performSecondPhaseCommit(this, record);
            } catch (final Throwable e) {
                if (hasError.get()) {
                    return;
                }
                hasError.set(true);
                exceptions[0] = new XdStorageRuntimeException(e);
            }
        });


        if (exceptions[0] != null) {
            // TREEOVERLAY (task 53): см. выше — undo применённых при отказе после phase-2
            try {
                io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
            } catch (final Throwable undoFailure) {
                log.error("TREEOVERLAY: undo of applied overlays failed during commit failure (post-phase-2)",
                        undoFailure);
            }
            io.github.xdstorage.btree.XdStorageBTree.discardAllOverlays(this);
            throw exceptions[0];
        }

        // RBCOMMIT: the symmetric gate before the FINISHED verdict — a mark that landed
        // during phase 2 aborts before the state is declared committed.
        if (rollbackOnly.get()) {
            io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
            io.github.xdstorage.btree.XdStorageBTree.discardAllOverlays(this);
            throw buildRollbackOnlyFailure("commit aborted after phase 2: transaction " + transactionId
                    + " was marked as rollback only while its commit was in flight");
        }

        // TREEOVERLAY: финальный гейт пройден — применённые overlay-операции стали
        // коммитом; undo-журнал снят. Все пути отказа ДО этой точки (фазы, RBCOMMIT
        // гейты) идут через rollbackFailedCommit → undo в rollbackFailedCommitInternal.
        io.github.xdstorage.btree.XdStorageBTree.dropAppliedUndos(this);

        state.setState(XdStorageCommitTransactionState.FINISHED);

        // COMMITMARK: the commit fully returned — the seam past the last durable effect
        XdStorageCommitSeams.fire(XdStorageCommitSeams.Point.AFTER_PHASE_TWO, this, null);

        lockedResources.stream().forEach(resource -> {
            resource.unlockAfterCommit(XdStorageTransaction.this);
        });
    }

    @Override
    public void registerIndexKeyForRollback(final Object tree, final Comparable key) {
        if (tree != null && key != null) {
            indexKeysForRollback.add(new Object[]{tree, key});
        }
    }

    @Override
    public void registerIndexKeyDeleteForRollback(final Object tree, final Comparable key, final Object value) {
        if (tree != null && key != null) {
            synchronized (indexKeyDeletesForRollback) {
                indexKeyDeletesForRollback.add(new Object[]{tree, key, value});
            }
        }
    }

    @Override
    public void markTreeInfraReloaded(final Object tree) {
        if (tree != null) {
            infraReloadedTrees.add(tree);
        }
    }

    /**
     * TREEFILE (docs/tasks/2.1.0/41): after the record rollback, restores every B+tree
     * this transaction mutated from its last-committed files. Infrastructure records are
     * aliased live canonical instances — their in-place structural mutations survive the
     * record rollback (prevObject aliases the live instance), and two compensation
     * attempts (2026-10-25) proved the mutated in-memory graph cannot be repaired in
     * place. The rolled-back transaction never wrote files (full-file write-out happens
     * at commit), so the files ARE the pre-transaction truth: the reload re-parses them
     * and replaces the canonical graph — the state a reopen would produce, without
     * closing the storage.
     *
     * <p>Coherence rules (the per-resource version of this idea raced concurrent
     * transactions 7/8 stress runs — do not "simplify" back): resources are grouped by
     * their OWNING TREE; a group reloads ONLY whole — tree record and every touched node
     * resource together — and ONLY when no other live transaction holds staged state on
     * any group member (quiet window), re-checked under the group tree's WRITE lock. The
     * tree write lock both excludes in-flight structural mutations and keeps
     * old-instance holders serialized (they lock the same pre-swap instance). A busy or
     * unresolvable group is SKIPPED — its trees keep their key compensations (see
     * {@code infraReloadedTrees}), which restores them read-committed the R-57 way.
     * Groups whose tree cannot be resolved (stub records only) reload individually when
     * quiet — they are inert (nothing descends through a stub).</p>
     */
    private void recoverInfraFromCommittedFiles() {
        // ТИШИНА — ЖЕЛЕЗОБЕТОННОЕ УСЛОВИЕ БЕЗОПАСНОСТИ: перезагрузка подменяет канонический
        // граф дерева, а ЧУЖИЕ потоки легитимно держат перекрестные ссылки (инстансы
        // деревьев, ноды, распарсенные записи) между своими шагами И МЕЖДУ СВОИМИ
        // ТРАНЗАКЦИЯМИ (воркер-раннабль хранит загруженные обертки; поисковый флоу
        // restore -> find -> delete не держит дерево-лок) — ни количество живых
        // транзакций, ни тихие окна этого не видно. При ЛЮБОЙ многопоточности подмена
        // вилит графы — это документированная W-4 граница (W4-DESIGN владеет write-path).
        // Поэтому перезагрузка выполняется ТОЛЬКО в хранилище, которое ВСЮ ЖИЗНЬ
        // проработало в один транзакционный поток и не имеет других транзакций прямо
        // сейчас: детерминированные однописательные сценарии (репро задачи 41,
        // однопоточные откаты) получают полную починку, конкурентные — точное поведение
        // HEAD (R-57 компенсации), без регрессии.
        if (((XdStorageTransactionManager) manager).hasEverRunConcurrentTransactionThreads()
                || ((XdStorageTransactionManager) manager).anyOtherTransactionExists(this)) {
            log.debug("TREEFILE: infra recovery skipped — concurrent history (compensations own the rollback)");
            return;
        }
        final java.util.List<io.github.xdstorage.resource.XdStorageResource> infraResources =
                new java.util.ArrayList<>();
        for (final IXdStorageResourceObject resource : resources.values()) {
            if (resource instanceof io.github.xdstorage.resource.XdStorageResource
                    && ((io.github.xdstorage.resource.XdStorageResource) resource).isInfrastructureResource()) {
                infraResources.add((io.github.xdstorage.resource.XdStorageResource) resource);
            }
        }
        if (infraResources.isEmpty()) {
            return;
        }

        // Группировка по дереву-владельцу (identity): tree-record ресурсы несут само
        // дерево, нодные — живую ссылку tree (починенную materialize при первом касании).
        final java.util.IdentityHashMap<Object, java.util.List<io.github.xdstorage.resource.XdStorageResource>> byTree =
                new java.util.IdentityHashMap<>();
        final java.util.List<io.github.xdstorage.resource.XdStorageResource> ungrouped =
                new java.util.ArrayList<>();
        for (final io.github.xdstorage.resource.XdStorageResource resource : infraResources) {
            final Object tree = resource.resolveInfrastructureTree();
            if (tree instanceof io.github.xdstorage.btree.XdStorageBTree) {
                java.util.List<io.github.xdstorage.resource.XdStorageResource> group = byTree.get(tree);
                if (group == null) {
                    group = new java.util.ArrayList<>();
                    byTree.put(tree, group);
                }
                group.add(resource);
            } else {
                ungrouped.add(resource);
            }
        }

        int reloadedGroups = 0;
        for (final java.util.Map.Entry<Object, java.util.List<io.github.xdstorage.resource.XdStorageResource>> group :
                byTree.entrySet()) {
            final io.github.xdstorage.btree.XdStorageBTree tree = (io.github.xdstorage.btree.XdStorageBTree) group
                    .getKey();
            final java.util.List<io.github.xdstorage.resource.XdStorageResource> members = group.getValue();
            if (!isTreeGroupQuiet(members)) {
                log.debug("TREEFILE: tree {} stays on key compensations — group busy with other transactions' staged " +
                        "state", tree.getId());
                continue;
            }
            try {
                // Write-лок дерева: исключает структурные мутации чужих tx на весь
                // перезагрузочный батч и сериализует держателей старого инстанса.
                tree.lockWrite(this);
            } catch (final XdStorageException e) {
                log.warn("TREEFILE: tree {} reload skipped — write lock not captured: {}", tree.getId(), e
                        .getMessage());
                continue;
            }
            try {
                // Авторитетная перепроверка тихости ПОД локом дерева (между съемкой
                // и захватом лока чужая tx могла застейджить мутацию).
                if (!isTreeGroupQuiet(members)) {
                    continue;
                }
                for (final io.github.xdstorage.resource.XdStorageResource resource : members) {
                    resource.reloadInfrastructureFromCommittedFiles(this);
                }
                markTreeInfraReloaded(tree);
                ++reloadedGroups;
            } catch (final Throwable reloadFailure) {
                // Перезагрузка обязана ломать откат: громкий лог, дерево остается на
                // ключевых компенсациях (перезагруженные СОСЕДИ группы уже заменены —
                // их каноны свежие, компенсации этой группы пропущены).
                log.error("TREEFILE: tree {} group reload failed mid-way — the tree may carry a mixed graph; keeping " +
                        "compensations skipped", tree.getId(), reloadFailure);
            } finally {
                tree.unlockWrite();
            }
        }

        // Безресурсные группы (стабы без живой ссылки на дерево) — инертны: перезагружаем
        // по-одиночке, тихо, без лока дерева.
        for (final io.github.xdstorage.resource.XdStorageResource resource : ungrouped) {
            try {
                if (resource.isInfraQuietForRollbackOf(this)) {
                    resource.reloadInfrastructureFromCommittedFiles(this);
                }
            } catch (final Throwable reloadFailure) {
                log.warn("TREEFILE: ungrouped infra resource reload failed (kept as-is): {}", reloadFailure
                        .getMessage());
            }
        }

        if (reloadedGroups > 0) {
            log.debug("TREEFILE: infra recovery reloaded {} tree group(s) from committed files; {} group(s) skipped " +
                    "as busy",
                    reloadedGroups, byTree.size() - reloadedGroups);
        }
    }

    private boolean isTreeGroupQuiet(final java.util.List<io.github.xdstorage.resource.XdStorageResource> members) {
        for (final io.github.xdstorage.resource.XdStorageResource resource : members) {
            if (!resource.isInfraQuietForRollbackOf(this)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void rollbackIndexKeyDeletes() {
        final java.util.List<Object[]> pending;
        synchronized (indexKeyDeletesForRollback) {
            if (indexKeyDeletesForRollback.isEmpty()) {
                return;
            }
            pending = new java.util.ArrayList<>(indexKeyDeletesForRollback);
            indexKeyDeletesForRollback.clear();
        }
        // Обратный порядок регистрации: последнее удаление восстанавливается первым.
        for (int i = pending.size() - 1; i >= 0; --i) {
            final Object[] triple = pending.get(i);
            // TREEFILE: дерево перезагружено с закоммиченных файлов — его ключи уже в
            // до-транзакционном состоянии, компенсирующая вставка продублировала бы ключ.
            if (infraReloadedTrees.contains(triple[0])) {
                continue;
            }
            try {
                ((io.github.xdstorage.btree.XdStorageBTree) triple[0])
                        .insert((Comparable) triple[1], triple[2], getStorage(), this);
            } catch (final Throwable t) {
                // Ключ мог вернуться в дерево параллельной транзакцией (ин-плейс мутации
                // видны всем) — тогда двойная вставка штатно отклоняется. Более серьезный
                // сбой восстановления ключа — это дыра в индексе: WARN, не тишина.
                org.slf4j.LoggerFactory.getLogger(XdStorageTransaction.class)
                        .warn("rollback index-key DELETE compensation failed for {} (index may miss the key): {}",
                                triple[1], t.getMessage());
            }
        }
    }

    @Override
    public void rollbackIndexKeyInserts() {
        final java.util.List<Object[]> pending;
        synchronized (indexKeysForRollback) {
            if (indexKeysForRollback.isEmpty()) {
                return;
            }
            pending = new java.util.ArrayList<>(indexKeysForRollback);
            indexKeysForRollback.clear();
        }
        // Обратный порядок регистрации: последний вставленный ключ удаляется первым.
        for (int i = pending.size() - 1; i >= 0; --i) {
            final Object[] pair = pending.get(i);
            // TREEFILE: дерево перезагружено с закоммиченных файлов — вставленный этой
            // транзакцией ключ там никогда не существовал, компенсирующее удаление промахнется.
            if (infraReloadedTrees.contains(pair[0])) {
                continue;
            }
            try {
                ((io.github.xdstorage.btree.XdStorageBTree) pair[0])
                        .delete((Comparable) pair[1], getStorage(), this);
            } catch (final Throwable t) {
                // Ключа может уже не быть (параллельная компенсация/удаление) — штатно.
                org.slf4j.LoggerFactory.getLogger(XdStorageTransaction.class)
                        .debug("rollback index-key compensation skipped for {}: {}", pair[1], t.getMessage());
            }
        }
    }

    /**
     * Undoes a failed two-phase commit: rolls every resource that completed phase 1 back to its
     * pre-commit state and releases the commit locks. Rollback errors are collected and logged,
     * not rethrown.
     *
     * @param firstPhaseCommittedResources the phase-1 change records filled by
     *                                     {@link #commitInternal}
     * @return {@code true} when every resource rolled back cleanly, {@code false} when at least
     *         one rollback failed
     */
    public boolean rollbackFailedCommit(final Map<Object, XdStorageTransactionResourceChanges>
            firstPhaseCommittedResources) {
        log.warn("ROLLBACK FAILED COMMIT of transaction {} started", getTransactionId());

        final List<XdStorageRuntimeException> exceptions = Collections.synchronizedList(new ArrayList<>());

        // W4-DESIGN / the failed-tx index atomicity (the live incident 2026-12-31): the
        // phase-1 map = a ConcurrentHashMap — the HASH order, not the execution order.
        // Rolling back in hash order can run an INDEX resource before its DATA record is
        // restored — the compensation then fails (the "reference cannot be null" family),
        // the failure is collected (logged-only below) and the rollback completes PARTIAL:
        // the trees/cache keep the failed tx's mutations — the index poison that survived
        // restarts. THE FIX = the same DATA-before-INFRA execution-order discipline the
        // sibling rollbackInternal enforces (its comparator, copied verbatim).
        final java.util.List<Map.Entry<Object, XdStorageTransactionResourceChanges>> rollbackOrder
                = new ArrayList<>(firstPhaseCommittedResources.entrySet());
        rollbackOrder.sort((a, b) -> {
            final Object ra = resources.get(a.getKey());
            final Object rb = resources.get(b.getKey());
            final boolean aInfra = ra instanceof io.github.xdstorage.resource.XdStorageResource
                    && ((io.github.xdstorage.resource.XdStorageResource) ra).isInfrastructureResource();
            final boolean bInfra = rb instanceof io.github.xdstorage.resource.XdStorageResource
                    && ((io.github.xdstorage.resource.XdStorageResource) rb).isInfrastructureResource();
            return Boolean.compare(aInfra, bInfra); // DATA earlier, INFRA trees last
        });
        rollbackOrder.forEach(entry -> {
            try {
                resources.get(entry.getKey()).rollbackPerformingFirstPhaseCommit(this, entry.getValue()
                        .getChangesObjects());
            } catch (final Throwable e) {
                exceptions.add(new XdStorageRuntimeException(e));
            }
        });

        // TREEFILE: зеркально rollbackInternal — компенсация упавшей фазы-1 вернула файлы
        // к до-транзакционному состоянию, но тела инфраструктурных записей алиасированы
        // живыми инстансами; перезагружаем деревья группы за группой (тихие окна).
        recoverInfraFromCommittedFiles();
        // TREEOVERLAY (task 53): undo ПРИМЕНЕННЫХ на коммите overlay-операций — ПОСЛЕ
        // отката ресурсов (урок R-57: стейджи компенсаций после общего отката финальны;
        // undo до него стирался откатом инфра-кэша). Возврат удалённых записей
        // id-индексов/FK-деревьев закрывает apply→rollback дыру атомарности.
        try {
            io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
        } catch (final Throwable undoFailure) {
            log.error("TREEOVERLAY: undo of applied overlays failed during rollback", undoFailure);
        }

        lockedResources.stream().forEach(resource -> {
            resource.unlockAfterCommit(XdStorageTransaction.this);
        });

        if (!exceptions.isEmpty()) {
            exceptions.stream().forEach(e -> {
                log.error("ROLLBACK FAILED COMMIT error", e);
            });
        }

        return exceptions.isEmpty();
    }

    /**
     * Rolls the whole transaction back. First the R-57 compensating deletion of index keys this
     * transaction inserted into live B-trees (tree mutations happen in place and are not covered
     * by the record-state rollback), then the state rollback of every registered resource, then
     * the commit locks are released. A failing resource rollback is rethrown as
     * {@code XdStorageRuntimeException}.
     */
    public void rollbackInternal() {
        // TREEOVERLAY (task 53): rollback = discard overlay ВСЕХ тронутых деревьев
        // (в т.ч. не зарегистрированных как ресурсы — при overlay-стейджинге дерево
        // не пишет ничего физически до коммита). Физическое дерево не мутировалось.
        // TREEOVERLAY: discard несмотреблённых overlay (применённые — undo'ятся ПОСЛЕ
        // отката ресурсов: их стейджи в инфра-кэше должны пережить cache.rollback,
        // урок R-57 — компенсации после общего отката финальны)
        io.github.xdstorage.btree.XdStorageBTree.discardAllOverlays(this);
        // R-57: компенсация ин-плейс индексных мутаций ДО отката record-состояний —
        // компенсирующие delete сами регистрируют свои изменения в этой транзакции
        // и убираются общим откатом ниже. Зеркало для УДАЛЕННЫХ ключей: возврат ключа
        // держит дерево в read-committed состоянии после отката.
        // R-57+TREEFILE: ПОРЯДОК КРИТИЧЕН — ресурсы первыми (их откат для инфраструктуры
        // ПЕРЕЗАГРУЖАЕТ деревья с диска, см. XdStorageResource.rollback), ключи после —
        // и только когда перезагрузка не состоялась.
        // W4-DESIGN / task 53: откат ресурсов в ПОРЯДКЕ ИСПОЛНЕНИЯ (DATA → INDEX),
        // а не в порядке HashMap: компенсации индексных ключей (rollbackIndexKey*)
        // делают load-by-reference восстановленных записей — при INDEX-before-DATA
        // компенсация падает "reference cannot be null" на ещё не восстановленной записи.
        final java.util.List<IXdStorageResourceObject> rollbackOrder = new ArrayList<>(resources.values());
        rollbackOrder.sort((a, b) -> {
            final boolean aInfra = a instanceof io.github.xdstorage.resource.XdStorageResource
                    && ((io.github.xdstorage.resource.XdStorageResource) a).isInfrastructureResource();
            final boolean bInfra = b instanceof io.github.xdstorage.resource.XdStorageResource
                    && ((io.github.xdstorage.resource.XdStorageResource) b).isInfrastructureResource();
            return Boolean.compare(aInfra, bInfra); // DATA раньше, INFRA-деревья последними
        });
        for (final IXdStorageResourceObject resource : rollbackOrder) {
            try {
                resource.rollback(this);
            } catch (final XdStorageException e) {
                throw new XdStorageRuntimeException("invalid state of database", e);
            }
        }
        // TREEFILE: перезагрузка инфраструктуры с закоммиченных файлов — деревья,
        // мутированные ин-плейс, получают до-транзакционный граф целиком; ключевые
        // компенсации после нее нужны только деревьям, которые перезагрузить не
        // удалось (заняты чужими незакоммиченными мутациями), — они пропускаются
        // точечно (infraReloadedTrees).
        recoverInfraFromCommittedFiles();
        rollbackIndexKeyInserts();
        rollbackIndexKeyDeletes();
        // TREEOVERLAY (task 53): undo применённых overlay-операций — компенсации после
        // общего отката финальны (урок R-57)
        try {
            io.github.xdstorage.btree.XdStorageBTree.undoAllAppliedOverlays(this);
        } catch (final Throwable undoFailure) {
            log.error("TREEOVERLAY: undo of applied overlays failed during rollback", undoFailure);
        }

        lockedResources.stream().forEach(resource -> {
            resource.unlockAfterCommit(XdStorageTransaction.this);
        });
    }

    @Override
    public void markRollbackOnly() {
        markRollbackOnly("unspecified", null);
    }

    @Override
    public void markRollbackOnly(final String site, final Throwable cause) {
        if (globalTransaction == null || globalTransaction.isRollbackOnly() || isRollbackOnly()) {
            markSelfAndChildrenRollbackOnly(site, cause);
        } else {
            // Каскад ВВЕРХ: родитель узнает об отравлении от вложенной транзакции —
            // cascadedFrom несет id отравившего звена (распространяется через цепочку
            // вложенности неизменным: жертве важен ИСТОЧНИК каскада).
            globalTransaction.markRollbackOnlyCascaded(site, cause, this.transactionId);
        }
    }

    /**
     * RBCAUSE: cascade hop of {@link #markRollbackOnly(String, Throwable)} — the mark
     * lands on THIS transaction while {@code cascadedFrom} keeps the id of the nested
     * transaction whose failure started the cascade.
     *
     * @param site          the mark site descriptor
     * @param cause         the first-cause of the rollback-only poisoning (may be null)
     * @param cascadedFrom  the id of the nested transaction that started the cascade
     */
    public void markRollbackOnlyCascaded(final String site, final Throwable cause, final String cascadedFrom) {
        if (globalTransaction == null || globalTransaction.isRollbackOnly() || isRollbackOnly()) {
            markSelfAndChildrenRollbackOnly(site, cause, cascadedFrom);
        } else {
            globalTransaction.markRollbackOnlyCascaded(site, cause, cascadedFrom);
        }
    }

    /**
     * R-41: ИЗОЛИРОВАННЫЙ откат области транзакции — своя отметка rollback-only плюс
     * каскад ВНИЗ по внутренним транзакциям, БЕЗ отравления родителя. Контракт вложенного
     * отката: "аварийный ОТКАТ вложенной транзакции — родитель должен выжить". Делегирование
     * вверх (markRollbackOnly) здесь ломало сценарий 2 nested-стресса: каждый второй шаг
     * (nested rollback) ронял commit родителя "marked as rollback only" — детерминированно,
     * даже в один поток.
     */
    public void markSelfAndChildrenRollbackOnly() {
        markSelfAndChildrenRollbackOnly("unspecified", null);
    }

    /**
     * RBCAUSE: the same isolated self-and-children mark with a first-cause capture of the
     * marking site.
     *
     * @param site  the marking-site descriptor
     * @param cause the root exception at the mark site (nullable)
     */
    public void markSelfAndChildrenRollbackOnly(final String site, final Throwable cause) {
        markSelfAndChildrenRollbackOnly(site, cause, null);
    }

    private void markSelfAndChildrenRollbackOnly(final String site, final Throwable cause, final String cascadedFrom) {
        setRollbackOnly(site, cause, cascadedFrom);
        for (final String internalId : internalTransactions.toArray(new String[0])) {
            final XdStorageTransaction internal = (XdStorageTransaction) manager.getTransaction(internalId);
            if (internal != null && !internal.isRollbackOnly()) {
                // Каскад ВНИЗ: внутренние tx получают тот же site/cause, cascadedFrom =
                // отравившее звено (эта транзакция).
                internal.markSelfAndChildrenRollbackOnlyCascaded(site, cause, this.transactionId);
            }
        }
        manager.registerRollbackOnlyTransaction(this);
    }

    private void markSelfAndChildrenRollbackOnlyCascaded(final String site, final Throwable cause, final String
            cascadedFrom) {
        markSelfAndChildrenRollbackOnly(site, cause, cascadedFrom);
    }

    /**
     * Identity check against another transaction reference.
     *
     * @param transaction the transaction to compare with
     * @return {@code true} when it is this very transaction instance
     */
    public boolean isTransaction(final XdStorageTransaction transaction) {
        return this == transaction;
    }

    /**
     * A registered resource paired with its commit-order priority: the commit queue drains in
     * ascending priority, which fixes the first-phase commit order across resources.
     *
     * <p>Engine-internal — not part of the public API.
     */
    protected class ComparableResourceObject implements Comparable<ComparableResourceObject> {

        /**
         * The resource this entry queues for commit.
         */
        public final IXdStorageResourceObject resource;

        private final Integer priority;

        ComparableResourceObject(final IXdStorageResourceObject resource, final int priority) {
            this.resource = resource;
            this.priority = priority;
        }

        /**
         * Orders entries by their commit priority (ascending).
         *
         * @param o the entry to compare with
         * @return a negative number, zero or a positive number as this entry's priority is
         *         less than, equal to or greater than the other's
         */
        @Override
        public int compareTo(ComparableResourceObject o) {
            return this.priority.compareTo(o.priority);
        }
    }

    private enum TransactionState {
        InProcess, Finished;
    }
}
