package io.github.xdstorage.serialization;

import io.github.xdstorage.helpers.IXdStorageSimpleTypeHelper;
import io.github.xdstorage.helpers.XdStorageDefaultSimpleTypeHelper;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.services.XdStorageServicesLocator;

/**
 * The engine's XML-format {@link IXdStorageIOFactory} ("point G"): builds the XML
 * {@link XdStorageDefaultObjectsReader}/{@link XdStorageDefaultObjectsWriter} pair. The
 * codecs are STATELESS SHELLS (their reflection/metadata caches are the class-level
 * concurrent maps — shared, thread-safe by construction), so every call hands out a
 * FRESH instance and no per-thread state exists.
 *
 * <p>IOTLLEAK (docs/tasks/2.2.0/67, 2026-12-05): this factory CACHED the per-thread
 * codec in instance ThreadLocals — the same value→services→factory→ThreadLocal-key
 * cycle as the YAML factory (the writer strongly references the services locator,
 * which references the factory back), which made every ThreadLocalMap entry eternal
 * and retained each storage's whole resource graph in every thread that ever wrote
 * through it. Fresh-instance-per-call is structurally leak-free.</p>
 *
 * <p>Thread-safety: the factory itself is immutable and safe to share across threads.
 * Engine-internal — not part of the public API.</p>
 */
public class XdStorageDefaultIOFactory implements IXdStorageIOFactory {

    private final XdStorageServicesLocator services;
    private final IXdStorageSimpleTypeHelper simpleTypeHelper;
    private final IXdStorageIdGenerator idGenerator;

    /**
     * Creates the XML I/O factory with the engine's default simple-type helper.
     *
     * @param service     the storage services locator (storage root, configuration)
     * @param idGenerator the engine id generator applied when marshalling id fields
     */
    public XdStorageDefaultIOFactory(final XdStorageServicesLocator service, final IXdStorageIdGenerator idGenerator) {
        this(service, new XdStorageDefaultSimpleTypeHelper(), idGenerator);
    }

    /**
     * Creates the XML I/O factory with an explicit simple-type helper.
     *
     * @param services         the storage services locator (storage root, configuration)
     * @param simpleTypeHelper the simple-type SPI used by the produced readers/writers
     * @param idGenerator      the engine id generator applied when marshalling id fields
     */
    public XdStorageDefaultIOFactory(final XdStorageServicesLocator services, final IXdStorageSimpleTypeHelper
            simpleTypeHelper,
                                     final IXdStorageIdGenerator idGenerator) {
        this.services = services;
        this.simpleTypeHelper = simpleTypeHelper;
        this.idGenerator = idGenerator;
    }

    @Override
    public IXdStorageObjectsReader newInstanceReader() {
        // IOTLLEAK: свежий экземпляр на вызов — никакой пер-поточной state (см. javadoc).
        return new XdStorageDefaultObjectsReader(simpleTypeHelper);
    }

    @Override
    public IXdStorageObjectsWriter newInstanceWriter() {
        // IOTLLEAK: свежий экземпляр на вызов (см. javadoc класса).
        return new XdStorageDefaultObjectsWriter(services, simpleTypeHelper, idGenerator);
    }
}
