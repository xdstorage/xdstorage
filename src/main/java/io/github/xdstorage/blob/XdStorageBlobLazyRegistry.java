package io.github.xdstorage.blob;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 82 BLOB (the lazy mode, the owner's choice B): the pending
 * (record class + id → field → hash) entries left behind by the load of the
 * {@code lazy = true} fields. KEYED BY (CLASS, ID), not the instance identity —
 * the MVCC reads hand out CLONES of the parsed instances, so the identity of
 * the load-returned object never matches the parsed one; the (class, id) key
 * lets every clone of the same record fill itself.
 *
 * <p>The entries are small (the hash strings + the thin store handles) and the
 * materialization is REPEATABLE (the entry survives the fills — any clone can
 * fill later); the whole table clears at the cap as the coarse guard.</p>
 *
 * <p>Engine-internal — not part of the public API; the surface = the provider's
 * {@code materializeBlobs}.</p>
 */
public final class XdStorageBlobLazyRegistry {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(XdStorageBlobLazyRegistry.class);

    private static final int CAP = 50_000;

    private XdStorageBlobLazyRegistry() {
    }

    /** One pending field: the SHA-256 hash the record YAML carries and the
     *  blob store the bytes live behind (the store handle rides the entry so
     *  the materialisation never needs the storage folder again). */
    public static final class Pending {
        /** The content address the record YAML holds for this field. */
        public final String hash;
        /** The store the bytes are read from at the materialisation time. */
        public final XdStorageBlobStore store;

        Pending(final String hash, final XdStorageBlobStore store) {
            this.hash = hash;
            this.store = store;
        }
    }

    /** (class#id) → (field name → the pending hash + its store). */
    private static final Map<String, Map<String, Pending>> PENDING = new ConcurrentHashMap<>();

    /**
     * Builds the registry key for one record: the class name and the id,
     * joined so the materialisation can find the entry from the loaded
     * instance alone. Keyed by (class, id) — NOT by the instance identity —
     * because the MVCC reads hand out clones: any copy of the same record
     * must be able to fill its own lazy fields.
     *
     * @param className the entity class's fully-qualified name
     * @param id        the record's id value
     * @return the stable {@code class#id} registry key
     */
    public static String keyFor(final String className, final Object id) {
        return className + "#" + id;
    }

    /**
     * Records the pending hash for one record's blob field — the load path
     * calls this for every {@code lazy = true} field it parsed. The call
     * happens AFTER the whole field loop (the id may parse after a blob
     * field in the alphabetical YAML order, so the registration waits for
     * the id to be known).
     *
     * @param className the entity class's fully-qualified name
     * @param id        the record's id value
     * @param fieldName the blob field's name
     * @param hash      the SHA-256 hash the record YAML carried
     * @param store     the store the bytes are materialised from later
     */
    public static void remember(final String className, final Object id, final String fieldName,
                                final String hash, final XdStorageBlobStore store) {
        if (PENDING.size() >= CAP) {
            log.warn("82 BLOB: the lazy-pending table hit the {} cap and cleared — the"
                    + " already-loaded instances answer 0 on materializeBlobs until reloaded", CAP);
            PENDING.clear();
        }
        PENDING.computeIfAbsent(keyFor(className, id), k -> new ConcurrentHashMap<>())
                .put(fieldName, new Pending(hash, store));
    }

    /**
     * Answers the pending entry for one record's blob field. The entry
     * SURVIVES the fills — the materialisation is repeatable, any clone of
     * the same record fills itself (the MVCC reads hand out clones, so the
     * identity of one loaded copy proves nothing).
     *
     * @param className the entity class's fully-qualified name
     * @param id        the record's id value
     * @param fieldName the blob field's name
     * @return the pending hash + store, or {@code null} when nothing is
     *         pending (the eager field, or the table was capped out)
     */
    public static Pending pending(final String className, final Object id, final String fieldName) {
        final Map<String, Pending> fields = PENDING.get(keyFor(className, id));
        return fields == null ? null : fields.get(fieldName);
    }
}
