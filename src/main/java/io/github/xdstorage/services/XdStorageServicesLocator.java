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

package io.github.xdstorage.services;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.foreignkey.IXdStorageForeignKeyEngine;
import io.github.xdstorage.foreignkey.XdStorageForeignKeyEngine;
import io.github.xdstorage.foreignkey.XdStorageForeignKeyRegistry;
import io.github.xdstorage.foreignkey.XdStorageForeignKeyResourcesManager;
import io.github.xdstorage.fts.XdStorageFullTextSearchManager;
import io.github.xdstorage.metrics.XdStorageMetrics;
import io.github.xdstorage.factories.IXdStorageCloner;
import io.github.xdstorage.factories.IXdStorageReferenceProvider;
import io.github.xdstorage.factories.XdStorageDefaultReferenceProvider;
import io.github.xdstorage.factories.XdStorageSmartCloner;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.idgeneration.XdStorageDefaultIdGenerator;
import io.github.xdstorage.resource.IXdStorageResourceNamingService;
import io.github.xdstorage.resource.XdStorageAbstractResourcesManager;
import io.github.xdstorage.resource.XdStorageResourceNamingService;
import io.github.xdstorage.resource.XdStorageResourcesManager;
import io.github.xdstorage.search.IXdStorageSearchManager;
import io.github.xdstorage.search.XdStorageSearchManager;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.serialization.IXdStorageIOFactory;
import io.github.xdstorage.serialization.XdStorageIOFactory;
import io.github.xdstorage.structure.XdStorageStructureManager;
import io.github.xdstorage.transaction.IXdStorageTransactionManager;
import io.github.xdstorage.transaction.XdStorageTransactionManager;
import io.github.xdstorage.trigger.XdStorageTriggerManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-storage service wiring hub: constructs and holds the collaborator instances of
 * one open storage — worker executor, configuration, metrics, transaction/trigger/
 * resource/search/structure managers, id generator, naming service, IO factory,
 * reference provider, cloner and the canonical B+tree instance registry — and hands
 * them to the engine through plain getters.
 *
 * <p>The locator is a mutable holder, not thread-safe by itself: collaborators are
 * wired once by {@code initFileConfiguration} before the storage starts serving, after
 * which the getters are read-only. Until initialization the accessors return
 * {@code null} fields (metrics yields a throwaway instance).
 * Engine-internal — not part of the public API.</p>
 */
public class XdStorageServicesLocator {

    /** Wiring happens through {@code initFileConfiguration}; an explicit constructor adds nothing. */
    public XdStorageServicesLocator() {
    }

    private IXdFileStorage storage;

    private ExecutorService executor;

    private XdStorageConfig storageConfig = XdStorageConfig.defaults();

    private XdStorageMetrics metrics;

    private IXdStorageTransactionManager transactionsManager;

    private XdStorageTriggerManager triggersManager;

    private XdStorageAbstractResourcesManager resourcesManager;

    private IXdStorageSearchManager searchManager;

    private XdStorageStructureManager structureManager;

    private IXdStorageIdGenerator idGenerator;

    private IXdStorageResourceNamingService namingService;

    private IXdStorageIOFactory ioFactory;

    private IXdStorageReferenceProvider referencesProvider;

    private IXdStorageCloner cloner;

    private IXdStorageForeignKeyEngine foreignKeyEngine;

    private XdStorageFullTextSearchManager fullTextSearchManager;

    /**
     * Wires a file-backed storage with the default engine configuration.
     *
     * @param storage       the owning storage facade
     * @param folder        filesystem folder holding the storage resources
     * @param fragmentSize  fragment size for the file-backed resources
     * @param format        on-disk serialization format
     */
    public void initFileConfiguration(final IXdFileStorage storage, final String folder, final int fragmentSize,
                                      FilesFormat format) {
        initFileConfiguration(storage, folder, fragmentSize, format, XdStorageConfig.defaults());
    }

