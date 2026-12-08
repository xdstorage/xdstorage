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
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Index-vs-data under load: writers keep MOVING records between the keys of a search index
 * (every update changes the indexed {@code bucket}) while readers query the index. Search is
 * READ COMMITTED over concurrent writes (SEARCH-GUIDE), so during the storm the readers only
 * have to succeed; once the writers are quiet, for EVERY key the index answer must be
 * exactly the set of records whose loaded field holds that key, {@code count} must agree, and
 * no record may be lost or doubled — again after a clean reopen (the persisted trees).
 */
@Tag("stress")
@DisplayName("Load: search index equals data after concurrent key moves (all policies)")
public class XdStorageIndexDataConsistencyStressTest {

    private static final int RECORDS = 48;
    private static final int BUCKETS = 6;
    private static final long INITIAL = 1_000L;
    private static final int WRITERS = 6;
    private static final int MOVES_PER_WRITER = 50;
    private static final int READERS = 2;
    private static final int MAX_ATTEMPTS = 400;

    static Stream<Arguments> scenarios() {
        final List<Arguments> scenarios = new ArrayList<>();
        for (final LsArm arm : LsArm.values()) {
            scenarios.add(Arguments.of(arm, true));
        }
        scenarios.add(Arguments.of(LsArm.CLASS_HASH, false));
        return scenarios.stream();
    }

    private static String bucket(final int i) {
        return "b" + i;
    }

    private static XdStorageSearchQuery byBucket(final String bucket) {
        return new XdStorageSearchQuery(
                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, bucket), null);
    }

    private static TreeSet<String> ids(final Collection<? extends LsAccount> accounts) {
        final TreeSet<String> ids = new TreeSet<>();
        for (final LsAccount account : accounts) {
            if (!ids.add(account.getId())) {
                throw new AssertionError("record " + account.getId() + " returned twice");
            }
        }
        return ids;
    }

    /** Index answers vs the loaded data, per key, in one transaction. */
    private static void assertIndexEqualsData(final IXdFileStorage s, final IXdStorageTransaction tx, final LsArm arm,
                                              final String when) throws Exception {
        final Collection<? extends LsAccount> all = s.load(arm.entity(), tx);
        assertEquals(RECORDS, ids(all).size(), when + ": records lost or added");
        long total = 0;
        final Map<String, TreeSet<String>> byData = new TreeMap<>();
        for (int b = 0; b < BUCKETS; ++b) {
            byData.put(bucket(b), new TreeSet<String>());
        }
        for (final LsAccount account : all) {
            total += account.getBalance();
            byData.get(account.getBucket()).add(account.getId());
        }
        assertEquals(RECORDS * INITIAL, total, when + ": a key move changed a balance");
        for (final Map.Entry<String, TreeSet<String>> key : byData.entrySet()) {
            final Collection<? extends LsAccount> found =
                    s.load(arm.entity(), arm.bucketIndex(), byBucket(key.getKey()), tx);
            assertEquals(key.getValue(), ids(found), when + ": the index answer for " + key.getKey()
                    + " differs from the data");
            for (final LsAccount account : found) {
                assertEquals(key.getKey(), account.getBucket(), when + ": the index returned a record of another key");
            }
            assertEquals(key.getValue().size(), s.count(arm.entity(), arm.bucketIndex(), byBucket(key.getKey()), tx),
                    when + ": count != the data for " + key.getKey());
        }
    }

    @ParameterizedTest(name = "{0} journal={1}")
    @MethodSource("scenarios")
    @DisplayName("After concurrent key moves every index key answers exactly its records")
    void indexAnswersEqualTheDataAfterConcurrentMoves(final LsArm arm, final boolean journal,
                                                      @TempDir final Path dir) throws Exception {
        try (LsDriver driver = new LsDriver(dir, XdStorageIsolationLevel.SNAPSHOT, journal)) {
            driver.write((s, tx) -> {
                for (int i = 0; i < RECORDS; ++i) {
                    s.save(arm.newAccount(String.format("rec-%02d", i), bucket(i % BUCKETS), INITIAL), tx);
                }
                return null;
            }, 1);

            final AtomicBoolean writing = new AtomicBoolean(true);
            final AtomicInteger writersLeft = new AtomicInteger(WRITERS);
            final AtomicInteger searches = new AtomicInteger();
            final List<Callable<Void>> tasks = new ArrayList<>();
            for (int w = 0; w < WRITERS; ++w) {
                final Random random = new Random(17L * w + arm.ordinal());
                tasks.add(() -> {
                    try {
                        for (int n = 0; n < MOVES_PER_WRITER; ++n) {
                            final String id = String.format("rec-%02d", random.nextInt(RECORDS));
                            final int shift = 1 + random.nextInt(BUCKETS - 1);
                            driver.write((s, tx) -> {
                                final LsAccount account = s.load(arm.entity(), id, tx);
                                final int current = Integer.parseInt(account.getBucket().substring(1));
                                account.setBucket(bucket((current + shift) % BUCKETS));
                                s.update(account, tx);
                                return null;
                            }, MAX_ATTEMPTS);
                        }
                        return null;
                    } finally {
                        if (writersLeft.decrementAndGet() == 0) {
                            writing.set(false);
                        }
                    }
                });
            }
            for (int r = 0; r < READERS; ++r) {
                final Random random = new Random(101L * r);
                tasks.add(() -> {
                    while (writing.get()) {
                        final String key = bucket(random.nextInt(BUCKETS));
                        driver.read((s, tx) -> {
                            s.load(arm.entity(), arm.bucketIndex(), byBucket(key), tx);
                            return s.count(arm.entity(), arm.bucketIndex(), byBucket(key), tx);
                        });
                        searches.incrementAndGet();
                    }
                    return null;
                });
            }
            LsDriver.runConcurrently(tasks, 300);

            assertTrue(searches.get() > 0, "the readers never completed a search");
            assertEquals(Collections.emptyList(), driver.rollbackFailures, "rollback() threw");
            driver.read((s, tx) -> {
                assertIndexEqualsData(s, tx, arm, "after the storm");
                return null;
            });
            driver.reopen();
            driver.read((s, tx) -> {
                assertIndexEqualsData(s, tx, arm, "after the reopen");
                return null;
            });
            final XdStorageVerifyReport report = driver.shutdownAndVerify();
            assertTrue(report.isOk(), report.toString());
        }
    }
}
