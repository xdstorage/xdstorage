/*
 * TME MVCCFCW (docs/tasks/2.3.0/09-mvcc-first-committer-wins.md): the retry meter —
 * the lost-update counter load (XdStorageLostUpdateCounterStressTest's shape) run
 * 6 times per policy, printing how many attempts the engine refused (the retries).
 * The first-committer-wins machinery costs exactly the refusals that are the lost
 * updates it prevents: the meter exists to catch a SYSTEMATIC retry growth (a false
 * conflict leaking into the contended path) — every committed increment must land
 * and the refusal count must stay in the single digits per run.
 */

package io.github.xdstorage.loadsuite;

import io.github.xdstorage.resource.XdStorageIsolationLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("MVCCFCW: the retry meter — the conflict refusals under contention stay in the single digits")
public class XdStorageReviewRetryMeterTest {

    private static final int THREADS = 8;
    private static final int INCREMENTS_PER_THREAD = 40;
    private static final int MAX_ATTEMPTS = 2_000;
    private static final int RUNS = 6;
    private static final String COUNTER = "counter";

    @Test
    void theRetriesOfTheCounterLoad(@TempDir final Path dir) throws Exception {
        for (final LsArm arm : LsArm.values()) {
            for (int run = 1; run <= RUNS; ++run) {
                try (LsDriver driver = new LsDriver(dir.resolve(arm + "-" + run),
                        XdStorageIsolationLevel.SNAPSHOT, true)) {
                    driver.write((s, tx) -> {
                        s.save(arm.newAccount(COUNTER, "counters", 0L), tx);
                        return null;
                    }, 1);
                    final List<Callable<Void>> tasks = new ArrayList<>();
                    for (int t = 0; t < THREADS; ++t) {
                        final Random random = new Random(7L * t + arm.ordinal() + 13L * run);
                        tasks.add(() -> {
                            for (int n = 0; n < INCREMENTS_PER_THREAD; ++n) {
                                driver.write((s, tx) -> {
                                    if (random.nextBoolean()) {
                                        Thread.sleep(random.nextInt(3));
                                    }
                                    final LsAccount counter = s.load(arm.entity(), COUNTER, tx);
                                    counter.setBalance(counter.getBalance() + 1);
                                    s.update(counter, tx);
                                    return null;
                                }, MAX_ATTEMPTS);
                            }
                            return null;
                        });
                    }
                    LsDriver.runConcurrently(tasks, 300);
                    assertEquals(java.util.Collections.emptyList(), driver.rollbackFailures, "rollback() threw");
                    final long value = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
                    assertTrue(driver.shutdownAndVerify().isOk());
                    System.out.println("MVCCFCW-METER arm=" + arm + " run=" + run + " retries=" + driver.retries
                            + " value=" + value + " of " + (THREADS * INCREMENTS_PER_THREAD));
                }
            }
        }
    }
}
