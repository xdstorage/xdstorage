/*
 * REVIEW PROBES — written by the reviewer of xdstorage/xdstorage#198/#199/#200 on 2026-12-08.
 * They live in the scratch export only (not a part of any PR): three questions put to the
 * engine through the public facade, each with a latch-forced schedule (nothing depends on
 * timing), in the style of the sibling's XdStorageMvccRacePinTest.
 *
 *   1. lostUpdateThroughTheWayOfReading       — F2 through BY_ID / SCAN / BY_REFERENCE / SEARCH:
 *                                               PR #200 re-stamps one read site of eight.
 *   2. anAbortedForeignStageCausesNoFalseConflict — the reader is OLDER than a writer whose
 *                                               stage is rolled back: GUIDE promises no false
 *                                               conflict from staged-but-aborted foreign work.
 *   3. aStaleInstanceTheCallerStillHoldsMustNotBeWritten — F3's twin under READ_COMMITTED: a
 *                                               second read of the class re-arms the stale
 *                                               instance the caller kept.
 */

package io.github.xdstorage.loadsuite;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("REVIEW PROBES (not for merge): what PR #200 and PR #199 leave open")
public class XdStorageReviewProbeTest {

    private static final long TIMEOUT_S = 30;
    private static final String COUNTER = "counter";

