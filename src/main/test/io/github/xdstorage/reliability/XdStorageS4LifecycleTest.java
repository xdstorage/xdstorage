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

package io.github.xdstorage.reliability;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * S-4: жизненный цикл — после shutdown() публичные вызовы падают громко;
 * shutdown идемпотентен; опционально — daemon-воркеры (забытый shutdown()
 * не вешает выход JVM) и shutdown-хук.
 */
@DisplayName("S-4: жизненный цикл хранилища (closed-guard, daemon, хук)")
public class XdStorageS4LifecycleTest {

    @Test
    @DisplayName("После shutdown() операции падают с понятным исключением; повторный shutdown безопасен")
    public void testUseAfterShutdownFailsLoudly() throws Exception {
        final Path dir = Files.createTempDirectory("s4_closed_guard_db");
        try {
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("s4-lifecycle", dir.toString(), 128);
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new BenchmarkEntity("s4-1", "payload"), tx);
            tx.commit();

            storage.shutdown();
            storage.shutdown(); // идемпотентность

            assertThrows(RuntimeException.class, () -> storage.beginTransaction(),
                    "begin after shutdown must fail loudly");
            // EXSURF 78: the closed-storage OPERATION refusal = the checked bucket now
            assertThrows(io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> storage.save(new BenchmarkEntity("s4-2", "x")),
                    "save after shutdown must fail loudly");
            assertThrows(RuntimeException.class, () -> storage.getTransactionManager(),
                    "transaction manager access after shutdown must fail loudly");
        } finally {
            deleteQuietly(dir);
        }
    }

    @Test
    @DisplayName("daemonWorkerThreads: воркеры пула — daemon (забытый shutdown() не вешает JVM)")
    public void testDaemonWorkerThreadsOption() throws Exception {
        final Path dir = Files.createTempDirectory("s4_daemon_db");
        try {
            final XdStorageConfig config = XdStorageConfig.builder().daemonWorkerThreads(true).build();
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("s4-daemon", dir.toString(), 128,
                    config);
            try {
                // форсируем создание воркера через executor сервис-локатора (рефлексия: класс пакето-приватный)
                final Object services = readField(storage, "services");
                final java.util.concurrent.ExecutorService executor =
                        (java.util.concurrent.ExecutorService) readField(services, "executor");
                // The thread judged is the one that ran THIS storage's task — not every thread of the
                // JVM. The names are per storage ("xdstorage-worker-1" in each of them), and a storage
                // another test left open keeps its own, non-daemon workers alive: the first Windows run
                // of the suite (2026-11-27) failed on one of those, in a class order Linux never produced.
                final Boolean ownWorkerIsDaemon = executor.submit(() -> Thread.currentThread().isDaemon()
                        && Thread.currentThread().getName().startsWith("xdstorage-worker-"))
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);

                assertTrue(ownWorkerIsDaemon,
                        "the thread that ran this storage's task must be a daemon worker in daemon mode");
            } finally {
                storage.shutdown();
            }
        } finally {
            deleteQuietly(dir);
        }
    }

    @Test
    @DisplayName("registerShutdownHook: хук регистрируется при открытии и снимается в shutdown()")
    public void testShutdownHookRegisteredAndRemoved() throws Exception {
        final Path dir = Files.createTempDirectory("s4_hook_db");
        try {
            final XdStorageConfig config = XdStorageConfig.builder().registerShutdownHook(true).build();
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("s4-hook", dir.toString(), 128,
                    config);
            final Object hook = readField(storage, "shutdownHook");
            assertNotNull(hook, "shutdown hook must be registered while the storage is open");

            storage.shutdown();
            assertNull(readField(storage, "shutdownHook"), "hook must be removed on explicit shutdown");
        } finally {
            deleteQuietly(dir);
        }
    }

    @Test
    @DisplayName("Конфиг по умолчанию (таймаут 15000 — raised 2026-11-22, the cold-first-tx codegen; пул 15, SNAPSHOT)")
    public void testDefaultsMatchPreConfigBehavior() {
        final XdStorageConfig defaults = XdStorageConfig.defaults();
        assertEquals(15000L, defaults.getDefaultTransactionTimeoutMillis());
        assertEquals(15, defaults.getWorkerPoolSize());
        assertFalse(defaults.isDurableWrites());
        assertFalse(defaults.isAcceptMissingEofSentinel());
        // 47 FTS round (2026-12-17): the default FLIPPED to true — the forgotten
        // shutdown() no longer hangs the plain embedded main (the live-run finding)
        assertTrue(defaults.isDaemonWorkerThreads());
        assertFalse(defaults.isRegisterShutdownHook());
    }

    private static Object readField(final Object target, final String name) throws Exception {
        // EXSURF 78: the consumer-side instance is the exception-surface proxy — unwrap to
        // the raw impl before the field read (the fields live on XdStorage)
        Object source = target;
        if (java.lang.reflect.Proxy.isProxyClass(source.getClass())) {
            final java.lang.reflect.InvocationHandler handler =
                    java.lang.reflect.Proxy.getInvocationHandler(source);
            final java.lang.reflect.Field df = handler.getClass().getDeclaredField("delegate");
            df.setAccessible(true);
            source = df.get(handler);
        }
        Class<?> clazz = source.getClass();
        while (clazz != null) {
            try {
                final Field field = clazz.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(source);
            } catch (final NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private void deleteQuietly(final Path dir) {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (final Throwable ignored) {
        }
    }
}
