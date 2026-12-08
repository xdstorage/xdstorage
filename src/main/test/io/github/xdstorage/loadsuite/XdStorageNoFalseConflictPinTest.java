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
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TME MVCCFCW (docs/tasks/2.3.0/09-mvcc-first-committer-wins.md): the false-conflict
 * counter-family. Nothing a transaction never saw committed may block its write: a
 * foreign staged-and-aborted stage (B1) and a foreign stage the reader predates (B3)
 * cause no conflict; a foreign COMMIT after the older reader's read does (B2).
 */
@DisplayName("MVCCFCW: staged-but-aborted foreign work causes no false conflicts; a foreign commit does")
public class XdStorageNoFalseConflictPinTest {

    private static final String COUNTER = "counter";
    private static final int TIMEOUT_S = 30;

    /** B1: the reader is OLDER than the stager; the stager aborts; the reader writes — no conflict. */
    @ParameterizedTest(name = "B1: the aborted foreign stage causes no false conflict on {0}")
    @EnumSource(LsArm.class)
    public void abortedForeignStageNoConflict(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch readerBegun = new CountDownLatch(1);
            final CountDownLatch ownerStaged = new CountDownLatch(1);
            final CountDownLatch readerHasRead = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the reader never ran");
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> reader = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        readerBegun.countDown();
                        await(ownerStaged);
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        final long read = counter.getBalance();
                        readerHasRead.countDown();
                        counter.setBalance(read + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("committed (read " + read + ")");
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused.getMessage());
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                final Future<?> owner = pool.submit(() -> {
                    await(readerBegun);
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    try {
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 5);
                        s.update(counter, tx);
                        ownerStaged.countDown();
                        await(readerHasRead);
                    } finally {
                        s.rollbackTransaction(tx);
                    }
                    return null;
                });
                owner.get(TIMEOUT_S, TimeUnit.SECONDS);
                assertTrue(reader.get(TIMEOUT_S, TimeUnit.SECONDS), "FALSE CONFLICT on " + arm
                        + ": the only foreign work was staged and ABORTED — " + outcome.get());
                final long stored = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                assertEquals(1L, stored, "the reader's increment lands (nothing foreign was ever committed)");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    /** B2: the reader is OLDER than the writer; the writer commits after the reader's read — the reader loses. */
    @ParameterizedTest(name = "B2: a foreign commit after the older reader's read rejects it on {0}")
    @EnumSource(LsArm.class)
    public void foreignCommitAfterOlderReadRejects(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch readerBegun = new CountDownLatch(1);
            final CountDownLatch readerHasRead = new CountDownLatch(1);
            final CountDownLatch foreignCommitted = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the reader never ran");
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> reader = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        readerBegun.countDown();
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        final long read = counter.getBalance();
                        readerHasRead.countDown();
                        await(foreignCommitted);
                        counter.setBalance(read + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("committed (read " + read + ")");
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused.getMessage());
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                final Future<?> writer = pool.submit(() -> {
                    await(readerBegun);
                    await(readerHasRead);
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 5);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                        foreignCommitted.countDown();
                    }
                    return null;
                });
                writer.get(TIMEOUT_S, TimeUnit.SECONDS);
                assertTrue(!reader.get(TIMEOUT_S, TimeUnit.SECONDS), "the older reader whose read predates the "
                        + "foreign commit must lose loudly on " + arm + " — " + outcome.get());
                final long stored = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                assertEquals(5L, stored, "the winner's +5 is the whole truth on " + arm);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    /** B3/D3: the reader reads (and writes) before the foreign stage even begins — no conflict, ever. */
    @ParameterizedTest(name = "B3: the read predates the foreign stage entirely on {0}")
    @EnumSource(LsArm.class)
    public void readBeforeStageNoConflict(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch readerDone = new CountDownLatch(1);
            final ExecutorService pool = Executors.newFixedThreadPool(1);
            try {
                final Future<Boolean> reader = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                        readerDone.countDown();
                    }
                    return committed;
                });
                assertTrue(reader.get(TIMEOUT_S, TimeUnit.SECONDS));
                // the later foreign stage + rollback must not retroactively poison anything
                final IXdFileStorage s = driver.storage();
                final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                try {
                    final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                    counter.setBalance(counter.getBalance() + 5);
                    s.update(counter, tx);
                } finally {
                    s.rollbackTransaction(tx);
                }
                final long stored = driver.read((st, trx) -> st.load(arm.entity(), COUNTER, trx).getBalance());
                assertEquals(1L, stored, "the reader's increment survives the later aborted foreign stage on "
                        + arm);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static void await(final CountDownLatch latch) throws Exception {
        assertTrue(latch.await(TIMEOUT_S, TimeUnit.SECONDS), "the schedule stalled");
    }
}