    /**
     * Wires all collaborators of a file-backed storage: naming service, id generator,
     * IO factory, trigger/transaction/resource/structure/search managers, reference
     * provider and cloner, plus the worker executor and metrics. The configuration is
     * stored first because collaborators read it at construction time.
     *
     * @param storage       the owning storage facade
     * @param folder        filesystem folder holding the storage resources
     * @param fragmentSize  fragment size for the file-backed resources
     * @param format        on-disk serialization format
     * @param config        engine configuration; {@code null} falls back to the defaults
     */
    public void initFileConfiguration(final IXdFileStorage storage, final String folder, final int fragmentSize,
                                      final FilesFormat format, final XdStorageConfig config) {
        // конфиг обязателен ДО создания коллабораторов: ioFactory/кэши читают его при конструировании
        this.storageConfig = config == null ? XdStorageConfig.defaults() : config;
        // TRUSTBDY (docs/tasks/2.2.0/37): the trust gate applies at open — the registry's
        // foreign-classes allowance follows the opening storage's config (the JVM-level
        // flag; the last open wins — the documented semantics) AND the trust set = the
        // opened folder's declared classes (the structure-record stems)
        io.github.xdstorage.utils.XdStorageClassMetadataRegistry
                .setForeignClassesAllowed(storageConfig.isAllowForeignClasses());
        try {
            // THE DECLARED-CLASS SOURCES: the data/<Class>/ and indexes/<Class>/ directory
            // names (every stored class owns them in every layout era) + the structure
            // record stems. The structure RECORDS alone are not reliable — a while-open
            // 2.0.0 artifact carries structure journals only (the golden fixture shape).
            final java.util.Set<String> trusted = new java.util.HashSet<>();
            for (final String dirName : new String[]{"data", "indexes"}) {
                final java.io.File dir = new java.io.File(folder, dirName);
                final java.io.File[] entries = dir.listFiles();
                if (entries != null) {
                    for (final java.io.File entry : entries) {
                        if (entry.isDirectory()) {
                            trusted.add(entry.getName());
                        }
                    }
                }
            }
            final java.io.File structureDir = new java.io.File(folder, "structure");
            final java.io.File[] structureEntries = structureDir.listFiles();
            if (structureEntries != null) {
                for (final java.io.File entry : structureEntries) {
                    final String name = entry.getName();
                    if (name.endsWith(".yaml")) {
                        trusted.add(name.substring(0, name.length() - ".yaml".length()));
                    }
                }
            }
            io.github.xdstorage.utils.XdStorageClassMetadataRegistry.addTrustedClasses(trusted);
            // TRUSTBDY2 (docs/tasks/2.2.0/61, finding 3): the application's EXPLICIT
            // registration joins the trust set at every open — the exact-FQCN STRONG tier
            // (the runtime subtypes behind an Object/interface/abstract-declared field
            // live in no closure; the registration is their designed trust path)
            if (storageConfig != null && !storageConfig.getExplicitTrustedClassNames().isEmpty()) {
                io.github.xdstorage.utils.XdStorageClassMetadataRegistry
                        .addTrustedClasses(new java.util.HashSet<>(storageConfig.getExplicitTrustedClassNames()));
            }
        } catch (final RuntimeException structureWalkFailure) {
            // the walk cannot fail meaningfully (the dir listings); the union semantics
            // make the empty walk a no-op — nothing to add
        }
        // task 24 (JOURNALAPPEND): the append caches are per-storage — a storage open must
        // not inherit a primed state from a previous storage on the same (possibly wiped)
        // path; the clear only costs one stat per journal file at its first append
        io.github.xdstorage.serialization.yaml.XdStorageYamlCommitJournal.resetAppendCaches();
        this.metrics = new XdStorageMetrics();
        this.storage = storage;
        this.executor = Executors.newFixedThreadPool(storageConfig.getWorkerPoolSize(),
                workerThreadFactory(storageConfig));
        this.namingService = new XdStorageResourceNamingService(folder, format.name().toLowerCase());
        this.storageFolder = folder;
        this.idGenerator = new XdStorageDefaultIdGenerator(this);
//        this.ioFactory = new XdStorageDefaultIOFactory(this, idGenerator);
        this.ioFactory = XdStorageIOFactory.instanceIOFactory(this, idGenerator, format);
        this.triggersManager = new XdStorageTriggerManager();
        this.transactionsManager = new XdStorageTransactionManager(this);
        this.resourcesManager = new XdStorageResourcesManager(this, fragmentSize);
        this.structureManager = new XdStorageStructureManager(this);
        this.searchManager = new XdStorageSearchManager(this, storageConfig.isReadOnlyMount());
        this.referencesProvider = new XdStorageDefaultReferenceProvider(this.storage);
        this.fullTextSearchManager = new XdStorageFullTextSearchManager(this.storage);
        this.cloner = new XdStorageSmartCloner(this.referencesProvider);
        XdStorageForeignKeyResourcesManager foreignKeyResourcesManager = new XdStorageForeignKeyResourcesManager(this,
                resourcesManager);
        this.foreignKeyEngine = new XdStorageForeignKeyEngine(foreignKeyResourcesManager, new
                XdStorageForeignKeyRegistry(), storageConfig.isEnableForeignKeys());
    }

