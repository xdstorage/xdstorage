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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic pins of the MVCC races the load suite could only show under contention
 * (docs/perf/LOADSUITE-FINDINGS.md, F2/F3). One transaction per thread; every interleaving is
 * forced with latches — nothing depends on timing.
 *
 * <p><b>F2, the lost update under SNAPSHOT.</b> The loser must begin INSIDE the winner's
 * transaction — after the winner's begin, before the winner's commit:
 * <pre>
 *   W begins
 *                     L begins          (L.timestart &gt; W.timestart, L's snapshot predates W's commit)
 *   W reads 0, writes 1, commits
 *                     L reads           (the snapshot gate serves the PREVIOUS version: 0)
 *                     L writes 1        (accepted: the read moment postdates W's commit)
 *                     L commits         (accepted: the same comparison)
 * </pre>
 * Both commits return, the counter holds 1. The mirror schedule (L begins BEFORE W) is the
 * one {@link XdStorageSnapshotIsolationPinTest} pins — there the engine refuses L, because
 * the record's version stamp is the winner's START time and L started before it.
 *
 * <p><b>F3, money created under READ_COMMITTED with the B+tree id index.</b> The same
 * begin order, but the loser READS before the winner commits and WRITES after it:
 * <pre>
 *   W begins
 *                     L begins
 *                     L reads a=1000, c=1000
 *   W reads a, b; a-=10, b+=10; commits        (a=990, b=1010)
 *                     L updates a=995, c=1005  (a stale since W's commit — must be refused)
 *                     L commits
 * </pre>
 * The B+tree id index re-reads the record inside {@code update}; under READ_COMMITTED that
 * re-read replaces L's stale read registration with a fresh one (a read moment AFTER W's
 * commit), so the first-committer-wins comparison passes for the stale object L hands in.
 * W's debit of a is overwritten, its credit of b stays: the total grows by 10.
 */
@DisplayName("MVCC races: deterministic pins of the load-suite findings F2/F3")
public class XdStorageMvccRacePinTest {

    private static final long TIMEOUT_S = 30;
    private static final String COUNTER = "counter";

    private static void await(final CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(TIMEOUT_S, TimeUnit.SECONDS), "the schedule stalled");
    }

    /** One read-modify-write increment in the given transaction; the value this transaction read. */
    private static long increment(final IXdFileStorage s, final LsArm arm, final IXdStorageTransaction tx)
            throws Exception {
        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
        final long read = counter.getBalance();
        counter.setBalance(read + 1);
        s.update(counter, tx);
        return read;
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(LsArm.class)
    @DisplayName("F2: a transaction begun inside the winner's transaction must not overwrite the winner's commit")
    void loserBegunInsideTheWinnersTransactionLosesNoUpdate(final LsArm arm, @TempDir final Path dir)
            throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserBegun = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final long[] loserRead = {-1L};
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> winner = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        winnerBegun.countDown();
                        await(loserBegun);
                        increment(s, arm, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                        winnerCommitted.countDown();
                    }
                    return committed;
                });
                final Future<Boolean> loser = pool.submit(() -> {
                    await(winnerBegun);
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        loserBegun.countDown();
                        await(winnerCommitted);
                        loserRead[0] = increment(s, arm, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } catch (final Exception refused) {
                        // a first-committer-wins refusal is the correct outcome for the loser
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                final int commits = 1 + (loser.get(TIMEOUT_S, TimeUnit.SECONDS) ? 1 : 0);
                final long value = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                assertEquals(commits, value, "LOST UPDATE: " + commits + " increments committed, the counter holds "
                        + value + " (the loser began inside the winner's transaction, read " + loserRead[0]
                        + " after the winner's commit returned, and neither update nor commit refused it)");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static void move(final IXdFileStorage s, final LsAccount from, final LsAccount to, final long amount,
                             final IXdStorageTransaction tx) throws Exception {
        from.setBalance(from.getBalance() - amount);
        to.setBalance(to.getBalance() + amount);
        s.update(from, tx);
        s.update(to, tx);
    }

    @Test
    @DisplayName("F3: READ_COMMITTED + B+tree id index — a write of a record read before a foreign commit "
            + "must not create money")
    void staleReadCommittedWriteThroughTheBTreeIdIndexCreatesNoMoney(@TempDir final Path dir) throws Exception {
        final LsArm arm = LsArm.CLASS_BTREE;
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.READ_COMMITTED, true)) {
            driver.write((s, tx) -> {
                for (final String id : new String[]{"a", "b", "c"}) {
                    s.save(arm.newAccount(id, "b0", 1_000L), tx);
                }
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserRead = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> winner = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        winnerBegun.countDown();
                        await(loserRead);
                        move(s, s.load(arm.entity(), "a", tx), s.load(arm.entity(), "b", tx), 10L, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                        winnerCommitted.countDown();
                    }
                    return committed;
                });
                final Future<Boolean> loser = pool.submit(() -> {
                    await(winnerBegun);
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        final LsAccount a = s.load(arm.entity(), "a", tx);
                        final LsAccount c = s.load(arm.entity(), "c", tx);
                        loserRead.countDown();
                        await(winnerCommitted);
                        move(s, a, c, 5L, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } catch (final Exception refused) {
                        // a first-committer-wins refusal is the correct outcome for the loser
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                final boolean loserCommitted = loser.get(TIMEOUT_S, TimeUnit.SECONDS);
                final String expected = "a=" + (loserCommitted ? 985 : 990) + " b=1010 c="
                        + (loserCommitted ? 1005 : 1000) + " total=3000";
                final String actual = driver.read((s, tx) -> {
                    final long a = s.load(arm.entity(), "a", tx).getBalance();
                    final long b = s.load(arm.entity(), "b", tx).getBalance();
                    final long c = s.load(arm.entity(), "c", tx).getBalance();
                    return "a=" + a + " b=" + b + " c=" + c + " total=" + (a + b + c);
                });
                assertEquals(expected, actual, "MONEY CREATED: the winner moved 10 a->b and committed, the loser "
                        + (loserCommitted ? "committed" : "was refused") + " 5 a->c on the balance of a it read "
                        + "BEFORE the winner's commit — the balances are not the replay of the committed transfers");
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
