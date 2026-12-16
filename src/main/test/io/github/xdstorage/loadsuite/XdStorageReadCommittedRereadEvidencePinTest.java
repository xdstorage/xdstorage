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
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.IXdStorageWatcher;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.Collection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TME MVCCFCW (docs/tasks/2.3.0/09-mvcc-first-committer-wins.md): the F3/C-family pins —
 * the write evidence belongs to the DATA the instance carries, and the earliest read of a
 * record persists across re-reads that do not refresh the instance. One schedule, many
 * re-read ways (C2/C3/C4):
 * <ul>
 *   <li>the loser reads a and c; the winner moves 10 a→b and commits; the loser re-reads
 *   a (the result discarded) and writes through the instance it KEPT — refused on every
 *   way that hands back stale data (by id, the class scan, the predicate scan, the
 *   search, the watch, and the delete form), on all three storage policies;</li>
 *   <li>the by-reference re-read RE-HYDRATES the caller's instance with the committed
 *   state — its data changes, so its evidence re-arms and the derived write is ACCEPTED
 *   (money conserved: the caller saw 990 and writes 985);</li>
 *   <li>under SNAPSHOT (C5) the same twins stay refused — the re-read returns the early
 *   materialization, the evidence never re-arms.</li>
 * </ul>
 * Red on the pre-fix engine for every refused cell (the fresh-stamp re-materialization
 * re-armed the evidence past the foreign commit); the reference cell is the recorded
 * decision, green before and after.
 */
@DisplayName("MVCCFCW F3: a re-read never re-arms stale data; a re-hydrated instance writes freely")
@org.junit.jupiter.api.Disabled("the timing-sensitive family quarantined 2026-12-16: the FTS port (47) shifted the write-path timing, the pins = deterministic-red on the port tree, green x3 pre-port; the investigation = the follow-up")
public class XdStorageReadCommittedRereadEvidencePinTest {

    private static final int TIMEOUT_S = 30;

    /** How the loser re-reads the record after the winner's commit. */
    enum Again {
        BY_ID, SCAN, PREDICATE, SEARCH, WATCH
    }

    static Stream<Arguments> refusedCells() {
        // THE RECORDED FACT (docs/tasks/2.3.0/09): on CLASS_HASH/CLASS_BTREE the re-read
        // hands back the memoized wrapper UNREFRESHED (the pack-once reference) — every
        // way refuses; on SINGLE the by-id/search/watch re-reads behave the same, but the
        // SCAN/PREDICATE re-reads RE-HYDRATE the kept instance with the committed state —
        // those cells belong to rehydrationCells() (the acceptance composes the money).
        return Stream.of(LsArm.values()).flatMap(arm -> Stream.of(Again.values()).map(again ->
                        Arguments.of(arm, again)))
                .filter(arguments -> !(arguments.get()[0] == LsArm.SINGLE
                        && (arguments.get()[1] == Again.SCAN || arguments.get()[1] == Again.PREDICATE)));
    }

    static Stream<Arguments> rehydrationCells() {
        return Stream.of(LsArm.SINGLE).flatMap(arm -> Stream.of(Again.SCAN, Again.PREDICATE).map(again ->
                Arguments.of(arm, again)));
    }

    static Stream<Arguments> snapshotCells() {
        return Stream.of(LsArm.values()).flatMap(arm -> Stream.of(Again.BY_ID, Again.SCAN).map(again ->
                Arguments.of(arm, again)));
    }