    /** S-4: именованные воркеры (диагностика дампов) + опционально daemon (забытый shutdown() не вешает JVM). */
    private static ThreadFactory workerThreadFactory(final XdStorageConfig config) {
        final boolean daemon = config.isDaemonWorkerThreads();
        final AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            final Thread thread = new Thread(runnable, "xdstorage-worker-" + counter.incrementAndGet());
            thread.setDaemon(daemon);
            return thread;
        };
    }

    /**
     * Returns the active engine configuration.
     *
     * @return the configuration installed at init (defaults until then)
     */
    /** COMMITMARK (docs/tasks/2.2.0/50): the storage folder root as the storage was opened (any spelling). */
    private volatile String storageFolder;

    /** COMMITMARK: the transaction ids of the commit journal — read from the file at the
     * first use, then LIVE: every commit appends through
     * {@link #recordCommittedTransaction(String)}. {@code null} = the commit journal file
     * does not exist (the pre-marker/legacy folder — the replays apply everything). */
    private volatile java.util.Set<String> committedTransactionIds;
    /** COMMITMARK: whether the commit journal file was found (the marker-era folder). */
    private volatile boolean commitJournalPresent;

    /**
     * COMMITMARK: the storage folder root this file-backed storage was opened with (any
     * spelling — the commit journal and the tools anchor to it). {@code null} for a
     * non-file configuration.
     *
     * @return the folder spelling the storage was opened with
     */
    public String getStorageFolder() {
        return storageFolder;
    }

    /**
     * COMMITMARK: the committed-transaction set of this folder — read ONCE from
     * {@code <folder>/tx-commit.yaml} (the cross-resource commit journal) at first use,
     * then cached. The resource replays consult it to apply a batch only when its
     * transaction reached its point of no return. With {@code atomicCommits} off the set
     * is always empty and the commit journal is never read (the replay applies every
     * batch as before the marker existed).
     *
     * @return the committed transaction ids (never {@code null}; possibly shared-mutable
     *         only by the commit path appending through the journal — this snapshot stays
     *         the open-time recovery view)
     * @throws io.github.xdstorage.exceptions.XdStorageException when the commit journal
     *         exists but cannot be read
     */
    public synchronized java.util.Set<String> getCommittedTransactionIds() throws io.github.xdstorage.exceptions
            .XdStorageException {
        if (commitJournalPresent) {
            // the journal exists: the LIVE set (the open-time read + the commit appends);
            // null here cannot happen (the absent-journal first use lands below)
            return committedTransactionIds;
        }
        if (!storageConfig.isAtomicCommits()) {
            // the marker off: no journal is ever written — the no-filter contract
            commitJournalPresent = true;
            return null;
        }
        final java.nio.file.Path journal = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal
                .commitJournalFile(storageFolder == null ? "." : storageFolder);
        // 77 READWRITES (variant A, the owner's call): the READ-ONLY MOUNT NEVER WRITES
        // — the recovery classification stays in memory; every first-open write below
        // (the marker creation, the discard sweep, the v1 compaction, the v2 fold) is
        // the WRITER's work, performed by the first writer open as before
        final boolean readOnlyMount = storageConfig != null && storageConfig.isReadOnlyMount();
        if (!java.nio.file.Files.exists(journal)) {
            if (readOnlyMount) {
                // the pre-marker folder: the replays apply everything (the legacy semantics),
                // the marker creation = the first WRITER's open
                commitJournalPresent = true;
                return null;
            }
            // D2 (the soak-found defect), the RESOLVED form: the journal ABSENT means the
            // PRE-MARKER folder (the 2.1.x data, the hand-crafted fixtures) — the replays
            // apply EVERYTHING (null = the no-filter contract of readForReplay). The
            // marker-era storages must never hit this branch: THIS open CREATES the
            // journal EMPTY — the empty file IS the marker-era marker, and it closes the
            // crash-before-the-first-marker window (the journal exists-but-empty → the
            // prepared batches of the interrupted first commit are skipped, the
            // atomicity holds for the very first commit too).
            try {
                io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.createEmpty(journal);
                commitJournalPresent = true;
                committedTransactionIds = new java.util.HashSet<>();
                org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                        .info("[COMMITMARK] commit journal created (empty) at {}", journal);
                return committedTransactionIds;
            } catch (final java.io.IOException createFailure) {
                // the create failure (a read-only folder?) = the legacy semantics: apply
                // everything — never worse than the pre-marker world
                org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                        .warn("the commit journal cannot be created ({}): the legacy replay semantics apply",
                                createFailure.getMessage());
                commitJournalPresent = true;
                return null;
            }
        }
        commitJournalPresent = true;
        java.util.Set<String> read;
        try {
            read = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.readCommittedTransactionIds(journal);
        } catch (final java.io.IOException e) {
            throw new io.github.xdstorage.exceptions.XdStorageException(
                    "invalid state of database: the commit journal " + journal + " cannot be read", e);
        }
        // TXJOURNAL v2 (docs/tasks/2.3.0/19): the v2 coordinator journal, when present,
        // unions its COMMITTED set into the committed filter — the dual-write keeps the
        // two journals in sync (the same transactions), the union = the safe read across
        // the eras. The v2-absent folders (the pre-protocol) read the v1 path unchanged.
        final java.nio.file.Path txJournalV2 = io.github.xdstorage.transaction.XdStorageTxJournalV2
                .journalFile(storageFolder == null ? "." : storageFolder);
        if (java.nio.file.Files.exists(txJournalV2)) {
            final io.github.xdstorage.transaction.XdStorageTxJournalV2.Snapshot v2;
            final java.util.List<String> v2EntryLines;
            try {
                v2 = io.github.xdstorage.transaction.XdStorageTxJournalV2.readStates(txJournalV2);
                read.addAll(v2.committedTransactionIds);
                v2EntryLines = java.nio.file.Files.readAllLines(txJournalV2,
                        java.nio.charset.StandardCharsets.UTF_8);
            } catch (final java.io.IOException v2ReadFailure) {
                throw new io.github.xdstorage.exceptions.XdStorageException(
                        "invalid state of database: the tx journal (v2) cannot be read", v2ReadFailure);
            }
            // TXJOURNAL v2, the DISCARD SWEEP: a transaction classified COMMITTING/BEGUN
            // (no durable COMMITTED — the pre-commit crash or the kill) has its batches
            // skipped at the replay (the marker filter); the per-resource journals of the
            // resources it CREATED (the base file absent) would linger as ORPHANED JOURNAL
            // findings forever, degrading verify() to WARNINGS. The discard sweep deletes
            // those journal files: the tx never committed, its journals are garbage.
            // 77 READWRITES: the read-only mount skips the sweep (the first writer sweeps).
            final java.io.File anchor = new java.io.File(storageFolder == null ? "." : storageFolder);
            if (readOnlyMount) {
                committedTransactionIds = read;
                return read;
            }
            for (final io.github.xdstorage.transaction.XdStorageTxJournalV2.TxRecord record
                    : v2.transactions.values()) {
                if (record.state == io.github.xdstorage.transaction.XdStorageTxJournalV2.TxState.COMMITTED) {
                    continue;
                }
                for (final String rawLine : v2EntryLines) {
                    final String line = rawLine.trim();
                    if (!line.startsWith("E ") || !line.endsWith(record.transactionId)) {
                        continue;
                    }
                    final String tail = line.substring(2, line.length() - record.transactionId.length()).trim();
                    final java.io.File baseFile = new java.io.File(anchor, tail);
                    if (baseFile.exists()) {
                        continue; // the base stands (another tx committed it) — not litter
                    }
                    final java.nio.file.Path orphanJournal = io.github.xdstorage.serialization.yaml
                            .XdStorageYamlCommitJournal.journalFileFor(
                                    baseFile.toPath().toAbsolutePath().toString());
                    try {
                        java.nio.file.Files.deleteIfExists(orphanJournal);
                        org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                                .info("[TXJOURNAL] discard sweep: removed the orphaned journal {} of the"
                                        + " discarded tx {}", orphanJournal, record.transactionId);
                    } catch (final java.io.IOException sweepFailure) {
                        org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                                .warn("the discard sweep could not remove {}: {}", orphanJournal,
                                        sweepFailure.getMessage());
                    }
                }
            }
        }
        // 77 READWRITES: the compaction and the v2 fold rewrite the journals — the
        // read-only mount skips both (the memory-only recovery; the first writer open
        // compacts as before)
        if (!read.isEmpty() && !readOnlyMount) {
            try {
                compactCommitJournal(journal, read);
            } catch (final java.io.IOException compactionFailure) {
                // compaction is an optimization — its failure never blocks the open
                org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                        .warn("commit journal compaction failed (the journal keeps its entries): {}", compactionFailure
                                .getMessage());
            }
        }
        // TXJOURNAL v2: the checkpoint fold — the coordinator drops the records of the
        // fully-committed transactions whose serials the folder no longer retains; the
        // committing tail always survives (the fold never crosses the last COMMITTED).
        // 77 READWRITES: the read-only mount never folds (the first writer folds)
        if (!readOnlyMount && java.nio.file.Files.exists(txJournalV2)) {
            try {
                io.github.xdstorage.transaction.XdStorageTxJournalV2.foldPastCommitted(txJournalV2,
                        lowestRetainedSerial());
            } catch (final java.io.IOException foldFailure) {
                org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class)
                        .warn("tx journal (v2) fold failed (the records keep): {}", foldFailure.getMessage());
            }
        }
        committedTransactionIds = read;
        return read;
    }

    /**
     * TXJOURNAL v2: the lowest serial any resource journal of the folder still retains
     * (the same walk compactCommitJournal uses); the tx-journal fold's boundary.
     */
    private long lowestRetainedSerial() throws java.io.IOException {
        long lowest = Long.MAX_VALUE;
        try (final java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files
                .walk(java.nio.file.Paths.get(storageFolder == null ? "." : storageFolder))) {
            for (final java.nio.file.Path journalFile : (Iterable<java.nio.file.Path>) walk
                    .filter(p -> p.getFileName() != null && p.getFileName().toString().endsWith("-journal.yaml")
                            && !p.getFileName().toString().startsWith("tx-commit"))::iterator) {
                final long serial = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal
                        .lowestSerialOfResourceJournal(journalFile);
                if (serial > 0 && serial < lowest) {
                    lowest = serial;
                }
            }
        }
        return lowest;
    }

    /**
     * COMMITMARK (the D1 soak-found defect): registers a JUST-COMMITTED transaction in
     * the live committed set — the marker append writes the file, but the re-prepares
     * (the eviction reload, the retention re-prepare) replay against THIS cached set,
     * and a stale set would skip the post-open commits (the soak: the eviction/retention
     * pins red, the re-loaded records invisible).
     *
     * @param transactionId the just-committed transaction (its marker is already durable)
     */
    public synchronized void recordCommittedTransaction(final String transactionId) {
        if (transactionId == null) {
            return;
        }
        // the marker append CREATES the journal file — from this moment the set exists
        // (null before = the pre-first-commit world, nothing to skip)
        if (committedTransactionIds == null) {
            committedTransactionIds = new java.util.HashSet<>();
        }
        committedTransactionIds.add(transactionId);
        commitJournalPresent = true;
    }

    /**
     * COMMITMARK: compacts the commit journal at first-open — drops every entry whose
     * serial is below the lowest serial still held by ANY resource journal of the folder
     * (the task-06 trailers name their serials; a journal without trailers postpones the
     * compaction by reporting none). The open-time read already has the file in the page
     * cache — the cheapest compaction point.
     */
    private void compactCommitJournal(final java.nio.file.Path journal, final java.util.Set<String> committed) throws
            java.io.IOException {
        long lowest = Long.MAX_VALUE;
        // the whole folder: data/, structure/ and indexes/ journals all hold batches whose
        // serials the retention boundary must respect (the structure counter journal too)
        try (final java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files
                .walk(java.nio.file.Paths.get(storageFolder == null ? "." : storageFolder))) {
            for (final java.nio.file.Path journalFile : (Iterable<java.nio.file.Path>) walk
                    .filter(p -> p.getFileName() != null && p.getFileName().toString().endsWith("-journal.yaml")
                            && !p.getFileName().toString().startsWith("tx-commit"))::iterator) {
                final long serial = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal
                        .lowestSerialOfResourceJournal(journalFile);
                if (serial > 0 && serial < lowest) {
                    lowest = serial;
                }
            }
        }
        // no resource journal left at all (a clean shutdown folded them away) → nothing
        // retains any serial → every entry is obsolete: compact(journal, MAX_VALUE) drops all
        io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal.compact(journal,
                lowest == Long.MAX_VALUE ? Long.MAX_VALUE : lowest);
    }

    /**
     * Returns the storage's configuration (the open-time config; {@code null} for the
     * legacy construction paths that carry no explicit config).
     *
     * @return the storage configuration, or {@code null} when none was set
     */
    public XdStorageConfig getStorageConfig() {
        return storageConfig;
    }

    /**
     * Returns the metrics registry of this storage.
     *
     * @return the registry installed at init, or a fresh throwaway instance when the
     *         locator is not initialized
     */
    public XdStorageMetrics getMetrics() {
        return metrics != null ? metrics : new XdStorageMetrics();
    }

    /**
     * Returns the owning storage facade.
     *
     * @return the storage passed to {@code initFileConfiguration}, {@code null} before init
     */
    public IXdFileStorage getStorage() {
        return storage;
    }

    /**
     * Returns the fixed worker thread pool created at init.
     *
     * @return the worker executor, {@code null} before init
     */
    public ExecutorService getExecutor() {
        return executor;
    }

    /**
     * Returns the transaction manager of this storage.
     *
     * @return the manager wired at init, {@code null} before init
     */
    public IXdStorageTransactionManager getTransactionsManager() {
        return transactionsManager;
    }

    /**
     * Returns the trigger manager of this storage.
     *
     * @return the manager wired at init, {@code null} before init
     */
    public XdStorageTriggerManager getTriggersManager() {
        return triggersManager;
    }

    /**
     * Returns the resources manager of this storage.
     *
     * @return the manager wired at init, {@code null} before init
     */
    public XdStorageAbstractResourcesManager getResourcesManager() {
        return resourcesManager;
    }

    /**
     * Returns the search manager of this storage.
     *
     * @return the manager wired at init, {@code null} before init
     */
    public IXdStorageSearchManager getSearchManager() {
        return searchManager;
    }

    /**
     * Returns the structure manager of this storage.
     *
     * @return the manager wired at init, {@code null} before init
     */
    public XdStorageStructureManager getStructureManager() {
        return structureManager;
    }

    /**
     * Returns the id generator of this storage.
     *
     * @return the generator wired at init, {@code null} before init
     */
    public IXdStorageIdGenerator getIdGenerator() {
        return idGenerator;
    }

    /**
     * Returns the resource naming service of this storage.
     *
     * @return the service wired at init, {@code null} before init
     */
    public IXdStorageResourceNamingService getNamingService() {
        return namingService;
    }

    /**
     * Returns the IO factory of this storage.
     *
     * @return the factory wired at init, {@code null} before init
     */
    public IXdStorageIOFactory getIoFactory() {
        return ioFactory;
    }

    /**
     * Returns the cloner of this storage.
     *
     * @return the cloner wired at init, {@code null} before init
     */
    public IXdStorageCloner getCloner() {
        return cloner;
    }

    /** ФАЗА 3B: реестр канонических инстансов B+Дерева (на один storage). */
    private final io.github.xdstorage.resource.XdStorageCanonicalInstanceRegistry canonicalInstances =
            new io.github.xdstorage.resource.XdStorageCanonicalInstanceRegistry();

    /**
     * F1/F4 (docs/tasks/2.4.0/01, 02): реестр версий снимков — на один storage,
     * независим от жизненного цикла фрагментных кэшей (шрамы удалений переживают
     * release/re-anchor фрагментов).
     */
    private final io.github.xdstorage.resource.cache.XdStorageSnapshotVersionRegistry snapshotVersions =
            new io.github.xdstorage.resource.cache.XdStorageSnapshotVersionRegistry();

    /**
     * Returns the per-storage registry of the committed snapshot versions.
     *
     * @return the registry of the committed snapshot versions
     */
    public io.github.xdstorage.resource.cache.XdStorageSnapshotVersionRegistry getSnapshotVersions() {
        return snapshotVersions;
    }

    /**
     * Returns the per-storage registry of canonical B+tree instances.
     *
     * @return the registry (created with the locator, empty until the tree managers populate it)
     */
    public io.github.xdstorage.resource.XdStorageCanonicalInstanceRegistry getCanonicalInstances() {
        return canonicalInstances;
    }

    /**
     * Returns the reference provider of this storage.
     *
     * @return the provider wired at init, {@code null} before init
     */
    public IXdStorageReferenceProvider getReferencesProvider() {
        return referencesProvider;
    }

    /**
     * The storage's foreign-key engine (wired at init; mock locators may run FK-less).
     *
     * @return the FK engine (a no-op engine when foreign keys are disabled), {@code null} before init
     */
    public IXdStorageForeignKeyEngine getForeignKeyEngine() {
        return foreignKeyEngine;
    }

    /**
     * Shuts the worker thread pool down, clears the canonical B+tree instance
     * registry and the FK-resource cache (cross-storage pollution prevention —
     * FK resources are keyed by class name and reused across storages; their
     * changeRegistry / FK-cache must be released before the old engine goes).
     * Called once when the storage closes.
     */
    public void shutdown() {
        // BULKINDEX (docs/tasks/2.3.0/32): the daemon worker pool + the immediate process
        // exit killed the ASYNC writes mid-flight (the index tree header torn after a
        // clean commit+shutdown — the agent-memory experiment's find). The shutdown()
        // CALL must DRAIN the pool (the bounded await); the FORGOTTEN shutdown (the JVM
        // exit without the call) still cannot hang the JVM — the threads stay daemon.
        this.executor.shutdown();
        try {
            if (!this.executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)) {
                final java.util.List<Runnable> neverRan = this.executor.shutdownNow();
                org.slf4j.LoggerFactory.getLogger(XdStorageServicesLocator.class).warn(
                        "the worker pool did not drain in 30s — {} queued task(s) dropped"
                        + " (the writes may be incomplete)", neverRan.size());
            }
        } catch (final InterruptedException drainInterrupted) {
            Thread.currentThread().interrupt();
            this.executor.shutdownNow();
        }
        this.canonicalInstances.clear();
        // F1/F4: история снимков умирает вместе с хранилищем (документированная граница).
        this.snapshotVersions.clear();
        // FNKEY: release FK resources so their changeRegistry / cache does not
        // pollute the next storage (the same resourceId = class-based key is reused).
        getForeignKeyEngine().getForeignKeyResourcesManager().getResources().clear();
        getForeignKeyEngine().getForeignKeyResourcesManager().getForeignKeyCache().releaseAll();
    }
}
