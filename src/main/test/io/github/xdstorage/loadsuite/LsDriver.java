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

package io.github.xdstorage.loadsuite;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One storage under load, owned by one test: opens it in a temp folder with the scenario's
 * isolation level and journal mode, runs write transactions with the documented client
 * pattern (any refusal of the engine — a first-committer-wins conflict, a latch timeout, a
 * budget refusal — rolls back and retries with fresh reads; anything that is not an engine
 * exception fails the test at once), and reopens under a fresh provider name.
 */
final class LsDriver implements AutoCloseable {

    /** A transaction body: reads and writes through the given transaction only. */
    interface TxBody<R> {
        R run(IXdFileStorage storage, IXdStorageTransaction tx) throws Exception;
    }

    static final long TX_TIMEOUT_MS = 20_000L;

    private final Path folder;
    private final XdStorageConfig config;
    private volatile IXdFileStorage storage;

    /** Refused attempts that were retried (contention, not failures). */
    final AtomicLong retries = new AtomicLong();
    /** rollback() calls that threw — the contract says a rollback never fails. */
    final List<Throwable> rollbackFailures = Collections.synchronizedList(new ArrayList<Throwable>());

    LsDriver(final Path folder, final XdStorageIsolationLevel isolation, final boolean journal) {
        this.folder = folder;
        this.config = XdStorageConfig.builder()
                .isolationLevel(isolation)
                .journalWrites(journal)
                .defaultTransactionTimeoutMillis(TX_TIMEOUT_MS)
                .build();
        open();
    }

    IXdFileStorage storage() {
        return storage;
    }

    private void open() {
        storage = XdStorageProvider.newOrGetFileStorage("ls-" + UUID.randomUUID(), folder.toString(), config);
    }

    /** Clean shutdown, then a fresh instance on the same folder under a new name. */
    void reopen() {
        storage.shutdown();
        open();
    }

    /** Shuts the storage down and returns the verify report of the closed folder. */
    XdStorageVerifyReport shutdownAndVerify() {
        storage.shutdown();
        return XdStorageProvider.verify(folder);
    }

    @Override
    public void close() {
        if (storage != null) {
            storage.shutdown();
        }
    }

    /**
     * Runs the body in a write transaction until a commit succeeds.
     *
     * @return the body's result of the committed attempt
     */
    <R> R write(final TxBody<R> body, final int maxAttempts) throws Exception {
        Throwable last = null;
        for (int attempt = 1; attempt <= maxAttempts; ++attempt) {
            final IXdFileStorage s = storage;
            final IXdStorageTransaction tx = s.beginTransaction(TX_TIMEOUT_MS);
            boolean committed = false;
            try {
                final R result = body.run(s, tx);
                s.commitTransaction(tx);
                committed = true;
                return result;
            } catch (final XdStorageException | XdStorageRuntimeException refused) {
                last = refused;
                retries.incrementAndGet();
            } finally {
                if (!committed) {
                    rollbackQuietly(s, tx);
                }
            }
            Thread.sleep(Math.min(attempt, 20));
        }
        throw new AssertionError("no commit after " + maxAttempts + " attempts", last);
    }

    /** Runs the body in a transaction that is always rolled back (a read). */
    <R> R read(final TxBody<R> body) throws Exception {
        final IXdFileStorage s = storage;
        final IXdStorageTransaction tx = s.beginTransaction(TX_TIMEOUT_MS);
        try {
            return body.run(s, tx);
        } finally {
            rollbackQuietly(s, tx);
        }
    }

    private void rollbackQuietly(final IXdFileStorage s, final IXdStorageTransaction tx) {
        try {
            s.rollbackTransaction(tx);
        } catch (final RuntimeException e) {
            rollbackFailures.add(e);
        }
    }

    /**
     * Runs the tasks concurrently from one start signal and waits for all of them; the first
     * task failure is rethrown (with the others suppressed) after every task has ended.
     */
    static void runConcurrently(final List<Callable<Void>> tasks, final long timeoutSeconds) throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        final CountDownLatch start = new CountDownLatch(1);
        Throwable failure = null;
        try {
            final List<Future<Void>> futures = new ArrayList<>();
            for (final Callable<Void> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            for (final Future<Void> future : futures) {
                try {
                    future.get(timeoutSeconds, TimeUnit.SECONDS);
                } catch (final Exception e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
        } finally {
            pool.shutdownNow();
            if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {
                throw new AssertionError("load workers did not stop");
            }
        }
        if (failure != null) {
            throw new AssertionError("a load worker failed: " + failure, failure);
        }
    }
}