    private static void await(final CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(TIMEOUT_S, TimeUnit.SECONDS), "the schedule stalled");
    }

    /** How a transaction obtains the counter. */
    enum Way {
        /** {@code load(entity, id, tx)} — the one read site PR #200 re-stamps. */
        BY_ID,
        /** {@code load(entity, tx)} — every object of the class. */
        SCAN,
        /** {@code load(reference, tx)} — a reference filled in place. */
        BY_REFERENCE,
        /** {@code load(entity, index, query, tx)} — through the search index. */
        SEARCH,
        /** {@code load(entity, predicate, tx)} — the scan by a predicate. */
        PREDICATE
    }

    /** The counter as the transaction gets it the given way — {@code null} when the way finds nothing. */
    private static LsAccount counter(final IXdFileStorage s, final LsArm arm, final IXdStorageTransaction tx,
                                     final Way way) throws Exception {
        switch (way) {
            case BY_ID:
                return s.load(arm.entity(), COUNTER, tx);
            case SCAN: {
                final Collection<? extends LsAccount> all = s.load(arm.entity(), tx);
                for (final LsAccount account : all) {
                    if (COUNTER.equals(account.getId())) {
                        return account;
                    }
                }
                return null;
            }
            case BY_REFERENCE: {
                final LsAccount reference = arm.newAccount(COUNTER, "c", -1L);
                s.load(reference, tx);
                return reference;
            }
            case PREDICATE: {
                @SuppressWarnings("unchecked")
                final Class<LsAccount> entity = (Class<LsAccount>) (Class<?>) arm.entity();
                for (final LsAccount account : s.load(entity, (IXdStoragePredicate<LsAccount>) a -> true, tx)) {
                    if (COUNTER.equals(account.getId())) {
                        return account;
                    }
                }
                return null;
            }
            default: {
                final Collection<? extends LsAccount> found = s.load(arm.entity(), arm.bucketIndex(),
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "c"),
                                null), tx);
                for (final LsAccount account : found) {
                    if (COUNTER.equals(account.getId())) {
                        return account;
                    }
                }
                return null;
            }
        }
    }

    // ------------------------------------------------------------------ 1. F2 through the other read sites

    static Stream<Arguments> ways() {
        return Stream.of(LsArm.values()).flatMap(arm -> Stream.of(Way.values()).map(way -> Arguments.of(arm, way)));
    }

    @ParameterizedTest(name = "F2 through {1} on {0}")
    @MethodSource("ways")
    void lostUpdateThroughTheWayOfReading(final LsArm arm, final Way way, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserBegun = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the loser never ran");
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
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 1);
                        s.update(counter, tx);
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
                        final LsAccount counter = counter(s, arm, tx, way);
                        assertNotNull(counter, way + " did not find the counter");
                        loserRead[0] = counter.getBalance();
                        counter.setBalance(loserRead[0] + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("the loser's update and commit were ACCEPTED on the value " + loserRead[0]);
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused);
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                final int commits = 1 + (loser.get(TIMEOUT_S, TimeUnit.SECONDS) ? 1 : 0);
                final long value = driver.read(
                        (s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                assertEquals(commits, value, "LOST UPDATE through " + way + " on " + arm + ": " + commits
                        + " increments committed, the counter holds " + value + " (" + outcome.get() + ")");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // ------------------------------------------------------------------ 2. the aborted foreign stage

    @ParameterizedTest(name = "{0}")
    @EnumSource(LsArm.class)
    void anAbortedForeignStageCausesNoFalseConflict(final LsArm arm, @TempDir final Path dir) throws Exception {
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
                //   READER begins (the older transaction)
                //                     OWNER begins, reads the counter, stages +5 — and does not commit
                //   READER reads the counter: the committed version (0), the owner's stage invisible
                //                     OWNER rolls back — staged-and-aborted foreign work
                //   READER writes 0 + 1, commits — nothing it did not see was ever committed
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
                        outcome.set("refused: " + refused);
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
                assertTrue(reader.get(TIMEOUT_S, TimeUnit.SECONDS), "FALSE CONFLICT on " + arm + ": the only foreign "
                        + "work on the record was staged and ABORTED, the reader read the committed version — yet "
                        + "its commit did not return: " + outcome.get());
                final long stored = driver.read(
                        (s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                assertEquals(1L, stored);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // ---------------------------------------------------------------  3. F3's twin: the stale instance the caller kept

    /** The second read of the loser's transaction, after the winner's commit. */
    enum Again {
        BY_ID,
        SCAN
    }

    static Stream<Arguments> agains() {
        return Stream.of(LsArm.CLASS_HASH, LsArm.CLASS_BTREE)
                .flatMap(arm -> Stream.of(Again.values()).map(again -> Arguments.of(arm, again)));
    }

    @ParameterizedTest(name = "READ_COMMITTED, a stale instance kept by the caller, after a {1} on {0}")
    @MethodSource("agains")
    void aStaleInstanceTheCallerStillHoldsMustNotBeWritten(final LsArm arm, final Again again, @TempDir final Path dir)
            throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.READ_COMMITTED, true)) {
            driver.write((s, tx) -> {
                for (final String id : new String[] {"a", "b", "c"}) {
                    s.save(arm.newAccount(id, "b0", 1_000L), tx);
                }
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserRead = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the loser never ran");
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                //   WINNER begins
                //                     LOSER begins, reads a=1000 (the instance it keeps) and c=1000
                //   WINNER moves 10 a->b, commits                 a=990 b=1010
                //                     LOSER reads again (by id / the whole class)
                //                     LOSER writes 995 into ITS a, 1005 into c, commits — must be refused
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
                        if (again == Again.BY_ID) {
                            s.load(arm.entity(), "a", tx);
                        } else {
                            s.load(arm.entity(), tx);
                        }
                        a.setBalance(a.getBalance() - 5);
                        c.setBalance(c.getBalance() + 5);
                        s.update(a, tx);
                        s.update(c, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("the loser's stale write was ACCEPTED (its a held " + a.getBalance() + ")");
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused);
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                loser.get(TIMEOUT_S, TimeUnit.SECONDS);
                final String actual = driver.read((s, tx) -> {
                    long total = 0;
                    for (final LsAccount account : s.load(arm.entity(), tx)) {
                        total += account.getBalance();
                    }
                    return "total=" + total;
                });
                assertEquals("total=3000", actual, "MONEY CREATED on " + arm + " after a " + again
                        + " in the loser's transaction: " + outcome.get() + " — the final " + actual);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // ------------------------------------------------- 3b. F2's delete twin

    @ParameterizedTest(name = "{0}")
    @EnumSource(LsArm.class)
    void aStaleReaderMustNotDeleteWhatItDidNotSee(final LsArm arm, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserBegun = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final AtomicReference<String> outcome = new AtomicReference<>("the loser never ran");
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                //   WINNER begins; LOSER begins; WINNER writes 1 and commits;
                //   LOSER reads (served the previous version: 0) and DELETES the counter, commits
                final Future<Boolean> winner = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        winnerBegun.countDown();
                        await(loserBegun);
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 1);
                        s.update(counter, tx);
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
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        final long read = counter.getBalance();
                        s.delete(counter, tx);
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("the loser's DELETE was ACCEPTED on the value " + read);
                    } catch (final Exception refused) {
                        outcome.set("refused: " + refused);
                    } finally {
                        if (!committed) {
                            s.rollbackTransaction(tx);
                        }
                    }
                    return committed;
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS), "the winner's commit must return");
                loser.get(TIMEOUT_S, TimeUnit.SECONDS);
                final LsAccount after = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx));
                assertNotNull(after, "LOST UPDATE, the delete shape on " + arm + ": the winner's committed version "
                        + "was deleted by a reader that had seen the previous one (" + outcome.get() + ")");
                assertEquals(1L, after.getBalance(), "the winner's committed value must stand (" + outcome.get() + ")");
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // ------------------------------------------------------------  4. the sibling's own F2 pin, with the refusal named

    @Test
    @DisplayName("the refusal PR #200 relies on is the commit-time revalidation, not the stage gate")
    void whereTheStaleWriteIsRefused(@TempDir final Path dir) throws Exception {
        final LsArm arm = LsArm.CLASS_HASH;
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, true)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "c", 0L), tx);
                return null;
            }, 1);
            final CountDownLatch winnerBegun = new CountDownLatch(1);
            final CountDownLatch loserBegun = new CountDownLatch(1);
            final CountDownLatch winnerCommitted = new CountDownLatch(1);
            final ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                final Future<Boolean> winner = pool.submit(() -> {
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    boolean committed = false;
                    try {
                        winnerBegun.countDown();
                        await(loserBegun);
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(1);
                        s.update(counter, tx);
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
                final Future<String> loser = pool.submit(() -> {
                    await(winnerBegun);
                    final IXdFileStorage s = driver.storage();
                    final IXdStorageTransaction tx = s.beginTransaction(LsDriver.TX_TIMEOUT_MS);
                    try {
                        loserBegun.countDown();
                        await(winnerCommitted);
                        final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                        counter.setBalance(counter.getBalance() + 1);
                        s.update(counter, tx);
                        s.commitTransaction(tx);
                        return "accepted";
                    } catch (final Exception refused) {
                        s.rollbackTransaction(tx);
                        return refused.getMessage();
                    }
                });
                assertTrue(winner.get(TIMEOUT_S, TimeUnit.SECONDS));
                System.out.println("REVIEW-PROBE the loser's outcome: " + loser.get(TIMEOUT_S, TimeUnit.SECONDS));
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