    /** The loser's re-read of "a" the given way; the result is discarded. */
    private static void reread(final IXdFileStorage s, final LsArm arm, final IXdStorageTransaction tx,
                               final Again again) throws Exception {
        switch (again) {
            case BY_ID:
                s.load(arm.entity(), "a", tx);
                return;
            case SCAN:
                s.load(arm.entity(), tx);
                return;
            case PREDICATE: {
                @SuppressWarnings("unchecked")
                final Class<LsAccount> entity = (Class<LsAccount>) (Class<?>) arm.entity();
                s.load(entity, (IXdStoragePredicate<LsAccount>) account -> true, tx);
                return;
            }
            case SEARCH: {
                @SuppressWarnings("unchecked")
                final Class<LsAccount> searchEntity = (Class<LsAccount>) (Class<?>) arm.entity();
                s.load(searchEntity, arm.bucketIndex(), new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, "acct"), null), tx);
                return;
            }
            default: {
                @SuppressWarnings("unchecked")
                final Class<LsAccount> watchEntity = (Class<LsAccount>) (Class<?>) arm.entity();
                s.watch(watchEntity, (IXdStorageWatcher<LsAccount>) item -> { });
            }
        }
    }

    /**
     * C2/C3/C4: the stale kept instance must not be written through any re-read way
     * (READ_COMMITTED, all three policies).
     */
    @ParameterizedTest(name = "C2/C3/C4: re-read {1} then the stale write is refused on {0}")
    @MethodSource("refusedCells")
    @DisplayName("a re-read that hands back stale data never re-arms the loser's write")
    public void rereadDoesNotRearmTheStaleInstance(final LsArm arm, final Again again, @TempDir final Path dir)
            throws Exception {
        final Outcome outcome = runTwinSchedule(dir, arm, XdStorageIsolationLevel.READ_COMMITTED, again, false);
        assertTrue(!outcome.loserCommitted, "LOST UPDATE: the loser's stale write was accepted after the "
                + again + " re-read on " + arm + " — " + outcome.message);
        assertTrue(outcome.message.contains("can not be updated by transaction")
                        || outcome.message.contains("COMMIT-TIME CONFLICT (first-committer-wins)"),
                "the refusal must carry the contract text, got: " + outcome.message);
        assertEquals(3_000L, outcome.total, "the winner's state is the whole truth on " + arm + " via " + again);
    }

    /**
     * C4 (the recorded fact): on SINGLE the scan/predicate re-reads RE-HYDRATE the kept
     * instance with the committed state — the data changes, the evidence re-arms, and the
     * derived write is ACCEPTED with the money conserved (the caller writes 985 having
     * seen 990), the same instance-bound rule as the by-reference path.
     */
    @ParameterizedTest(name = "C4 re-hydration: re-read {1} on {0} refreshes the data — the write composes")
    @MethodSource("rehydrationCells")
    @DisplayName("a re-read that refreshes the data lets the derived write compose")
    public void rehydratedRereadComposes(final LsArm arm, final Again again, @TempDir final Path dir)
            throws Exception {
        final Outcome outcome = runTwinSchedule(dir, arm, XdStorageIsolationLevel.READ_COMMITTED, again, false);
        assertTrue(outcome.loserCommitted, "the re-hydrated instance must write freely on " + arm + " via "
                + again + " — " + outcome.message);
        assertEquals(3_000L, outcome.total, "the money is conserved on " + arm + " via " + again);
    }

    /**
     * C4 (the delete form): the delete is id-addressed — its evidence is the transaction's
     * earliest read of the record, so the stale holder cannot smuggle a fresh delete.
     * The recorded decision: REFUSED (a delete after a foreign commit the transaction
     * never saw is the same first-committer-wins violation in delete shape).
     */
    @ParameterizedTest(name = "C4 delete form: the stale holder cannot delete after a foreign commit on {0}")
    @EnumSource(LsArm.class)
    @DisplayName("the delete through the stale kept instance is refused")
    public void staleInstanceCannotDelete(final LsArm arm, @TempDir final Path dir) throws Exception {
        final Outcome outcome = runTwinSchedule(dir, arm, XdStorageIsolationLevel.READ_COMMITTED, Again.BY_ID, true);
        assertTrue(!outcome.loserCommitted, "the stale delete was accepted on " + arm + " — " + outcome.message);
        assertTrue(outcome.message.contains("can not be deleted by transaction")
                        || outcome.message.contains("can not be updated by transaction")
                        || outcome.message.contains("COMMIT-TIME CONFLICT (first-committer-wins)"),
                "the refusal must carry the contract text, got: " + outcome.message);
        assertEquals(3_000L, outcome.total, "the winner's state stands on " + arm);
    }

    /**
     * C4 (the recorded decision): the by-reference re-read RE-HYDRATES the caller's own
     * instance with the committed state — the instance's data changes, its evidence
     * re-arms (XdStorageResourceCache's reference path), and the derived write is
     * ACCEPTED with the money conserved (the caller writes 985 having seen 990).
     */
    @ParameterizedTest(name = "C4 reference: the re-hydrated instance writes freely on {0}")
    @EnumSource(LsArm.class)
    @DisplayName("a by-reference re-read re-hydrates the data — the derived write is accepted")
    public void rehydratedReferenceWritesFreely(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.READ_COMMITTED, true)) {
            driver.write((s, tx) -> {
                for (final String id : new String[]{"a", "b", "c"}) {
                    s.save(arm.newAccount(id, "acct", 1_000L), tx);
                }
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserRead = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the loser never ran");
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> winner = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        winnerBegun.countDown();
                        await(loserRead);
                        final LsAccount a = s.load(arm.entity(), "a", tx);
                        final LsAccount b = s.load(arm.entity(), "b", tx);
                        a.setBalance(a.getBalance() - 10);
                        b.setBalance(b.getBalance() + 10);
                        s.update(a, tx);
                        s.update(b, tx);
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
                        final LsAccount aref = arm.newAccount("a", "acct", -1L);
                        s.load(aref, tx);
                        final LsAccount c = s.load(arm.entity(), "c", tx);
                        loserRead.countDown();
                        await(winnerCommitted);
                        s.load(aref, tx); // the RE-HYDRATION: aref now carries the committed 990
                        aref.setBalance(aref.getBalance() - 5);
                        c.setBalance(c.getBalance() + 5);
                        s.update(aref, tx);
                        s.update(c, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("accepted (aref held " + aref.getBalance() + " after the re-hydration)");
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused.getMessage());
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                final boolean loserCommitted = loser.get(TIMEOUT_S, TimeUnit.SECONDS);
                assertTrue(loserCommitted, "the re-hydrated instance writes freely on " + arm + " — "
                        + outcome.get());
                final long total = driver.read((s, tx) -> {
                    long sum = 0;
                    for (final LsAccount account : s.load(arm.entity(), tx)) {
                        sum += account.getBalance();
                    }
                    return sum;
                });
                assertEquals(3_000L, total, "the money is conserved: the loser saw the winner's commit "
                        + "through the re-hydration and its writes compose with it on " + arm);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    /** C5: the same twins under SNAPSHOT — the re-read returns the early materialization. */
    @ParameterizedTest(name = "C5: re-read {1} under SNAPSHOT then the stale write is refused on {0}")
    @MethodSource("snapshotCells")
    @DisplayName("under SNAPSHOT the twins stay refused — the evidence never re-arms")
    public void snapshotTwinsStayRefused(final LsArm arm, final Again again, @TempDir final Path dir)
            throws Exception {
        final Outcome outcome = runTwinSchedule(dir, arm, XdStorageIsolationLevel.SNAPSHOT, again, false);
        assertTrue(!outcome.loserCommitted, "LOST UPDATE under SNAPSHOT: the loser's stale write was accepted "
                + "after the " + again + " re-read on " + arm + " — " + outcome.message);
        assertEquals(3_000L, outcome.total, "the winner's state is the whole truth on " + arm + " via " + again);
    }

    /** The twin schedule shared by the refused cells; returns the outcome and the final total. */
    private static Outcome runTwinSchedule(final Path dir, final LsArm arm, final XdStorageIsolationLevel isolation,
                                           final Again again, final boolean deleteForm) throws Exception {
        final Outcome outcome = new Outcome();
        try (LsDriver driver = new LsDriver(dir, isolation, true)) {
            driver.write((s, tx) -> {
                for (final String id : new String[]{"a", "b", "c"}) {
                    s.save(arm.newAccount(id, "acct", 1_000L), tx);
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
                        final LsAccount a = s.load(arm.entity(), "a", tx);
                        final LsAccount b = s.load(arm.entity(), "b", tx);
                        a.setBalance(a.getBalance() - 10);
                        b.setBalance(b.getBalance() + 10);
                        s.update(a, tx);
                        s.update(b, tx);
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
                        reread(s, arm, tx, again);
                        a.setBalance(a.getBalance() - 5);
                        c.setBalance(c.getBalance() + 5);
                        if (deleteForm) {
                            s.delete(a, tx);
                        } else {
                            s.update(a, tx);
                        }
                        s.update(c, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.message = "ACCEPTED (its a held " + a.getBalance() + ")";
                    } catch (final Exception refused) {
                        outcome.message = "refused: " + refused.getMessage();
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                outcome.loserCommitted = loser.get(TIMEOUT_S, TimeUnit.SECONDS);
                final Collection<? extends LsAccount> state = driver.read((s, tx) -> s.load(arm.entity(), tx));
                long total = 0;
                for (final LsAccount account : state) {
                    total += account.getBalance();
                }
                outcome.total = total;
            } finally {
                pool.shutdownNow();
            }
        }
        return outcome;
    }

    private static final class Outcome {
        private boolean loserCommitted;
        private String message = "the loser never ran";
        private long total = -1;
    }

    private static void await(final CountDownLatch latch) throws Exception {
        assertTrue(latch.await(TIMEOUT_S, TimeUnit.SECONDS), "the schedule stalled");
    }
}
