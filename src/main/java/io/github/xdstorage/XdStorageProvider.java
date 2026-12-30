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

package io.github.xdstorage;

import io.github.xdstorage.exceptions.XdStorageWrapperGenerationException;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import io.github.xdstorage.object.XdStorageIdentifiableObject;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.utils.XdStorageAtomicFile;
import io.github.xdstorage.utils.XdStorageFolderLock;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.utils.XdStorageFormatMeta;
import io.github.xdstorage.utils.XdStorageProxyCompilationEngine;
import io.github.xdstorage.utils.XdStorageVersion;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The factory and JVM-wide registry for storage instances — the entry point of the
 * library. {@link #newOrGetFileStorage} opens (or returns the already-open) storage,
 * {@link #verify} runs the read-only integrity walk over a folder.
 *
 * <p>Static state is per-JVM, not per-storage: the name&rarr;instance registry below,
 * the codegen caches and the global MVCC commit counter (see {@code docs/EMBEDDING.md}
 * &sect; JVM-wide static state). Instances are closed with {@link IXdStorage#shutdown()},
 * which releases the folder lock and unregisters the name.
 */
public class XdStorageProvider {

    private static final Logger log = LoggerFactory.getLogger(XdStorageProvider.class);

    /** Static factory/registry only — not instantiated (the implicit constructor stays public for source
     * compatibility). */
    public XdStorageProvider() {
    }

    /**
     * Default fragment size (objects per class file, {@code StoreAsClassObjects} policy).
     * 128 — the measured optimum of the configuration sweep (docs/history/PERFORMANCE-RECOMMENDATIONS.md
     * &sect;5): lowest commit latency, best insert throughput, flat scans; roughly tens-to-hundreds
     * of KB per file for typical small entities. Fragment files above ~1 MB are a red flag (the
     * whole file is rewritten on every commit), below ~10 KB they pay per-file overhead (cold
     * scans, open file descriptors). The 128&ndash;512 range leaves headroom for entities larger
     * than the reference ~430 bytes.
     */
    public static final int DEFAULT_FRAGMENT_SIZE = 128;

    /**
     * A2: the library version (semver, e.g. "2.0.0") — the same value a storage instance
     * returns from {@code getVersion()}. Read from the Maven-filtered
     * {@code /xdstorage.properties} resource; "unknown" without Maven filtering.
     *
     * @return the library version string (e.g. "2.1.0"), never {@code null}
     */
    public static String getVersion() {
        return XdStorageVersion.getVersion();
    }

    private static Map<String, IXdFileStorage> storages = new ConcurrentHashMap<>();

    private static Lock lock = new ReentrantLock();

    /**
     * VERIFY (docs/tasks/2.1.0/26): a read-only integrity walk over a storage folder —
     * the mechanized after-a-power-loss recipe (EMBEDDING.md § After a power loss).
     *
     * <p>Per engine-owned file: the S-1 EOF-sentinel state (truncated base vs intact),
     * journal presence/state/record-count (torn tails named), and structural entry counts;
     * per class: data objects vs id-index entries (enforced on clean folders — with
     * journals present the counts reconcile at replay); folder-level: the format marker,
     * orphaned journals, stale {@code .tmp} litter, and a live folder lock (reported —
     * "results unreliable" — never refused).
     *
     * <p>Boundaries: never repairs, never opens a storage, never takes the folder lock —
     * a stale/traveled {@code .lock} does not block a verify (the task-19 lock semantics).
     * The B+tree key-set reconciliation stays FP-5's scope (2.3.0); this walk checks the
     * tree files' sentinels and reports their entry counts.
     *
     * @param folder the storage folder (open or closed; open is reported as "in use")
     * @return the report; {@link XdStorageVerifyReport#isOk()} answers "nothing to act on"
     */
    public static XdStorageVerifyReport verify(final String folder) {
        return io.github.xdstorage.utils.XdStorageFolderVerifier.verify(new File(folder));
    }

    /**
     * {@link File} form of {@link #verify(String)}.
     *
     * @param folder the storage folder (open or closed)
     * @return the report; {@link XdStorageVerifyReport#isOk()} answers "nothing to act on"
     */
    public static XdStorageVerifyReport verify(final File folder) {
        return io.github.xdstorage.utils.XdStorageFolderVerifier.verify(folder);
    }

    /**
     * {@link java.nio.file.Path} form of {@link #verify(String)}.
     *
     * @param folder the storage folder (open or closed)
     * @return the report; {@link XdStorageVerifyReport#isOk()} answers "nothing to act on"
     */
    public static XdStorageVerifyReport verify(final java.nio.file.Path folder) {
        return io.github.xdstorage.utils.XdStorageFolderVerifier.verify(folder.toFile());
    }

    /**
     * 82 BLOB: removes the unreferenced blob side files (the orphan sweep). The
     * referenced set is scanned from the data record files (the '[B'-typed fields'
     * hash values); every blob file whose hash no record carries is deleted. Run
     * AFTER the records that dropped their blobs are committed and checkpointed —
     * a sweep against a live base with pending journal writes can delete a blob a
     * replayed record would reference back.
     *
     * @param folder the storage folder (closed, or open read-only without pending writes)
     * @return the deleted orphan file count
     */
    /**
     * 82 BLOB (the lazy mode, the owner's choice B): fills the {@code lazy = true}
     * blob fields of the instance from the content-addressed side files. The load
     * leaves such fields {@code null} and remembers the hashes in the weak
     * registry; this call reads the bytes, sets them via the standard setters'
     * field access and drops the entry (the second call = a no-op). The instance
     * must be the SAME object the load returned (the identity-keyed registry).
     *
     * <p>THE UPDATE CONTRACT: an update() of an instance with a not-yet-materialised
     * lazy field drops that field's reference (the null replaces the hash) —
     * materialise (or re-set) the field before the update.
     *
     * @param instance the loaded instance whose lazy blob fields to fill
     * @return the number of the fields materialised now (0 = nothing pending)
     */
    public static int materializeBlobs(final Object instance) {
        if (instance == null) {
            return 0;
        }
        int filled = 0;
        try {
            // the MVCC reads hand out WRAPPED instances (the SimpleWrapper subclasses
            // hold their data in the wrapped object; the inherited fields stay dead) —
            // unwrap before the id read and the field sets
            final Object target = io.github.xdstorage.utils.XdStorageObjectUtils
                    .getWrappedObjectOrSameObject(instance);
            final Class<?> cl = io.github.xdstorage.utils.XdStorageObjectUtils.getEntityClass(target.getClass());
            final io.github.xdstorage.utils.XdStorageClassInfo clInfo =
                    io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(cl);
            Object id = null;
            if (clInfo.getIdField() != null) {
                clInfo.getIdField().field.setAccessible(true);
                id = clInfo.getIdField().field.get(target);
            }
            if (id == null) {
                return 0; // the unsaved instance has no (class, id) pending entry
            }
            for (final io.github.xdstorage.utils.XdStorageObjectField field : clInfo.getFields().values()) {
                if (!field.getFieldInfo().isBlob() || !field.getFieldInfo().isBlobLazy()) {
                    continue;
                }
                final io.github.xdstorage.blob.XdStorageBlobLazyRegistry.Pending pending =
                        io.github.xdstorage.blob.XdStorageBlobLazyRegistry.pending(cl.getName(), id,
                                field.getName());
                if (pending == null) {
                    continue;
                }
                final byte[] bytes = pending.store.read(pending.hash);
                field.set(target, bytes);
                filled++;
            }
        } catch (final java.io.IOException | ReflectiveOperationException e) {
            throw new io.github.xdstorage.exceptions.XdStorageRuntimeException(
                    "blob materialization failed — the side file is missing or unreadable", e);
        }
        return filled;
    }

    /** Sweeps the unreferenced blob files (the referenced set = the text-level
     *  scan of the data records; orphans move to the quarantine).
     *
     * @param folder the storage folder
     * @return the number of the swept (quarantined) blob files
     */
    public static int sweepBlobs(final String folder) {
        final java.util.Set<String> referenced =
                io.github.xdstorage.utils.XdStorageFolderVerifier.collectBlobReferences(new File(folder));
        try {
            return new io.github.xdstorage.blob.XdStorageBlobStore(java.nio.file.Paths.get(folder))
                    .sweep(referenced);
        } catch (final java.io.IOException e) {
            throw new io.github.xdstorage.exceptions.XdStorageRuntimeException(
                    "blob sweep failed on " + folder, e);
        }
    }


    /**
     * Opens a storage, or returns the instance already open under this name.
     *
     * <p><b>The registry is keyed by name, per JVM.</b> A repeat call with the same
     * {@code name} returns the <em>existing</em> instance and IGNORES {@code folder} (and
     * every other argument) — a WARN is logged. Call {@code shutdown()} on the instance to
     * unregister the name before reopening under changed parameters.
     *
     * <p>The folder is locked exclusively for the storage's lifetime (OS file lock +
     * the same-JVM registry): a second opener — another process or another instance in
     * this JVM — fails with {@code XdStorageFolderLock.XdStorageInUseException}
     * (unchecked; the API predates the lock and cannot declare a checked exception).
     * At open the format marker is checked: a legacy 1.x folder opens with an INFO
     * (YAML content needs {@code acceptMissingEofSentinel(true)} until the first commit),
     * a folder written by a NEWER library is rejected loudly.
     *
     * <p>The storage holds a pool of non-daemon worker threads
     * ({@code XdStorageConfig.builder().workerPoolSize(...)}) — a forgotten
     * {@code shutdown()} blocks JVM exit.
     *
     * @param name the storage name (the registry key; unique per JVM while open)
     * @param folder the storage folder (created when missing; must be lockable exclusively)
     * @return the open storage under this name (never {@code null})
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked for exclusive use, or the on-disk format is not
     *         supported by this library version
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder) {
        return newOrGetFileStorage(name, folder, DEFAULT_FRAGMENT_SIZE, FilesFormat.YAML, XdStorageConfig.defaults());
    }

    /**
     * Opens (or returns the already-open) storage with an explicit configuration, YAML
     * format and the recommended fragment size — see {@link #newOrGetFileStorage(String, String)}.
     *
     * @param name the storage name (the registry key)
     * @param folder the storage folder
     * @param config the open-time configuration; {@code null} means {@link XdStorageConfig#defaults()}
     * @return the open storage under this name
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked, the format is unsupported, or the config is illegal for
     *         the format (e.g. {@code journalWrites(true)} with a non-YAML format)
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder, final XdStorageConfig
            config) {
        return newOrGetFileStorage(name, folder, DEFAULT_FRAGMENT_SIZE, FilesFormat.YAML, config);
    }

    /**
     * Opens (or returns the already-open) storage with an explicit fragment size, YAML
     * format and default configuration — see {@link #newOrGetFileStorage(String, String)}.
     *
     * @param name the storage name (the registry key)
     * @param folder the storage folder
     * @param fragmentSize objects per class file ({@code StoreAsClassObjects}); see
     *                     {@link #DEFAULT_FRAGMENT_SIZE}
     * @return the open storage under this name
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked or the format is unsupported
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder, final int fragmentSize) {
        return newOrGetFileStorage(name, folder, fragmentSize, FilesFormat.YAML, XdStorageConfig.defaults());
    }

    /**
     * Opens (or returns the already-open) storage with an explicit on-disk format — see
     * {@link #newOrGetFileStorage(String, String)}. Journaling ({@code journalWrites}) is
     * supported for the {@link FilesFormat#YAML} format only; a non-YAML format with
     * journaling enabled is rejected at open.
     *
     * @param name the storage name (the registry key)
     * @param folder the storage folder
     * @param fragmentSize objects per class file; see {@link #DEFAULT_FRAGMENT_SIZE}
     * @param format the on-disk serialization format
     * @return the open storage under this name
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked, the format is unsupported, or journaling was requested
     *         for a non-YAML format
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder, final int fragmentSize,
            FilesFormat format) {
        return newOrGetFileStorage(name, folder, fragmentSize, format, XdStorageConfig.defaults());
    }

    /**
     * FP-3 (docs/tasks/2.2.0/08): a storage cannot work without wrapper classes, so their
     * supply is checked at STARTUP — for the engine's own record base class, which every
     * storage needs. Until 2.2.0 a runtime that could deliver none (a JRE, a read-only
     * working directory) went on with the dummy wrappers behind one log line; now the
     * refusal comes when the storage is opened, by name, with the way out — before the
     * folder is locked or touched. The check compiles nothing: on a JDK without build-time
     * wrappers the wrappers are still generated at the first use of a class, as before.
     */
    private static void ensureWrapperSupply() {
        try {
            XdStorageProxyCompilationEngine.ensureWrapperSupply(XdStorageIdentifiableObject.class);
        } catch (final XdStorageRuntimeException | XdStorageWrapperGenerationException e) {
            // EXSURF 78: the OPEN bucket stays unchecked (the lifecycle refusal — the
            // checked codegen type arrives at the open as the wrapped unchecked refusal;
            // the OPERATION bucket is the checked one and is enforced at the facade proxy)
            throw new XdStorageRuntimeException("XdStorage cannot open a storage here", e);
        }
    }

    /**
     * Opens (or returns the already-open) storage: YAML format (the engine default) with
     * an explicit fragment size and configuration — see
     * {@link #newOrGetFileStorage(String, String)}.
     *
     * @param name the storage name (the registry key)
     * @param folder the storage folder
     * @param fragmentSize objects per class file; see {@link #DEFAULT_FRAGMENT_SIZE}
     * @param config the open-time configuration; {@code null} means defaults
     * @return the open storage under this name
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked or the format/config combination is illegal
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder, final int fragmentSize,
            final XdStorageConfig config) {
        return newOrGetFileStorage(name, folder, fragmentSize, FilesFormat.YAML, config);
    }

    /**
     * Opens (or returns the already-open) storage with every parameter explicit — the
     * full form; the other overloads delegate here. See
     * {@link #newOrGetFileStorage(String, String)} for the registry, folder-lock and
     * format-marker contract.
     *
     * @param name the storage name (the registry key)
     * @param folder the storage folder
     * @param fragmentSize objects per class file; see {@link #DEFAULT_FRAGMENT_SIZE}
     * @param format the on-disk serialization format
     * @param config the open-time configuration; {@code null} means
     *               {@link XdStorageConfig#defaults()}
     * @return the open storage under this name
     * @throws io.github.xdstorage.exceptions.XdStorageRuntimeException when the folder
     *         cannot be locked, the on-disk format is newer than this library, the
     *         format/config combination is illegal — or when this runtime can deliver no
     *         wrapper class at all (no pre-generated wrapper, and no compiler or nowhere to
     *         compile one; docs/EMBEDDING.md § Codegen requirements)
     */
    public static IXdFileStorage newOrGetFileStorage(final String name, final String folder, final int fragmentSize,
                                                     final FilesFormat format, final XdStorageConfig config) {
        final XdStorageConfig cfg = config == null ? XdStorageConfig.defaults() : config;
        IXdFileStorage storage = storages.get(name);
        if (storage == null) {
            lock.lock();
            try {
                storage = storages.get(name);
                if (storage == null) {
                    ensureWrapperSupply();
                    // MULTIREAD (docs/tasks/2.3.0/28): the read-only MOUNT takes NO seat —
                    // it skips the exclusive lock, the format-marker write, the MODEL.yaml
                    // refresh and the stale-.tmp sweep, and serves the committed state as
                    // of the mount. The single-writer contract stands: the writer's seat is
                    // untouched, the mutations on the mounted instance refuse in XdStorage.
                    final boolean readOnlyMount = cfg.isReadOnlyMount();
                    final XdStorageFolderLock folderLock;
                    if (readOnlyMount) {
                        folderLock = null;
                        log.info("storage '{}' mounted READ-ONLY (no writer seat, the snapshot"
                                + " as of the mount): {}", name, folder);
                    } else {
                        // S-3: эксклюзивная блокировка каталога (между процессами и инстансами JVM).
                        // Checked-исключение в сигнатуру добавить нельзя (ломает API): занятый каталог
                        // = unchecked XdStorageFolderLock.XdStorageInUseException, IOError = unchecked обертка
                        try {
                            folderLock = XdStorageFolderLock.acquire(new File(folder));
                        } catch (final java.io.IOException e) {
                            throw new io.github.xdstorage.exceptions.XdStorageRuntimeException(
                                    "storage folder " + folder + " cannot be locked for exclusive use", e);
                        }
                    }
                    boolean created = false;
                    try {
                        if (!readOnlyMount) {
                            // A2: format marker under the exclusive folder lock, before any engine state
                            // is built — announces "opened storage X, format vN", initializes the marker
                            // on a fresh folder, flags a legacy 1.x folder, rejects a newer-format folder.
                            XdStorageFormatMeta.onOpen(new File(folder), name, format.name());
                        }
                        final XdStorage raw = new XdStorage(name, folder, fragmentSize, format, cfg);
                        if (folderLock != null) {
                            raw.attachFolderLock(folderLock);
                        }
                        if (!readOnlyMount) {
                            // DATACLI 83 (docs/tasks/2.2.0/83): MODEL.yaml lives in the folder —
                            // written inside the exclusive folder lock; a fresh folder gains the
                            // skeleton, an old folder gains its model lazily at the first open made
                            // with the entity classes on the classpath. The read-only mounts skip
                            // (the descriptor logs and returns). THE DECLARED MODEL (the collab
                            // task api-interop-write-relay): the config-declared classes join the
                            // generation even before their first save.
                            io.github.xdstorage.model.XdStorageModelDescriptor.refresh(
                                    new File(folder).toPath(), fragmentSize,
                                    cfg.getDeclaredModelClasses());
                        }
                        // EXSURF 78: the exception-surface boundary wraps the instance ONCE at
                        // creation — the registry holds the proxy, every return hands out the
                        // same contract-enforcing view (the identity stays stable for the life
                        // of the storage)
                        storage = io.github.xdstorage.exceptions.XdStorageExceptionSurface.wrap(raw, readOnlyMount);
                        created = true;
                    } finally {
                        if (!created && folderLock != null)
                            folderLock.close();
                    }
                    storages.put(name, storage);

                    // S-5: зачистка .tmp-мусора прошлого сбоя + сводка открытия (объектные
                    // счетчики неизвестны до ленивой prepare — считаем файлы); the read-only
                    // mount skips the sweep (a delete = a write)
                    final File root = new File(folder);
                    final int swept = readOnlyMount ? 0 : XdStorageAtomicFile.sweepStaleTempFiles(root);
                    log.info("storage '{}' ready: {} structure file(s), {} data file(s), {} stale .tmp swept; config " +
                            "{}",
                            name, countFiles(new File(root, "structure"), false),
                            countFiles(new File(root, "data"), true), swept, cfg);
                    return storage;
                }
            } finally {
                lock.unlock();
            }
        }
        // GOTCHA для тестов и встраивания: реестр держит инстанс по ИМЕНИ до shutdown() —
        // повторный вызов с тем же именем вернет СТАРЫЙ инстанс (с его кэшами и файлами),
        // даже если каталог удалили и пересоздали. Без этого WARN такие сюрпризы не видны.
        log.warn("storage '{}' requested again — returning the EXISTING instance (registry holds it until shutdown())",
                name);
        return storage;
    }

    private static int countFiles(final File dir, final boolean recursive) {
        if (dir == null || !dir.isDirectory())
            return 0;
        final File[] entries = dir.listFiles();
        if (entries == null)
            return 0;
        int count = 0;
        for (final File entry : entries) {
            if (entry.isDirectory()) {
                if (recursive)
                    count += countFiles(entry, true);
            } else if (!entry.getName().endsWith(".tmp")) {
                count++;
            }
        }
        return count;
    }

    static void unregisterStorage(final IXdStorage storage) {
        final String name = storage.getName();
        if (storages.containsKey(name)) {
            log.info("storage '{}' shut down and unregistered", name);
            storages.remove(name);
        }
    }
}
