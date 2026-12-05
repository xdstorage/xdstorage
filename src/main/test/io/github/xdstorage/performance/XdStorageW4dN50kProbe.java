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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * W-4d MEMORY step 4 (docs/tasks/2.2.0/05): the N50K before/after instrument — the
 * honest numbers that decide the {@code cacheRecordsCap} default.
 *
 * <p>ONE JVM PER ARM (the heap is cumulative): {@code args = <N> <cap> <outDir>}.</p>
 *
 * <p>The measured phases per run:</p>
 * <ul>
 *   <li><b>heap-after-fill</b> — the at-rest heap delta after the fill + the GC quiesce:
 *       cap=0 expects the heap ≈ DB ceiling (~1.4–2 KB/object → 50k ≈ 70–100 MB);
 *       cap=K expects the bounded at-rest cache;</li>
 *   <li><b>scan waves</b> — five full predicate scans, each timed: cap=0 stays in-cache;
 *       cap=K's first scan after the write-driven eviction pays the disk-anchored
 *       reload (the base re-parse), later scans run in-memory again;</li>
 *   <li><b>the update wave</b> — 200 touch-updates on the random records (the reloads
 *       per missed record);</li>
 *   <li><b>heap-after-scans</b> — the at-rest heap after the scan-heavy phase (the
 *       reload refills past the cap — the honest limitation surfaced here).</li>
 * </ul>
 */
public final class XdStorageW4dN50kProbe {

    private static final long TX_TIMEOUT = 60_000L;
    private static final int FILL_BATCH = 200;

    private XdStorageW4dN50kProbe() {
    }

    private static void gcQuiesce() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(200);
        }
    }

    private static long usedHeap() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    public static void main(final String[] args) throws Exception {
        final int n = Integer.parseInt(args[0]);
        final int cap = Integer.parseInt(args[1]);
        final Path outDir = Paths.get(args.length > 2 ? args[2] : "target/w4d-n50k");

        System.out.println("[W4D] arm: N=" + n + " cap=" + cap);
        final Path dir = Paths.get("target", "w4d-n50k-" + cap + "-" + System.nanoTime());
        Files.createDirectories(outDir);

        final XdStorageConfig config = cap > 0
                ? new XdStorageConfig.Builder().cacheRecordsCap(cap).build()
                : new XdStorageConfig.Builder().build();
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("w4d-n50k-" + System.nanoTime(),
                dir.toString(), 128, io.github.xdstorage.serialization.FilesFormat.YAML, config);

        // ---- the fill: 50k records, batched ----
        final long fillStart = System.nanoTime();
        int filled = 0;
        IXdStorageTransaction tx = storage.beginTransaction(TX_TIMEOUT);
        try {
            for (int i = 1; i <= n; i++) {
                final BinFeasEntity e = new BinFeasEntity("e" + i, i);
                e.setName("payload-" + i);
                storage.save(e, tx);
                filled++;
                if (filled % FILL_BATCH == 0) {
                    storage.commitTransaction(tx);
                    tx = storage.beginTransaction(TX_TIMEOUT);
                }
            }
            storage.commitTransaction(tx);
        } catch (final Exception fillFailure) {
            try { storage.rollbackTransaction(tx); } catch (final Exception ignored) { }
            throw fillFailure;
        }
        final long fillMs = (System.nanoTime() - fillStart) / 1_000_000L;

        // ---- the heap after the fill (the at-rest cache) ----
        gcQuiesce();
        final long heapAfterFill = usedHeap();

        // ---- the scan waves: five full predicate scans, each timed ----
        final long[] scanMs = new long[5];
        for (int w = 0; w < scanMs.length; w++) {
            final IXdStorageTransaction stx = storage.beginTransaction(TX_TIMEOUT);
            final long start = System.nanoTime();
            final int size = storage.load(BinFeasEntity.class, (IXdStoragePredicate<BinFeasEntity>) o -> true, stx)
                    .size();
            scanMs[w] = (System.nanoTime() - start) / 1_000_000L;
            storage.commitTransaction(stx);
            if (size != n) {
                System.out.println("[W4D] WARN scan wave " + w + " returned " + size + " of " + n);
            }
        }

        // ---- the heap after the scan-heavy phase (the reload refill honesty) ----
        gcQuiesce();
        final long heapAfterScans = usedHeap();

        // ---- the update wave: 200 touch-updates on the random records ----
        final java.util.Random rnd = new java.util.Random(41L);
        final long updStart = System.nanoTime();
        int updates = 0;
        for (int i = 0; i < 200; i++) {
            final String key = "e" + (1 + rnd.nextInt(n));
            final IXdStorageTransaction utx = storage.beginTransaction(TX_TIMEOUT);
            try {
                final BinFeasEntity e = storage.load(BinFeasEntity.class, key, utx);
                e.setName(e.getName() + ".");
                storage.update(e, utx);
                storage.commitTransaction(utx);
                updates++;
            } catch (final Exception missed) {
                storage.rollbackTransaction(utx);
            }
        }
        final long updMs = (System.nanoTime() - updStart) / 1_000_000L;

        storage.shutdown();

        System.out.println("[W4D] RESULT n=" + n + " cap=" + cap
                + " filled=" + filled
                + " fillMs=" + fillMs
                + " heapAfterFillMB=" + heapAfterFill / (1024 * 1024)
                + " heapAfterScansMB=" + heapAfterScans / (1024 * 1024)
                + " scanMs=" + java.util.Arrays.toString(scanMs)
                + " updates=" + updates + " updMs=" + updMs);
        System.out.println("[W4D] DONE");
    }
}
