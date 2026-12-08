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

import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lost-update detector: many threads increment ONE record with read-modify-write
 * transactions (retried on every refusal). Every commit that returned is exactly one
 * increment, so the final value must equal the number of returned commits — not "at least
 * one", not "close to". Half of the attempts pause briefly between begin and the first read,
 * so foreign commits land between a transaction's start and its read (the SNAPSHOT edge where
 * a stale value could pass the write checks).
 */
@Tag("stress")
@DisplayName("Load: lost-update counter with an exact final count (all policies, both isolation levels)")
public class XdStorageLostUpdateCounterStressTest {

    private static final int THREADS = 8;
    private static final int INCREMENTS_PER_THREAD = 40;
    private static final int MAX_ATTEMPTS = 2_000;
    private static final String COUNTER = "counter";

    static Stream<Arguments> scenarios() {
        final List<Arguments> scenarios = new ArrayList<>();
        for (final LsArm arm : LsArm.values()) {
            scenarios.add(Arguments.of(arm, XdStorageIsolationLevel.SNAPSHOT, true));
            scenarios.add(Arguments.of(arm, XdStorageIsolationLevel.READ_COMMITTED, true));
        }
        scenarios.add(Arguments.of(LsArm.CLASS_HASH, XdStorageIsolationLevel.SNAPSHOT, false));
        return scenarios.stream();
    }

    @ParameterizedTest(name = "{0} {1} journal={2}")
    @MethodSource("scenarios")
    @DisplayName("Every returned commit is exactly one increment")
    void everyCommittedIncrementCounts(final LsArm arm, final XdStorageIsolationLevel isolation,
                                       final boolean journal, @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, isolation, journal)) {
            driver.write((s, tx) -> {
                s.save(arm.newAccount(COUNTER, "counters", 0L), tx);
                return null;
            }, 1);

            final AtomicInteger committedIncrements = new AtomicInteger();
            final List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < THREADS; ++t) {
                final Random random = new Random(7L * t + arm.ordinal());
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
                        committedIncrements.incrementAndGet();
                    }
                    return null;
                });
            }
            LsDriver.runConcurrently(tasks, 300);

            assertEquals(Collections.emptyList(), driver.rollbackFailures, "rollback() threw");
            assertEquals(THREADS * INCREMENTS_PER_THREAD, committedIncrements.get());
            final long value = driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance());
            assertEquals(committedIncrements.get(), value,
                    "the counter != the number of committed increments: lost or phantom updates (retries: "
                            + driver.retries + ")");

            driver.reopen();
            assertEquals(value, (long) driver.read((s, tx) -> s.load(arm.entity(), COUNTER, tx).getBalance()),
                    "the counter changed across the reopen");
            final XdStorageVerifyReport report = driver.shutdownAndVerify();
            assertTrue(report.isOk(), report.toString());
        }
    }
}
