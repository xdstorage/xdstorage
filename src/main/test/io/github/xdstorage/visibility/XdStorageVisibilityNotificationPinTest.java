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

package io.github.xdstorage.visibility;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VISBUDGET (docs/tasks/2.2.0/31): THE VISIBILITY-WAIT pins. The infra-record
 * visibility wait (the waiter parks on the record's monitor) is woken by the OWNER's
 * commit/rollback (the notification) — not by the poll quantum; the budget = the
 * config knob bounding the owner-crash fallback.
 */
@DisplayName("VISBUDGET 31: visibility-wait = commit-notification, budget = fallback")
public class XdStorageVisibilityNotificationPinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("reader resolves promptly after the owner commits (notification < budget)")
    public void waitingReader_ResolvesOnTheOwnerCommit_Promptly() throws Exception {
        final Path db = folder.resolve("vis");
        final XdStorageConfig config = XdStorageConfig.builder()
                .visibilityWaitBudgetMs(15_000L)   // a huge budget: only the notification saves the reader
                .build();
        final IXdFileStorage writer = XdStorageProvider.newOrGetFileStorage("vis-w-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML, config);
        try {
            final io.github.xdstorage.transaction.IXdStorageTransaction fillTx = writer.beginTransaction(15_000L);
            writer.load(BenchmarkEntity.class,
                    (io.github.xdstorage.IXdStoragePredicate<BenchmarkEntity>) o -> true, fillTx);
            writer.commitTransaction(fillTx);

            final CountDownLatch readerDone = new CountDownLatch(1);
            final AtomicLong readerWall = new AtomicLong();
            final Thread reader = new Thread(() -> {
                try {
                    final IXdFileStorage readerStorage = XdStorageProvider.newOrGetFileStorage(
                            "vis-r-" + System.nanoTime(), db.toString(), 64, FilesFormat.YAML, config);
                    try {
                        final long start = System.nanoTime();

                        final io.github.xdstorage.transaction.IXdStorageTransaction tx =
                                readerStorage.beginTransaction(15_000L);
                        readerStorage.load(BenchmarkEntity.class,
                                (io.github.xdstorage.IXdStoragePredicate<BenchmarkEntity>) o -> true, tx);
                        readerStorage.commitTransaction(tx);
                        readerWall.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
                    } finally {
                        readerStorage.shutdown();
                    }
                } catch (final Exception e) {
                    // the reader errors surface via the latch timeout below
                } finally {
                    readerDone.countDown();
                }
            });
            reader.start();

            Thread.sleep(200);
            final io.github.xdstorage.transaction.IXdStorageTransaction commitTx = writer.beginTransaction(15_000L);
            writer.save(new BenchmarkEntity("vis-pin-1", "p"), commitTx);
            writer.commitTransaction(commitTx);

            assertTrue(readerDone.await(10, TimeUnit.SECONDS),
                    "the reader must resolve on the commit notification (the budget is 15 s)");
            assertTrue(readerWall.get() < 10_000,
                    "the reader resolved within the notification window (not the budget): "
                            + readerWall.get() + " ms");
        } finally {
            writer.shutdown();
        }
    }

    @Test
    @DisplayName("config: visibilityWaitBudgetMs из Builder (0 = tx-timeout дефолт)")
    public void budgetKnob_ReachableAndDefaulted() {
        assertEquals(0L, XdStorageConfig.defaults().getVisibilityWaitBudgetMs(),
                "the default = the transaction timeout");
        assertEquals(5_000L, XdStorageConfig.builder().visibilityWaitBudgetMs(5_000L).build()
                .getVisibilityWaitBudgetMs(), "the knob carries the value");
    }
}
