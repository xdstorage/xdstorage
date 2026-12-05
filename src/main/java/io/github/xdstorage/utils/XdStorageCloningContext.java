package io.github.xdstorage.utils;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The per-thread "already cloned" map shared by the MVCC cloning machinery
 * ({@code XdStorageMvccGraphCloner} / {@code XdStoragePojoCloner}): an identity-keyed map that
 * terminates reference cycles, deduplicates repeated references and lets nested clone calls
 * recognize their root. Thread-confined by construction — each cloning thread walks its own
 * graph. Engine-internal — not part of the public API.
 */
public final class XdStorageCloningContext {
    private static final ThreadLocal<Map<Object, Object>> cloningContext = ThreadLocal
            .withInitial(IdentityHashMap::new);

    /**
     * LOUDFAILURES (docs/tasks/2.2.0/02): the strict-fill flag — set by
     * {@code XdStorageMvccGraphCloner.fillFromSameTypeObject} for the duration of the
     * graph fill. Strict = the field accessors ({@code XdStorageObjectField.set/get})
     * PROPAGATE the reflective failures instead of the log-and-continue: the fill is the
     * materialization of a READ result and the rollback restore — a half-filled entity
     * returned silently is the quiet-wrong-result the task bans. Thread-confined like
     * the visited map.
     */
    private static final ThreadLocal<Boolean> strictFill = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private XdStorageCloningContext() {}

    /**
     * Whether the current thread is inside a STRICT graph fill (the accessors propagate
     * the reflective failures).
     *
     * @return the strict-fill flag of the calling thread
     */
    public static boolean isStrictFill() {
        return strictFill.get();
    }

    /** Sets the strict-fill flag for the calling thread (the caller restores it in finally).
     *
     * @param strict whether the field accessors propagate the reflective failures
     */
    public static void setStrictFill(final boolean strict) {
        strictFill.set(strict);
    }

    /** Removes the strict-fill flag from the calling thread (the leak hygiene). */
    public static void clearStrictFill() {
        strictFill.remove();
    }

    /**
     * Returns the calling thread's identity-keyed visited map (created on first access, possibly empty).
     *
     * @return the calling thread's identity-keyed visited map (created on first access, possibly empty)
     */
    public static Map<Object, Object> get() {
        return cloningContext.get();
    }

    /**
     * Returns {@code true} when the calling thread's map is empty, i.e. no clone walk is in progress.
     *
     * @return {@code true} when the calling thread's map is empty, i.e. no clone walk is in progress
     */
    public static boolean isRootCall() {
        return cloningContext.get().isEmpty();
    }

    /** Empties the calling thread's map, releasing the whole visited-graph bookkeeping. */
    public static void clear() {
        cloningContext.get().clear();
    }
}
