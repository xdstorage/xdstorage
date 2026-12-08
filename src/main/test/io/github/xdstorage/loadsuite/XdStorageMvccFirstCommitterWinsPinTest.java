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
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.io.TempDir;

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
 * TME MVCCFCW (docs/tasks/2.3.0/09-mvcc-first-committer-wins.md): the F2 pin family.
 * A SNAPSHOT loser whose read is served the PREVIOUS committed version (its snapshot is
 * older than the winner's commit) must lose its write loudly, whatever way it obtained
 * the record and whether the write is an update or a delete. The refusal is legitimate
 * only as one of the two contract texts (the stage gate or the commit-time conflict) —
 * a latch timeout, an NPE or a fixture error is a pin failure, not a pass.
 */
@DisplayName("MVCCFCW F2: first-committer-wins holds through every read way, update and delete")
public class XdStorageMvccFirstCommitterWinsPinTest {

    private static final String COUNTER = "counter";
    private static final int TIMEOUT_S = 30;

    /** How the loser's transaction obtains the counter. */
    enum Way {
        BY_ID, SCAN, BY_REFERENCE, SEARCH, PREDICATE
    }

    /** What the loser writes. */
    enum WriteForm {
        UPDATE, DELETE
    }

    static Stream<Arguments> armsWaysForms() {
        return Stream.of(LsArm.values()).flatMap(arm -> Stream.of(Way.values()).flatMap(way ->
                Stream.of(WriteForm.UPDATE, WriteForm.DELETE).map(form -> Arguments.of(arm, way, form))));
    }

    /** The counter as the transaction gets it the given way — never null on a healthy fixture. */
    private static LsAccount counterBy(final IXdFileStorage s, final LsArm arm, final IXdStorageTransaction tx,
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
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.EQUALS, "c"), null), tx);
                for (final LsAccount account : found) {
                    if (COUNTER.equals(account.getId())) {
                        return account;
                    }
                }
                return null;
            }
        }
    }

    /** The refusal is legitimate only as one of the two contract texts. */
    private static void assertContractRefusal(final String outcome) {
        final boolean stageGate = outcome.contains("can not be updated by transaction")
                || outcome.contains("can not be deleted by transaction");
        final boolean commitGate = outcome.contains("COMMIT-TIME CONFLICT (first-committer-wins)");
        assertTrue(stageGate || commitGate,
                "the loser must be refused by the stage gate or the commit-time conflict, got: " + outcome);
    }

    @ParameterizedTest(name = "F2: {1} + {2} on {0}")
    @MethodSource("armsWaysForms")
    @DisplayName("a snapshot loser served the previous version loses its update or delete")
    public void loserServedPreviousVersionLosesWrite(final LsArm arm, final Way way, final WriteForm form,
                                                     @TempDir final Path dir) throws Exception {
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
                        final LsAccount counter = counterBy(s, arm, tx, way);
                        if (counter == null) {
                            outcome.set("the fixture did not find the counter");
                            return false;
                        }
                        counter.setBalance(counter.getBalance() + 1);
                        if (form == WriteForm.DELETE) {
                            s.delete(counter, tx);
                        } else {
                            s.update(counter, tx);
                        }
                        s.commitTransaction(tx);
                        committed = true;
                        outcome.set("ACCEPTED on the value " + counter.getBalance() + " (" + form + ")");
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
                final int commits = 1 + (loserCommitted ? 1 : 0);
                final long stored = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                if (loserCommitted) {
                    assertEquals(1, commits, "LOST UPDATE (the loser's write accepted) on " + way + " + "
                            + form + " on " + arm + " — " + outcome.get());
                } else {
                    assertContractRefusal(outcome.get());
                }
                assertEquals(1, stored, "the counter must hold exactly the winner's increment on " + way
                        + " + " + form + " on " + arm);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static void await(final CountDownLatch latch) throws Exception {
        assertTrue(latch.await(TIMEOUT_S, TimeUnit.SECONDS), "the schedule stalled");
    }
}
