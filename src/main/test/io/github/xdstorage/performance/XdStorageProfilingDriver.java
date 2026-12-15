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

package io.github.xdstorage.performance;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.search.RangeOpsEntity;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * PROFILE (docs/tasks/2.2.0/14): the scenario driver for the engine-wide bottleneck
 * ledger. ONE scenario per JVM run; the JFR window attaches via jcmd AFTER the setup
 * (the fill must not pollute the profile — the java-profiler skill's rule 4).
 *
 * <p>Usage: XdStorageProfilingDriver &lt;scenario&gt; &lt;N&gt; &lt;windowSec&gt;
 * The driver fills N entities, prints "READY pid=..." then loops the measured op
 * until the window elapses. The wrapper bash attaches JFR on READY.
 *
 * <p>Scenarios: scan_cold (reopen → full load, per round), point_warm (one open,
 * warm, then by-id lookups), search_equals / search_range / search_paged
 * (RangeOpsEntity/range_idx), write_heavy (single-entity saves), save_delete
 * (indexed save+delete), batch_commit (100/tx), concurrent_writers (10 threads ×
 * update-tx — the ThreadPark/contention evidence for the consistency-core task).
 */
public final class XdStorageProfilingDriver {

    private XdStorageProfilingDriver() {
    }

    public static void main(final String[] args) throws Exception {
        final String scenario = args[0];
        final int n = Integer.parseInt(args[1]);
        final long windowSec = Long.parseLong(args[2]);
        final String root = "./target/profile-" + scenario + "-" + System.nanoTime();

        System.out.println("[DRV] scenario=" + scenario + " N=" + n + " window=" + windowSec + "s root=" + root);
        final long deadline = System.nanoTime() + windowSec * 1_000_000_000L;

        if ("scan_cold".equals(scenario)) {
            runScanCold(n, windowSec, root, deadline);
        } else if ("reopen_warm".equals(scenario)) {
            // SWEET1E5 (docs/tasks/2.3.0/24): THE REOPEN-VS-SIZE TERM — the isolated
            // folder-open time (no load), the fill is N-sized so the median open time
            // answers «how does reopen degrade with the folder size». The loop runs
            // until the window elapses; the RESULT line carries the count + the
            // percentiles of the open times in ms.
            runReopenWarm(n, windowSec, root, deadline);
        } else if ("leak_probe".equals(scenario)) {
            // NODESNAP-followup probe (2026-12-05): the fixed-cycle open/load/close loop
            // measuring the RETAINED heap after GC — the leak-per-cycle attribution.
            // args: leak_probe <n> <windowIgnored> <mode: open|load|loadnocommit> <cycles>
            final String mode = args.length > 3 ? args[3] : "load";
            final int cycles = args.length > 4 ? Integer.parseInt(args[4]) : 300;
            runLeakProbe(n, root, mode, cycles);
        } else if ("point_warm".equals(scenario)) {
            runPointWarm(n, windowSec, root, deadline);
        } else if ("search_equals".equals(scenario) || "search_range".equals(scenario) ||
                "search_paged".equals(scenario)) {
            runSearch(scenario, n, windowSec, root, deadline);
        } else if ("write_heavy".equals(scenario)) {
            runWriteHeavy(n, windowSec, root, deadline);
        } else if ("save_delete".equals(scenario)) {
            runSaveDelete(n, windowSec, root, deadline);
        } else if ("batch_commit".equals(scenario)) {
            runBatch(n, windowSec, root, deadline);
        } else if ("concurrent_writers".equals(scenario)) {
            runConcurrent(n, windowSec, root, deadline);
        } else if ("concurrent_contention".equals(scenario)) {
            // CONTENTIONPROBE (docs/tasks/2.2.0/26): the park-vs-conflict matrix cell.
            // args[3] = the worker thread count (default 10); args[4] = the hot-key share
            // in percent (0 = the uniform key distribution — the concurrent_writers shape;
            // 90 = 90% of the ops land on the FIRST 10% of the records — the B3-family skew)
            final int threads = args.length > 3 ? Integer.parseInt(args[3]) : 10;
            final int hotPercent = args.length > 4 ? Integer.parseInt(args[4]) : 0;
            runContention(n, windowSec, root, deadline, threads, hotPercent);
        } else {
            throw new IllegalArgumentException("unknown scenario " + scenario);
        }
        System.out.println("[DRV] DONE");
    }

    private static long fill(final IXdFileStorage storage, final int n, final boolean search) throws Exception {
        final long t0 = System.nanoTime();
        for (int batch = 0; batch < n; batch += 200) {
            final IXdStorageTransaction tx = storage.beginTransaction();
            for (int i = batch; i < Math.min(batch + 200, n); i++) {
                if (search) {
                    final RangeOpsEntity e = new RangeOpsEntity();
                    e.setId("e" + i);
                    e.setScore((long) i);
                    e.setLabel("entity-" + i);
                    storage.save(e, tx);
                } else {
                    storage.save(new BinFeasEntity("e" + i, i), tx);
                }
            }
            storage.commitTransaction(tx);
        }
        return (System.nanoTime() - t0) / 1_000_000;
    }

    private static void ready() {
        final String pid = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        System.out.println("READY pid=" + pid);
        System.out.flush();
    }

    private static void runLeakProbe(final int n, final String root, final String mode, final int cycles) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        storage.shutdown();
        final long beforeUsed;
        {
            System.gc();
            Thread.sleep(300);
            System.gc();
            beforeUsed = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        }
        long loaded = 0;
        for (int i = 0; i < cycles; i++) {
            storage = XdStorageProvider.newOrGetFileStorage("prof-scan-" + System.nanoTime(), root, 64);
            if (!"open".equals(mode)) {
                final IXdStorageTransaction tx = storage.beginTransaction();
                loaded = storage.load(BinFeasEntity.class, (IXdStoragePredicate<BinFeasEntity>) o -> true, tx)
                        .size();
                if (!"loadnocommit".equals(mode)) {
                    storage.commitTransaction(tx);
                } else {
                    tx.rollback();
                }
            }
            storage.shutdown();
        }
        System.gc();
        Thread.sleep(300);
        System.gc();
        final long afterUsed = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        System.out.println("[DRV] RESULT mode=" + mode + " cycles=" + cycles + " lastLoaded=" + loaded
                + " retainedBeforeMB=" + beforeUsed / 1_000_000 + " retainedAfterMB=" + afterUsed / 1_000_000
                + " leakPerCycleBytes=" + (afterUsed - beforeUsed) / Math.max(1, cycles));
        if (System.getProperty("iotl.hold") != null) {
            System.out.println("HOLDING for the histogram...");
            Thread.sleep(120_000);
        }
    }

    /** SWEET1E5: the isolated reopen cost — open (timed) / close, no load, until the window. */
    private static void runReopenWarm(final int n, final long windowSec, final String root, final long deadline)
            throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        storage.shutdown();
        ready();
        final java.util.List<Long> openMs = new java.util.ArrayList<>();
        int rounds = 0;
        while (System.nanoTime() < deadline) {
            final long t0 = System.nanoTime();
            storage = XdStorageProvider.newOrGetFileStorage("prof-reopen-" + System.nanoTime(), root, 64);
            openMs.add((System.nanoTime() - t0) / 1_000_000L);
            storage.shutdown();
            rounds++;
        }
        final java.util.List<Long> sorted = new java.util.ArrayList<>(openMs);
        java.util.Collections.sort(sorted);
        System.out.println("[DRV] RESULT rounds=" + rounds
                + " p50=" + pct(sorted, 50) + " p90=" + pct(sorted, 90)
                + " p99=" + pct(sorted, 99) + " max=" + sorted.get(sorted.size() - 1) + " ms");
    }

    /** The percentile (1..100) of a SORTED list. */
    private static long pct(final java.util.List<Long> sorted, final int q) {
        if (sorted.isEmpty()) {
            return -1;
        }
        final int idx = Math.min(sorted.size() - 1, (int) Math.round(q / 100.0 * (sorted.size() - 1)));
        return sorted.get(idx);
    }

    private static void runScanCold(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        storage.shutdown(); // the fill's folder lock would block the scan rounds' reopens
        ready();
        int rounds = 0;
        long loaded = 0;
        while (System.nanoTime() < deadline) {
            storage = XdStorageProvider.newOrGetFileStorage("prof-scan-" + System.nanoTime(), root, 64);
            final IXdStorageTransaction tx = storage.beginTransaction();
            loaded = storage.load(BinFeasEntity.class, (IXdStoragePredicate<BinFeasEntity>) o -> true, tx).size();
            storage.commitTransaction(tx);
            storage.shutdown();
            rounds++;
        }
        System.out.println("[DRV] rounds=" + rounds + " lastLoaded=" + loaded);
    }

    private static void runPointWarm(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        final IXdStorageTransaction warmTx = storage.beginTransaction();
        storage.load(BinFeasEntity.class, (IXdStoragePredicate<BinFeasEntity>) o -> true, warmTx);
        storage.commitTransaction(warmTx); // warm everything
        ready();
        final AtomicLong ops = new AtomicLong();
        final IXdStorageTransaction tx = storage.beginTransaction();
        while (System.nanoTime() < deadline) {
            for (int i = 0; i < 1000; i++) {
                final BinFeasEntity e = storage.load(BinFeasEntity.class, "e" + (i % n), tx);
                if (e == null) {
                    throw new AssertionError("lookup missed e" + (i % n));
                }
                ops.incrementAndGet();
            }
        }
        storage.commitTransaction(tx);
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    private static void runSearch(final String scenario, final int n, final long window, final String root, final long
            deadline) throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, true) + " ms");
        // SWEET1E5: THE WARM DISCIPLINE — point_warm warms before READY, runSearch did
        // not, and at N=100k the cold first search (~10-15s: the lazy index state of the
        // fill's journals) consumed the whole 12s window (ops=0). Warm the scenario's
        // own query, print the cold-cost side-by-side: the cold number = the honest
        // open-time cell, the loop = the steady-state wall.
        final long warmT0 = System.nanoTime();
        {
            final IXdStorageTransaction warmTx = storage.beginTransaction();
            final long mid = n / 2;
            for (int w = 0; w < 20; w++) {
                final java.util.Collection<RangeOpsEntity> warm;
                if ("search_equals".equals(scenario)) {
                    warm = storage.load(RangeOpsEntity.class, "range_idx",
                            new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                    IXdStorageCriterionOperator.EQUALS, mid), null), warmTx);
                } else {
                    warm = storage.load(RangeOpsEntity.class, "range_idx",
                            new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                    IXdStorageCriterionOperator.BETWEEN,
                                    new XdStorageRange(mid - 50, mid + 50)), null), warmTx);
                }
                if (warm.isEmpty()) {
                    throw new AssertionError("the warm-up search returned nothing for " + scenario);
                }
            }
            storage.commitTransaction(warmTx);
        }
        System.out.println("[DRV] warm20 " + (System.nanoTime() - warmT0) / 1_000_000 + " ms");
        ready();
        final AtomicLong ops = new AtomicLong();
        final IXdStorageTransaction tx = storage.beginTransaction();
        while (System.nanoTime() < deadline) {
            final long mid = n / 2;
            final java.util.Collection<RangeOpsEntity> result;
            if ("search_equals".equals(scenario)) {
                result = storage.load(RangeOpsEntity.class, "range_idx",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, mid),
                                null), tx);
            } else if ("search_range".equals(scenario)) {
                result = storage.load(RangeOpsEntity.class, "range_idx",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.BETWEEN,
                                new XdStorageRange(mid - 50, mid + 50)), null), tx);
            } else {
                final XdStorageSearchQuery paged = new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.BETWEEN,
                                new XdStorageRange(mid - 50, mid + 50)), null);
                result = storage.load(RangeOpsEntity.class, "range_idx", paged.orderByPrimary(false).limit(10), tx);
            }
            if (result.isEmpty()) {
                throw new AssertionError("the search returned nothing for " + scenario);
            }
            ops.incrementAndGet();
        }
        storage.commitTransaction(tx);
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    private static void runWriteHeavy(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        ready();
        final AtomicLong seq = new AtomicLong(n);
        final AtomicLong ops = new AtomicLong();
        while (System.nanoTime() < deadline) {
            final IXdStorageTransaction tx = storage.beginTransaction();
            final long id = seq.incrementAndGet();
            storage.save(new BinFeasEntity("e" + id, (int) id), tx);
            storage.commitTransaction(tx);
            ops.incrementAndGet();
        }
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    private static void runSaveDelete(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        ready();
        final AtomicLong seq = new AtomicLong(n);
        final AtomicLong ops = new AtomicLong();
        while (System.nanoTime() < deadline) {
            final IXdStorageTransaction tx = storage.beginTransaction();
            final long id = seq.incrementAndGet();
            final BinFeasEntity e = new BinFeasEntity("e" + id, (int) id);
            storage.save(e, tx);
            storage.delete(e, tx);
            storage.commitTransaction(tx);
            ops.incrementAndGet();
        }
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    private static void runBatch(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        ready();
        final AtomicLong seq = new AtomicLong(n);
        final AtomicLong ops = new AtomicLong();
        while (System.nanoTime() < deadline) {
            final IXdStorageTransaction tx = storage.beginTransaction();
            for (int i = 0; i < 100; i++) {
                final long id = seq.incrementAndGet();
                storage.save(new BinFeasEntity("e" + id, (int) id), tx);
            }
            storage.commitTransaction(tx);
            ops.addAndGet(100);
        }
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    private static void runConcurrent(final int n, final long window, final String root, final long deadline) throws
            Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        ready();
        final int threads = 10;
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final AtomicLong ops = new AtomicLong();
        final List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int tFinal = t;
            futures.add(pool.submit(() -> {
                start.await();
                final java.util.concurrent.atomic.AtomicLong conflicts = new AtomicLong();
                while (System.nanoTime() < deadline) {
                    final IXdStorageTransaction tx = storage.beginTransaction();
                    try {
                        final BinFeasEntity e = storage.load(BinFeasEntity.class, "e" + ((tFinal * 7 + ops.get()) % n),
                                tx);
                        e.setName(e.getName() + ".");
                        storage.update(e, tx);
                        storage.commitTransaction(tx);
                        ops.incrementAndGet();
                    } catch (final io.github.xdstorage.exceptions.XdStorageException conflict) {
                        // the designed first-committer-wins refusal (the task-40 stage-time check):
                        // a REAL workload retries — count the conflicts (the task-01 contention
                        // evidence) and back off briefly, exactly like the application would
                        storage.rollbackTransaction(tx);
                        conflicts.incrementAndGet();
                        Thread.sleep(2);
                    }
                }
                System.out.println("[DRV] worker t" + tFinal + " conflicts=" + conflicts.get());
                return null;
            }));
        }
        start.countDown();
        for (final Future<?> f : futures) {
            f.get(200, TimeUnit.SECONDS);
        }
        pool.shutdown();
        storage.shutdown();
        System.out.println("[DRV] ops=" + ops.get());
    }

    /**
     * CONTENTIONPROBE (docs/tasks/2.2.0/26): the contention matrix cell — the update-tx
     * shape (load → touch → update → commit; the FCW refusals retried with a 2 ms backoff
     * like the application would) at an ARBITRARY worker count and key skew. Every op's
     * wall duration is captured into a fixed-size reservoir; the tail prints the
     * throughput, the conflict counts and the latency percentiles — the JFR ThreadPark
     * evidence comes from the wrapper's recording (the parks fire inside the lock's
     * Condition.await; the monitor events do NOT fire for j.u.c locks — the parks are
     * THE park-side evidence).
     *
     * <p>The key distribution: uniform = the concurrent_writers shape
     * {@code (t*7 + ops) % N}; hot90 = with probability {@code hotPercent/100} the key
     * comes from the FIRST 10% of the ids (the hot set), else uniform — the deterministic
     * B3-family skew without a per-worker RNG disagreement.</p>
     *
     * @param hotPercent 0 = uniform; 90 = the hot-key skew (90% of the ops on 10% of the records)
     */
    private static void runContention(final int n, final long window, final String root, final long deadline,
                                      final int threads, final int hotPercent) throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("prof-fill-" + System.nanoTime(), root, 64);
        System.out.println("[DRV] fill " + fill(storage, n, false) + " ms");
        ready();
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final AtomicLong ops = new AtomicLong();
        // the latency reservoir: a fixed ring — enough for any realistic window (100k ops
        // at p99 precision is the probe's granularity; overflow keeps the LAST 100k)
        final int reservoir = 200_000;
        final long[] latencies = new long[reservoir];
        final java.util.concurrent.atomic.AtomicInteger latencyCount = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicLong totalConflicts = new java.util.concurrent.atomic.AtomicLong();
        final List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int tFinal = t;
            futures.add(pool.submit(() -> {
                start.await();
                final java.util.concurrent.atomic.AtomicLong conflicts = new AtomicLong();
                final java.util.Random skew = new java.util.Random(41L + tFinal);
                while (System.nanoTime() < deadline) {
                    final int seq = (int) (ops.get() % Integer.MAX_VALUE);
                    final String key;
                    if (hotPercent > 0 && skew.nextInt(100) < hotPercent) {
                        key = "e" + (Math.abs(skew.nextInt(n / 10)));   // the hot set: the first 10%
                    } else {
                        key = "e" + ((tFinal * 7 + seq) % n);
                    }
                    final long opStart = System.nanoTime();
                    final IXdStorageTransaction tx = storage.beginTransaction();
                    try {
                        final BinFeasEntity e = storage.load(BinFeasEntity.class, key, tx);
                        e.setName(e.getName() + ".");
                        storage.update(e, tx);
                        storage.commitTransaction(tx);
                        ops.incrementAndGet();
                    } catch (final io.github.xdstorage.exceptions.XdStorageException conflict) {
                        // the designed first-committer-wins refusal: a REAL workload retries —
                        // count it (the conflict-side evidence) and back off briefly
                        storage.rollbackTransaction(tx);
                        conflicts.incrementAndGet();
                        Thread.sleep(2);
                    }
                    final int slot = latencyCount.getAndUpdate(v -> (v + 1) % reservoir);
                    latencies[slot] = System.nanoTime() - opStart;
                }
                totalConflicts.addAndGet(conflicts.get());
                return null;
            }));
        }
        start.countDown();
        for (final Future<?> f : futures) {
            f.get(300, TimeUnit.SECONDS);
        }
        pool.shutdown();
        storage.shutdown();

        final int recorded = Math.min(latencyCount.get(), reservoir);
        final long[] sample = new long[recorded];
        System.arraycopy(latencies, 0, sample, 0, recorded);
        java.util.Arrays.sort(sample);
        final long p99 = sample.length > 0 ? sample[(int) Math.min(sample.length - 1, (long) (sample.length * 0.99))]
                : 0L;
        final long p50 = sample.length > 0 ? sample[sample.length / 2] : 0L;
        System.out.println("[DRV] RESULT threads=" + threads + " hot=" + hotPercent + " ops=" + ops.get()
                + " conflicts=" + totalConflicts.get()
                + " p50=" + (p50 / 1_000_000) + "ms p99=" + (p99 / 1_000_000) + "ms"
                + " window=" + window + "s N=" + n);
    }
}
