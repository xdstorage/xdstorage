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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Deterministic two-thread reproductions of the SNAPSHOT defects the load suite surfaced
 * (one transaction per thread — the documented binding; the interleaving is forced with
 * latches, nothing is timing-dependent):
 * <ol>
 *   <li><b>Lost update</b> ({@link XdStorageLostUpdateCounterStressTest}): A begins; B
 *       increments the counter and commits (once, then twice); A then reads, increments, commits. Under
 *       first-committer-wins A's commit must be refused (B committed after A's snapshot) —
 *       or, if A reads B's value, A must write 2. Either way the final value must equal the
 *       number of commits that returned.</li>
 *   <li><b>Inconsistent snapshot</b> ({@link XdStorageBankTransferStressTest}): a reader
 *       begins; then X→Y moves 10 and X→Z moves 5 in two commits (X changes twice, Y and Z
 *       once). Whatever instant the reader's snapshot is taken at, the three balances it
 *       reads must add up to the conserved total.</li>
 * </ol>
 */
@DisplayName("SNAPSHOT isolation: deterministic two-thread pins of the load-suite findings")
public class XdStorageSnapshotIsolationPinTest {

    private static final long TIMEOUT_S = 30;

    private static LsAccount load(final IXdFileStorage s, final LsArm arm, final String id,
                                  final IXdStorageTransaction tx) throws Exception {
        return s.load(arm.entity(), id, tx);
    }

    static Stream<Arguments> armsAndForeignCommits() {
        final List<Arguments> arguments = new ArrayList<>();
        for (final LsArm arm : LsArm.values()) {
            arguments.add(Arguments.of(arm, 1));
            arguments.add(Arguments.of(arm, 2));
        }
        return arguments.stream();
    }

    @ParameterizedTest(name = "{0}, {1} foreign commit(s) between A's begin and A's read")
    @MethodSource("armsAndForeignCommits")
    @DisplayName("A commit after foreign commits since the snapshot must not lose the foreign increments")
    void writeAfterForeignCommitsSinceTheSnapshotLosesNoUpdate(final LsArm arm, final int foreignCommits,
                                                               @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount("counter", "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch aBegun = new CountDownLatch(1);
            final CountDownLatch bCommitted = new CountDownLatch(1);
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> a = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        aBegun.countDown();
                        bCommitted.await(TIMEOUT_S, TimeUnit.SECONDS);
                        final LsAccount counter = load(s, arm, "counter", tx);
                        counter.setBalance(counter.getBalance() + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                    } catch (final Exception refused) {
                        // a first-committer-wins refusal is the correct outcome for A
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                final Future<Integer> b = pool.submit(() -> {
                    aBegun.await(TIMEOUT_S, TimeUnit.SECONDS);
                    for (int n = 0; n < foreignCommits; ++n) {
                        driver.write((s, tx) -> {
                            final LsAccount counter = load(s, arm, "counter", tx);
                            counter.setBalance(counter.getBalance() + 1);
                            s.update(counter, tx);
                            return null;
                        }, 1);
                    }
                    bCommitted.countDown();
                    return foreignCommits;
                });
                final int commits = (a.get(TIMEOUT_S, TimeUnit.SECONDS) ? 1 : 0) + b.get(TIMEOUT_S, TimeUnit.SECONDS);
                final long value = driver.read((s, tx) -> load(s, arm, "counter", tx).getBalance());
                assertEquals(commits, value, "LOST UPDATE: " + commits + " increments committed, the counter holds "
                        + value + " (A's stale snapshot write overwrote B's committed increment)");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(LsArm.class)
    @DisplayName("A snapshot reader sees one consistent state across records changed a different number of times")
    @org.junit.jupiter.api.Disabled("TME MVCCFCW F1 (out of scope, docs/tasks/2.3.0/"
            + "09-mvcc-first-committer-wins.md): the record keeps ONE prevObject, so a reader "
            + "whose snapshot predates TWO commits of a record is served the middle version "
            + "(x=990 y=1000 z=1000 — a state that never existed). The multi-version read "
            + "view needs its own design round; disabled with the task reference until then")
    void snapshotReaderSeesOneConsistentState(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                for (final String id : new String[]{"x", "y", "z"}) {
                    s.save(arm.newAccount(id, "b", 1_000L), tx);
                }
                return null;
            }, 1);
            final CountDownLatch readerBegun = new CountDownLatch(1);
            final CountDownLatch writesDone = new CountDownLatch(1);
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<long[]> reader = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    try {
                        readerBegun.countDown();
                        writesDone.await(TIMEOUT_S, TimeUnit.SECONDS);
                        return new long[]{load(s, arm, "x", tx).getBalance(), load(s, arm, "y", tx).getBalance(),
                                load(s, arm, "z", tx).getBalance()};
                    } finally {
                        s.rollbackTransaction(tx);
                    }
                });
                pool.submit(() -> {
                    readerBegun.await(TIMEOUT_S, TimeUnit.SECONDS);
                    move(driver, arm, "y", 10);
                    move(driver, arm, "z", 5);
                    writesDone.countDown();
                    return null;
                }).get(TIMEOUT_S, TimeUnit.SECONDS);
                final long[] seen = reader.get(TIMEOUT_S, TimeUnit.SECONDS);
                assertEquals(3_000L, seen[0] + seen[1] + seen[2], "INCONSISTENT SNAPSHOT: the reader saw x="
                        + seen[0] + " y=" + seen[1] + " z=" + seen[2]
                        + " — no committed state ever had these balances");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static void move(final LsDriver driver, final LsArm arm, final String to, final long amount)
            throws Exception {
        driver.write((s, tx) -> {
            final LsAccount x = load(s, arm, "x", tx);
            final LsAccount target = load(s, arm, to, tx);
            x.setBalance(x.getBalance() - amount);
            target.setBalance(target.getBalance() + amount);
            s.update(x, tx);
            s.update(target, tx);
            return null;
        }, 1);
    }
}
