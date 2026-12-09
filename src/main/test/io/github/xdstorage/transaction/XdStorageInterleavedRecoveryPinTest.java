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

package io.github.xdstorage.transaction;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.loadsuite.LsAccount;
import io.github.xdstorage.loadsuite.LsArm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин TXJOURNAL (docs/tasks/2.3.0/19): перемешанные транзакции в одном журнале —
 * recovery классифицирует по txId независимо от перемешивания. Два потока коммитят
 * вперемешку; каждый вход несёт свой tx id; после reopen обе транзакции на месте.
 */
@DisplayName("TXJOURNAL: the interleaved transactions recover per-tx")
public class XdStorageInterleavedRecoveryPinTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("две транзакции вперемешку — обе на месте после reopen")
    public void interleavedTransactionsRecoverPerTx() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("txj-interleave",
                db.toString(), XdStorageConfig.builder().build());
        final CountDownLatch startLatch = new CountDownLatch(2);
        final CountDownLatch done = new CountDownLatch(2);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int worker = 0; worker < 2; ++worker) {
                final String id = "acc-" + worker;
                pool.submit(() -> {
                    startLatch.countDown();
                    try {
                        startLatch.await(30, TimeUnit.SECONDS);
                        final io.github.xdstorage.transaction.IXdStorageTransaction tx =
                        storage.beginTransaction(60_000L);
                        try {
                            storage.save(LsArm.CLASS_HASH.newAccount(id, "b", 7L), tx);
                            storage.commitTransaction(tx);
                        } catch (final Exception failure) {
                            storage.rollbackTransaction(tx);
                            throw failure;
                        }
                    } catch (final Throwable workerFailure) {
                        // the worker failure fails the pin via the done-latch timeout
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertTrue(done.await(60, TimeUnit.SECONDS), "the workers finished");
        } finally {
            pool.shutdownNow();
        }
        storage.shutdown();

        // THE INTERLEAVED JOURNAL: both transactions committed (the engine's own system
        // transactions join the journal too — the count >= 2)
        final XdStorageTxJournalV2.Snapshot snapshot = XdStorageTxJournalV2.readStates(
                XdStorageTxJournalV2.journalFile(db.toString()));
        assertTrue(snapshot.committedTransactionIds.size() >= 2,
                "both interleaved transactions classified COMMITTED: " + snapshot.committedTransactionIds.size());

        // the reopen: both records delivered
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("txj-interleave-re",
                db.toString(), XdStorageConfig.builder().build());
        try {
            final io.github.xdstorage.transaction.IXdStorageTransaction tx =
                    reopened.beginTransaction(60_000L);
            try {
                final LsAccount first = LsArm.CLASS_HASH.newAccount("acc-0", "b", 0L);
                reopened.load(first, tx);
                assertEquals(7L, first.getBalance());
                final LsAccount second = LsArm.CLASS_HASH.newAccount("acc-1", "b", 0L);
                reopened.load(second, tx);
                assertEquals(7L, second.getBalance());
                reopened.rollbackTransaction(tx);
            } catch (final Exception readFailure) {
                reopened.rollbackTransaction(tx);
                throw readFailure;
            }
        } finally {
            reopened.shutdown();
        }
    }
}
