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

package io.github.xdstorage.serialization.yaml;

import io.github.xdstorage.helpers.IXdStorageSimpleTypeHelper;
import io.github.xdstorage.helpers.XdStorageDefaultSimpleTypeHelper;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.serialization.*;
import io.github.xdstorage.services.XdStorageServicesLocator;

/**
 * The engine's YAML-format {@link IXdStorageIOFactory} (the storage default): builds
 * {@link XdStorageYamlObjectsReader}/{@link XdStorageYamlObjectsWriter} and exposes the
 * codec pieces the commit journal reuses. The codecs are STATELESS SHELLS (their
 * reflection/metadata caches are the class-level concurrent maps — shared, thread-safe
 * by construction), so every call hands out a FRESH instance and no per-thread state
 * exists.
 *
 * <p>IOTLLEAK (docs/tasks/2.2.0/67, 2026-12-05): this factory CACHED the per-thread
 * codec in instance ThreadLocals — and the writer strongly references the services
 * locator, which references the factory back, which owns the ThreadLocal (the map key).
 * That value→services→factory→key cycle made every ThreadLocalMap entry ETERNAL: each
 * storage's whole resource/cache graph stayed reachable from every thread that ever
 * wrote through it (~9.2 MB per open→load→shutdown cycle at 5k records — the OOME face
 * of the scan_cold driver). Fresh-instance-per-call is structurally leak-free and costs
 * two thin allocations per file I/O.</p>
 *
 * <p>Thread-safety: the factory itself is immutable and safe to share across threads.
 * Engine-internal — not part of the public API.</p>
 */
public class XdStorageYamlIOFactory implements IXdStorageIOFactory {

    private final XdStorageServicesLocator services;
    private final IXdStorageSimpleTypeHelper simpleTypeHelper;
    private final IXdStorageIdGenerator idGenerator;

    /**
     * Creates the YAML I/O factory with the engine's default simple-type helper.
     *
     * @param service     the storage services locator (configuration, storage root)
     * @param idGenerator the engine id generator applied when marshalling id fields
     */
    public XdStorageYamlIOFactory(final XdStorageServicesLocator service, final IXdStorageIdGenerator idGenerator) {
        this(service, new XdStorageDefaultSimpleTypeHelper(), idGenerator);
    }

    /**
     * Creates the YAML I/O factory with an explicit simple-type helper.
     *
     * @param services         the storage services locator (configuration, storage root)
     * @param simpleTypeHelper the simple-type SPI used by the produced readers/writers
     * @param idGenerator      the engine id generator applied when marshalling id fields
     */
    public XdStorageYamlIOFactory(final XdStorageServicesLocator services, final IXdStorageSimpleTypeHelper
            simpleTypeHelper,
                                  final IXdStorageIdGenerator idGenerator) {
        this.services = services;
        this.simpleTypeHelper = simpleTypeHelper;
        this.idGenerator = idGenerator;
    }

    @Override
    public IXdStorageObjectsReader newInstanceReader() {
        // S-1: движок по умолчанию строг (обрезанный файл = отказ загрузки);
        // XdStorageConfig.acceptMissingEofSentinel включает легаси-режим для миграции.
        // IOTLLEAK: свежий экземпляр на вызов — никакой пер-поточной state (см. javadoc).
        final boolean strict = services.getStorageConfig() == null
                || !services.getStorageConfig().isAcceptMissingEofSentinel();
        // 82 BLOB: the file-backed storage hands the reader its blob store — the
        // @XdStorageBlob fields materialise from the content-addressed side files.
        final io.github.xdstorage.blob.XdStorageBlobStore blobs = services.getStorageFolder() == null ? null
                : io.github.xdstorage.blob.XdStorageBlobStore.forFolder(services.getStorageFolder());
        return new XdStorageYamlObjectsReader(simpleTypeHelper, strict, blobs);
    }

    @Override
    public IXdStorageObjectsWriter newInstanceWriter() {
        // IOTLLEAK: свежий экземпляр на вызов — ThreadLocal-кэш рвал удержанием services
        // (см. javadoc класса).
        return new XdStorageYamlObjectsWriter(services, simpleTypeHelper, idGenerator);
    }

    /** W-1: доступ кодека журнала коммитов к простым типам (пакетный, внутренний). */
    IXdStorageSimpleTypeHelper simpleTypeHelper() {
        return simpleTypeHelper;
    }

    /** W-1: генератор id для writeObjectData при записи тела объекта в журнал. */
    IXdStorageIdGenerator idGenerator() {
        return idGenerator;
    }

    /** 82 BLOB: the blob store for the journal replay's field materialisation
     *  ({@code null} for a non-file configuration). */
    io.github.xdstorage.blob.XdStorageBlobStore blobStore() {
        return services.getStorageFolder() == null ? null
                : io.github.xdstorage.blob.XdStorageBlobStore.forFolder(services.getStorageFolder());
    }
}
