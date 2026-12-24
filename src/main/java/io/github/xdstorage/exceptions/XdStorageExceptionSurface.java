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

package io.github.xdstorage.exceptions;

import io.github.xdstorage.IXdFileStorage;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * EXSURF 78 (docs/tasks/2.2.0/78): THE EXCEPTION-SURFACE BOUNDARY — the one-point
 * enforcement of the storage's exception contract. The provider wraps every storage
 * instance handed to a consumer in this proxy, so the contract holds regardless of
 * what any engine layer throws:
 *
 * <ul>
 *   <li><b>The operations</b> (save/update/load/delete and every read: find/count/
 *   the search loads, the structure, verify, backup) throw ONLY the checked
 *   {@link XdStorageException}: any runtime escape from the engine layers arrives
 *   here wrapped cause-chained — the original exception is the {@code cause}, the
 *   message names the operation. Already-checked failures pass through UNCHANGED
 *   (single wrap — this is the outermost layer, nothing re-wraps below it).</li>
 *   <li><b>{@code commitTransaction}/{@code rollbackTransaction}</b> throw ONLY the
 *   unchecked {@link XdStorageRuntimeException}: their runtime escapes are
 *   normalized here (an {@code XdStorageRuntimeException} passes as-is; any other
 *   runtime is wrapped cause-chained). The checked declarations cannot escape — the
 *   interface declares none.</li>
 *   <li>The JVM {@link Error}s pass through untouched — never promised.</li>
 * </ul>
 *
 * <p>The delegation is reflective (one hop per facade call — the price of the
 * one-point guarantee; the operation cost dwarfs it). The registry identity is
 * stable: the provider wraps at creation, so one storage = one proxy instance for
 * its whole life.</p>
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public final class XdStorageExceptionSurface implements InvocationHandler {

    private final IXdFileStorage delegate;

    /** The unchecked-bucket methods: the contract line 2 + the lifecycle (shutdown/close). */
    private static final java.util.Set<String> UNCHECKED_BUCKET = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<>(java.util.Arrays.asList("commitTransaction", "rollbackTransaction",
                    "beginTransaction", "shutdown", "close")));

    /** The wrap-message discipline: a null message must not render as a literal "null". */
    private static String describe(final Throwable target) {
        final String message = target.getMessage();
        return message != null ? message : target.getClass().getSimpleName();
    }

    private final boolean readOnlyMount;

    /** The MULTIREAD mutations: refuse on the mounted instance at the PUBLIC boundary —
     *  the engine's own maintenance writes (the index heals, the rebuilds) go through
     *  the raw instance and stay alive; the callers outside the engine refuse. */
    private static final java.util.Set<String> MUTATIONS = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<>(java.util.Arrays.asList("save", "update", "delete", "checkpoint")));

    private XdStorageExceptionSurface(final IXdFileStorage delegate, final boolean readOnlyMount) {
        this.delegate = delegate;
        this.readOnlyMount = readOnlyMount;
    }

    /**
     * Wraps the storage instance in the exception-surface boundary.
     *
     * @param delegate the raw facade instance
     * @return the contract-enforcing view of the same storage
     */
    public static IXdFileStorage wrap(final IXdFileStorage delegate) {
        return wrap(delegate, false);
    }

    /** The same with the MULTIREAD flag: the mounted view refuses the public mutations.
     *
     * @param delegate      the raw facade instance
     * @param readOnlyMount the MULTIREAD flag: true = the mutations refuse
     * @return the contract-enforcing view of the same storage
     */
    public static IXdFileStorage wrap(final IXdFileStorage delegate, final boolean readOnlyMount) {
        return (IXdFileStorage) Proxy.newProxyInstance(
                IXdFileStorage.class.getClassLoader(),
                new Class<?>[]{IXdFileStorage.class},
                new XdStorageExceptionSurface(delegate, readOnlyMount));
    }

    @Override
    public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return method.invoke(delegate, args);
        }
        final String name = method.getName();
        if (readOnlyMount && MUTATIONS.contains(name)) {
            throw new io.github.xdstorage.exceptions.XdStorageException("the storage is mounted"
                    + " read-only (MULTIREAD) — the writes belong to the writer process holding"
                    + " the exclusive seat; reopen as the seat holder to write");
        }
        try {
            return method.invoke(delegate, args);
        } catch (final InvocationTargetException failure) {
            final Throwable target = failure.getTargetException();
            if (UNCHECKED_BUCKET.contains(name)) {
                // the unchecked bucket: commit/rollback (the contract line 2) and the
                // lifecycle (shutdown/close — a finally-rollback/shutdown must never mask
                // the original failure with a checked exception)
                if (target instanceof XdStorageRuntimeException) {
                    throw target;
                }
                if (target instanceof RuntimeException) {
                    throw new XdStorageRuntimeException(name + " failed: " + describe(target), target);
                }
                throw target; // the JVM Errors and the impossible checked (the interface declares none)
            }
            // the operation bucket: ONLY XdStorageException
            if (target instanceof XdStorageException) {
                throw target;
            }
            if (target instanceof Exception) {
                throw new XdStorageException(name + " failed: " + describe(target), target);
            }
            throw target; // the JVM Errors — never promised
        }
    }
}
