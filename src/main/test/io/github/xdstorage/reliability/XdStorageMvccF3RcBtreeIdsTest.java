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

package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.index.XdStorageIndexType;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.XdStoragePolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 39 MVCC-F3 (docs/tasks/2.3.0/39): the REPORTED shape — in READ_COMMITTED with a
 * B+tree id-index the generated ids surface as duplicates (the claimed cause = one
 * unused resource.read line). THE BEST-EFFORT INDEPENDENT REPRO: concurrent saves
 * under RC on a B+tree-id-index class must yield all-unique ids and the exact count.
 * The outcome decides the triage: the duplicates materialize (the fix) or the
 * invariant holds on main (the refutation — the pointer was against the divergent
 * clone's state).
 */
@DisplayName("39 MVCC-F3: concurrent RC saves on a B+tree id-index keep ids unique")
public class XdStorageMvccF3RcBtreeIdsTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 8)
    public static class RcDoc {
        @XdStorageObjectId
        private Long id;
        private String payload;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getPayload() { return payload; }
        public void setPayload(final String payload) { this.payload = payload; }
    }

    @TempDir
    Path temp;

    @Test
    @DisplayName("10 параллельных писателей × 20 записей под READ_COMMITTED: все id уникальны, счёт точен")
    public void concurrentRcSavesKeepIdsUnique() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("f3-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder()
                .isolationLevel(XdStorageIsolationLevel.READ_COMMITTED)
                .build());
        final int writers = 10;
        final int perWriter = 20;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger conflicts = new AtomicInteger();
        final java.util.Map<String, String> hardFailures =
                java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>());
        final Set<Long> allIds = java.util.Collections.synchronizedSet(new HashSet<>());
        final Thread[] threads = new Thread[writers];
        for (int w = 0; w < writers; ++w) {
            final int wid = w;
            threads[w] = new Thread(() -> {
                try {
                    start.await(30, java.util.concurrent.TimeUnit.SECONDS);
                    for (int n = 0; n < perWriter; ++n) {
                        // THE CONTRACT UNDER THE TRUE CONCURRENCY: the first-committer-
                        // wins refuses the losing commit (the designed conflict — the
                        // CI catch 2026-12-15); the remedy = the fresh-transaction retry.
                        boolean landed = false;
                        for (int attempt = 1; attempt <= 12 && !landed; ++attempt) {
                            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                            try {
                                final RcDoc doc = new RcDoc();
                                doc.setPayload("w" + wid + "-" + n);
                                storage.save(doc, tx);
                                storage.commitTransaction(tx);
                                allIds.add(doc.getId());
                                landed = true;
                            } catch (final Exception writeFailure) {
                                try {
                                    storage.rollbackTransaction(tx);
                                } catch (final Exception ignored) {
                                }
                                final String message = String.valueOf(writeFailure.getMessage());
                                final String low = message.toLowerCase(java.util.Locale.ROOT);
                                // THE TIMING FAMILIES = retryable: the commit-time
                                // first-committer-wins conflicts AND the lock timeouts
                                // (the slow-runner shape — the CI caught the first
                                // version's zero-failure assumption 2026-12-15).
                                final boolean timingFamily = low.contains("concurrent modification")
                                        || low.contains("timeout")
                                        || low.contains("cannot be locked")
                                        || low.contains("can not be updated by transaction")
                                        || low.contains("can not be locked by transaction");
                                if (attempt == 12 || !timingFamily) {
                                    hardFailures.put("w" + wid + "-" + n,
                                            message + " (attempt " + attempt + ")");
                                } else {
                                    conflicts.incrementAndGet();
                                    try {
                                        Thread.sleep(50L * attempt);
                                    } catch (final InterruptedException interrupted) {
                                        Thread.currentThread().interrupt();
                                    }
                                }
                            }
                        }
                    }
                } catch (final Exception outer) {
                    hardFailures.put("w" + wid + "-outer", String.valueOf(outer));
                }
            });
            threads[w].start();
        }
        start.countDown();
        for (final Thread t : threads) {
            t.join(180_000);
        }
        // THE DESIGNED CONFLICTS = fine (the retry covered them); the HARD failures
        // (anything the retries could not land) = the failure WITH the messages.
        assertTrue(hardFailures.isEmpty(),
                "the hard write failures: " + hardFailures);
        assertTrue(conflicts.get() >= 0, "the conflicts counted: " + conflicts.get());
        assertEquals(writers * perWriter, allIds.size(),
                "ALL generated ids unique (the duplicate-id claim refuted on main)");
        final IXdStorageTransaction check = storage.beginTransaction(60_000L);
        try {
            assertEquals(writers * perWriter, storage.load(RcDoc.class, check).size(),
                    "the stored record count exact");
            storage.rollbackTransaction(check);
        } catch (final Exception checkFailure) {
            storage.rollbackTransaction(check);
            throw checkFailure;
        }
        storage.shutdown();
    }
}
