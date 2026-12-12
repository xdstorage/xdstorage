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
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * APPASKS A-6 (docs/tasks/2.3.0/12): the bulk-save throughput measurement — the
 * deferred-index decision numbers. Probe-mode plain-Java main (the design-point
 * protocol: the single run per arm, the same instrument across the arms, one box).
 *
 * <p>The arms, N = 500 records in ONE transaction each:</p>
 * <ul>
 *   <li><b>W_with</b> — the twin entity WITH the declared search index: the save walks
 *       the full write path including the per-record index maintenance (the current
 *       engine shape; the deferred-index ask targets this);</li>
 *   <li><b>W_without</b> — the twin WITHOUT any search index: the data-side floor
 *       (what a deferred-index shape would pay per record);</li>
 *   <li><b>T_rebuild</b> — {@code rebuildSearchIndex} over the indexed twin's records:
 *       the one-shot tree build (what a deferred-index shape would pay once at the
 *       end). The deferred estimate = W_without + T_rebuild.</li>
 * </ul>
 *
 * <p>The decision rule (the mission's): the deferred design round only when
 * W_with / (W_without + T_rebuild) ≥ 2×; otherwise the ask closes as the measured
 * refusal. Run: {@code java io.github.xdstorage.performance.XdStorageBulkIndexMeasure
 * <workdir>} — from the test classpath (target/test-classes + the dependencies).</p>
 */
public class XdStorageBulkIndexMeasure {

    /** The indexed twin. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code"})
    public static class BulkIdxDoc {
        @XdStorageObjectId
        private Long id;
        private String code;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    /** The index-less twin (the same shape, no index annotations). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class BulkPlainDoc {
        @XdStorageObjectId
        private Long id;
        private String code;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    private static final int N = 500;

    public static void main(final String[] args) throws Exception {
        final Path work = Files.createTempDirectory("bulk-measure");
        final int runs = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        System.out.println("A-6 bulk-index measure: N=" + N + " records per tx, runs=" + runs
                + " (the warm run discarded), work=" + work);

        long withBest = Long.MAX_VALUE;
        long withoutBest = Long.MAX_VALUE;
        long rebuildBest = Long.MAX_VALUE;
        long deferredBest = Long.MAX_VALUE;
        for (int run = 0; run <= runs; ++run) {
            // W_with
            final IXdFileStorage withStorage = XdStorageProvider.newOrGetFileStorage("bulk-with-" + run,
                    work.resolve("with-" + run).toString(), XdStorageConfig.builder().build());
            final long w1 = System.nanoTime();
            bulkSave(withStorage, BulkIdxDoc.class, "code_idx");
            final long wWith = System.nanoTime() - w1;
            withStorage.shutdown();

            // W_without
            final IXdFileStorage plainStorage = XdStorageProvider.newOrGetFileStorage("bulk-plain-" + run,
                    work.resolve("plain-" + run).toString(), XdStorageConfig.builder().build());
            final long w2 = System.nanoTime();
            bulkSave(plainStorage, BulkPlainDoc.class, null);
            final long wWithout = System.nanoTime() - w2;
            plainStorage.shutdown();

            // T_rebuild (the indexed twin re-measured: the one-shot tree build over the
            // already-saved records)
            final IXdFileStorage rebuildStorage = XdStorageProvider.newOrGetFileStorage("bulk-reb-" + run,
                    work.resolve("reb-" + run).toString(), XdStorageConfig.builder().build());
            bulkSave(rebuildStorage, BulkIdxDoc.class, "code_idx");
            final long w3 = System.nanoTime();
            rebuildStorage.rebuildSearchIndex(BulkIdxDoc.class, "code_idx");
            final long tRebuild = System.nanoTime() - w3;
            rebuildStorage.shutdown();

            // W_deferred (the LANDED deferred-index mode: the data-only saves + the
            // one-shot batch build inside the same transaction)
            final IXdFileStorage deferredStorage = XdStorageProvider.newOrGetFileStorage("bulk-def-" + run,
                    work.resolve("def-" + run).toString(), XdStorageConfig.builder().build());
            final long w4 = System.nanoTime();
            bulkSaveDeferred(deferredStorage, BulkIdxDoc.class);
            final long wDeferred = System.nanoTime() - w4;
            deferredStorage.shutdown();

            if (run == 0) {
                System.out.println("warm run discarded: with=" + wWith / 1_000_000 + " ms, without="
                        + wWithout / 1_000_000 + " ms, rebuild=" + tRebuild / 1_000_000 + " ms, deferred="
                        + wDeferred / 1_000_000 + " ms");
                continue;
            }
            withBest = Math.min(withBest, wWith);
            withoutBest = Math.min(withoutBest, wWithout);
            rebuildBest = Math.min(rebuildBest, tRebuild);
            deferredBest = Math.min(deferredBest, wDeferred);
        }

        final double withMs = withBest / 1_000_000.0;
        final double withoutMs = withoutBest / 1_000_000.0;
        final double rebuildMs = rebuildBest / 1_000_000.0;
        final double deferredEstimate = withoutMs + rebuildMs;
        System.out.println("BEST of " + runs + " runs:");
        System.out.println("W_with (the per-record index maintenance)    = " + withMs + " ms");
        System.out.println("W_without (the data-side floor)              = " + withoutMs + " ms");
        System.out.println("T_rebuild (the one-shot tree build)          = " + rebuildMs + " ms");
        System.out.println("The deferred estimate = W_without + T_rebuild = " + deferredEstimate + " ms");
        final double deferredMs = deferredBest / 1_000_000.0;
        System.out.println("W_deferred (the LANDED deferred mode)         = " + deferredMs + " ms");
        System.out.println("The LANDED ratio W_with / W_deferred = "
                + String.format("%.2f", withMs / deferredMs) + "x");
    }

    private static void bulkSaveDeferred(final IXdFileStorage storage, final Class<?> cl) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(600_000L);
        try {
            final List<Object> records = new ArrayList<>();
            for (int n = 0; n < N; ++n) {
                final Object doc = cl.getDeclaredConstructor().newInstance();
                final java.lang.reflect.Field idField = findField(cl, "id");
                idField.setAccessible(true);
                idField.set(doc, (long) n);
                final java.lang.reflect.Field codeField = findField(cl, "code");
                codeField.setAccessible(true);
                codeField.set(doc, "c-" + n);
                records.add(doc);
            }
            storage.save(records, tx, true);
            tx.commit();
        } catch (final Exception failure) {
            tx.rollback();
            throw failure;
        }
    }

    private static void bulkSave(final IXdFileStorage storage, final Class<?> cl, final String indexName)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(600_000L);
        try {
            final List<Object> records = new ArrayList<>();
            for (int n = 0; n < N; ++n) {
                final Object doc = cl.getDeclaredConstructor().newInstance();
                final java.lang.reflect.Field idField = findField(cl, "id");
                idField.setAccessible(true);
                idField.set(doc, (long) n);
                final java.lang.reflect.Field codeField = findField(cl, "code");
                codeField.setAccessible(true);
                codeField.set(doc, "c-" + n);
                records.add(doc);
            }
            for (final Object record : records) {
                storage.save(record, tx);
            }
            tx.commit();
        } catch (final Exception failure) {
            tx.rollback();
            throw failure;
        }
    }

    private static java.lang.reflect.Field findField(final Class<?> cl, final String name)
            throws NoSuchFieldException {
        for (Class<?> c = cl; c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (final NoSuchFieldException continueUp) {
                // walk up
            }
        }
        throw new NoSuchFieldException(name);
    }
}
