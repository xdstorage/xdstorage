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

    /** One pending field: the hash and the store the bytes live behind. */
    public static final class Pending {
        public final String hash;
        public final XdStorageBlobStore store;

        Pending(final String hash, final XdStorageBlobStore store) {
            this.hash = hash;
            this.store = store;
        }
    }

    /** (class#id) → (field name → the pending hash + its store). */
    private static final Map<String, Map<String, Pending>> PENDING = new ConcurrentHashMap<>();

    /** The (class, id) registry key. */
    public static String keyFor(final String className, final Object id) {
        return className + "#" + id;
    }

    /** Records the pending hash for the record's blob field (the load path). */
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

    /** Answers the pending entry, or {@code null} when the field is not pending. */
    public static Pending pending(final String className, final Object id, final String fieldName) {
        final Map<String, Pending> fields = PENDING.get(keyFor(className, id));
        return fields == null ? null : fields.get(fieldName);
    }
}
