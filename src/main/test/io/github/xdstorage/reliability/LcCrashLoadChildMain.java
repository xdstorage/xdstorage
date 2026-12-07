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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * LOADSUITE crash-under-load: the child JVM of {@link XdStorageCrashUnderLoadStressTest}.
 * Opens the storage, creates the accounts on the first round, then transfers money between
 * them from several threads FOREVER — the parent kills the process with SIGKILL in the
 * middle of the commits. After a {@code commitTransaction} RETURNS the worker appends the
 * transfer id to the ledger file (one line, flushed): the ledger is the list of the
 * acknowledged commits, which must all survive the kill.
 *
 * <p>Not a test class (the name carries no {@code Test} suffix). Never shuts the storage
 * down.</p>
 */
public final class LcCrashLoadChildMain {

    /** How many accounts the ledger has. */
    public static final int ACCOUNTS = 16;

    /** The balance every account starts with. */
    public static final long INITIAL_BALANCE = 1000L;

    /** The suffix of the ready marker, written next to the ledger file. */
    public static final String READY_SUFFIX = ".ready";

    private static final int READY_AFTER_COMMITS = 5;
    private static final int MAX_ATTEMPTS = 200;

    private LcCrashLoadChildMain() {
    }

    /** The id of the account number {@code index}: {@code a00..a15}. */
    public static String accountId(final int index) {
        return (index < 10 ? "a0" : "a") + index;
    }

    /**
     * Runs the transfer load until killed.
     *
     * @param args {@code [0]} the folder, {@code [1]} the storage name, {@code [2]} the ledger
     *             file, {@code [3]} the seed, {@code [4]} the worker count, {@code [5]}
     *             (optional, the no-kill control) stop after this many acknowledged commits,
     *             shut the storage down and exit 0; absent or 0 = run until killed
     * @throws Exception when the open or the account creation fails — the process exits
     */
    public static void main(final String[] args) throws Exception {
        final String ledgerPath = args[2];
        final long seed = Long.parseLong(args[3]);
        final int workers = Integer.parseInt(args[4]);
        final int stopAfter = args.length > 5 ? Integer.parseInt(args[5]) : 0;
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(args[1], args[0]);
        createAccountsIfAbsent(storage);

        final OutputStream ledger = new FileOutputStream(ledgerPath, true);
        final AtomicInteger acknowledged = new AtomicInteger();
        final Thread[] threads = new Thread[workers];
        for (int w = 0; w < workers; w++) {
            final int worker = w;
            threads[w] = new Thread(() -> transferForever(storage, ledger, ledgerPath,
                    acknowledged, seed, worker, stopAfter), "lc-worker-" + w);
            threads[w].start();
        }
        if (stopAfter <= 0) {
            Thread.sleep(Long.MAX_VALUE);   // until the test sends SIGKILL
        }
        for (final Thread thread : threads) {
            thread.join();
        }
        ledger.close();
        storage.shutdown();
        System.exit(0);
    }

    private static void createAccountsIfAbsent(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(30_000L);
        boolean committed = false;
        try {
            if (storage.load(LcAccount.class, accountId(0), tx) == null) {
                for (int i = 0; i < ACCOUNTS; i++) {
                    final LcAccount account = new LcAccount();
                    account.setId(accountId(i));
                    account.setBalance(INITIAL_BALANCE);
                    storage.save(account, tx);
                }
            }
            storage.commitTransaction(tx);
            committed = true;
        } finally {
            if (!committed) {
                storage.rollbackTransaction(tx);
            }
        }
    }

    private static void transferForever(final IXdFileStorage storage, final OutputStream ledger,
            final String ledgerPath, final AtomicInteger acknowledged, final long seed, final int worker,
            final int stopAfter) {
        final Random random = new Random(seed * 31L + worker);
        long counter = 0L;
        while (stopAfter <= 0 || acknowledged.get() < stopAfter) {
            final int a = random.nextInt(ACCOUNTS);
            int b = random.nextInt(ACCOUNTS - 1);
            if (b >= a) {
                b++;
            }
            final long amount = 1L + random.nextInt(50);
            final String transferId = "t-" + seed + "-" + worker + "-" + counter++;
            try {
                if (transfer(storage, transferId, accountId(a), accountId(b), amount)) {
                    // the commit has RETURNED: only now is the transfer acknowledged
                    synchronized (ledger) {
                        ledger.write((transferId + "\n").getBytes(StandardCharsets.UTF_8));
                        ledger.flush();
                    }
                    if (acknowledged.incrementAndGet() == READY_AFTER_COMMITS) {
                        Files.write(Paths.get(ledgerPath + READY_SUFFIX), new byte[0]);
                    }
                } else {
                    System.out.println("[gave up] " + transferId);
                }
            } catch (final Exception | Error failure) {
                // a ledger the child cannot write is a broken test, not a lost transfer
                failure.printStackTrace(System.out);
                System.out.flush();
                Runtime.getRuntime().halt(3);
            }
        }
    }

    /** One transfer with the retry pattern; true when its commit returned. */
    private static boolean transfer(final IXdFileStorage storage, final String transferId, final String from,
            final String to, final long amount) throws InterruptedException {
        final String first = from.compareTo(to) < 0 ? from : to;
        final String second = from.compareTo(to) < 0 ? to : from;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            final long begun = System.nanoTime();
            final IXdStorageTransaction tx = storage.beginTransaction(30_000L);
            boolean committed = false;
            String step = "load";
            try {
                // the fixed (ascending id) order: the per-record write latches never cross
                final LcAccount low = storage.load(LcAccount.class, first, tx);
                final LcAccount high = storage.load(LcAccount.class, second, tx);
                final long delta = first.equals(from) ? -amount : amount;
                final long lowRead = low.getBalance();
                final long highRead = high.getBalance();
                low.setBalance(low.getBalance() + delta);
                high.setBalance(high.getBalance() - delta);
                step = "update " + first;
                storage.update(low, tx);
                step = "update " + second;
                storage.update(high, tx);
                step = "save";
                final LcTransfer record = new LcTransfer();
                record.setId(transferId);
                record.setFrom(from);
                record.setTo(to);
                record.setAmount(amount);
                storage.save(record, tx);
                step = "commit";
                storage.commitTransaction(tx);
                committed = true;
                // the evidence trail: what this transaction READ and what it WROTE, per account —
                // a lost update shows in the log as a committed read that is not the previous
                // committed write of the same account
                System.out.println("[ok] " + transferId + " " + from + "->" + to + " " + amount + " attempt "
                        + attempt + " tx " + tx.getTransactionId() + " " + first + ":" + lowRead + "->"
                        + low.getBalance() + " " + second + ":" + highRead + "->" + high.getBalance()
                        + " begun " + begun + " committed " + System.nanoTime());
                return true;
            } catch (final Exception conflict) {
                // any failure inside the write transaction is a retry with fresh reads; the log
                // line is the evidence trail of a failed invariant (which attempt failed where)
                final String text = String.valueOf(conflict).replace('\n', ' ');
                System.out.println("[fail " + attempt + " at " + step + "] " + transferId + " " + from + "->" + to
                        + " " + amount + ": " + (text.length() > 300 ? text.substring(0, 300) : text));
            } finally {
                if (!committed) {
                    try {
                        storage.rollbackTransaction(tx);
                    } catch (final RuntimeException ignored) {
                        // the transaction is gone either way; the next attempt begins a fresh one
                    }
                }
            }
            Thread.sleep(Math.min(5L * attempt, 50L));
        }
        return false;
    }
}
