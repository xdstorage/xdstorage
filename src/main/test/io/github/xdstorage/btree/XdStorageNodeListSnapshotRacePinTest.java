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

package io.github.xdstorage.btree;

import io.github.xdstorage.MockStorage;
import io.github.xdstorage.transaction.MockTransaction;
import io.github.xdstorage.utils.XdStorageCollectionCloner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * NODESNAP (2026-12-05, CI 128128350679): THE SNAPSHOT-RACE PINS — the R-43 list-monitor
 * discipline of the B+tree node lists. The readers (the commit-phase YAML dump
 * {@code writeCollectionInline}, the MVCC cloner {@code cloneCollection}) snapshot a live
 * list under the LIST MONITOR; every mutation therefore must hold the SAME monitor.
 * The iterator-based mutations (the FKWRITE-21 leafscan insert cursor {@code keyIt.add},
 * the split transfers' and the deletes' {@code iterator.remove()}) mutate the RAW
 * LinkedList WITHOUT the wrapper monitor — the reader's snapshot breaks mid-walk
 * (LinkedList.toArray → ArrayIndexOutOfBoundsException, or the silent null tail = the torn
 * node file). The CI red reproduced: gate 128128350679 (1/12 local, 3/12 on main —
 * pre-existing since the leafscan round).
 *
 * <p>The harness = the collision-dense race: a snapshot thread spins the EXACT reader
 * idiom while an inserter thread drives the REAL engine insert path (MockStorage/
 * MockTransaction) into a single leaf. The payloads/keys run DESCENDING so every insert
 * takes the ==key/key-before iterator-cursor path (the {@code keyIt.add} family) — the
 * monitored tail append would hide the defect. Pre-fix the race fires within the budget;
 * post-fix the monitored mutations exclude the snapshot. Bounded loops — no sleeps,
 * join-based.</p>
 */
@DisplayName("NODESNAP: гонка снимок-сериализатора vs итераторные мутации ноды — монитор R-43 обязателен")
public class XdStorageNodeListSnapshotRacePinTest extends AbstractBTreeTest {

    /** The snapshot reader idiom (the exact writeCollectionInline body). */
    private static Object[] snapshotUnderMonitor(final List<?> list) {
        synchronized (list) {
            return list.toArray();
        }
    }

    /** Drives REAL engine inserts with DESCENDING payloads of one key — every insert
     * lands in the ==key insert-before cursor path ({@code keyIt.add}). */
    private void insertStormDescendingPayloads(final XdStorageBTree tree, final int key, final int count)
            throws Exception {
        final MockTransaction tx = createTx("race-insert");
        for (int d = count - 1; d >= 0; d--) {
            tree.insert(key, String.format("p%06d", d), new MockStorage(), tx);
        }
    }

    /** Drives REAL engine inserts of DESCENDING distinct keys — every insert lands in the
     * key-before cursor path and the fills trigger the real splits' iterator transfers. */
    private void insertStormDescendingKeys(final XdStorageBTree tree, final int count) throws Exception {
        final MockTransaction tx = createTx("race-insert-keys");
        for (int k = count - 1; k >= 0; k--) {
            tree.insert(k, String.format("p%06d", k), new MockStorage(), tx);
        }
    }

    /** Runs `reader` in a tight loop until the writer finishes; counts the reader's crashes
     * and the torn (null-tailed) snapshots. */
    private void raceReader(final Thread writer, final AtomicReference<Throwable> firstCrash,
                            final AtomicInteger crashCount, final AtomicInteger tornCount,
                            final ReaderBody reader) throws InterruptedException {
        while (writer.isAlive()) {
            try {
                final Object[] snapshot = reader.snapshot();
                for (int i = 0; i < snapshot.length; i++) {
                    if (snapshot[i] == null) {
                        tornCount.incrementAndGet();
                        break;
                    }
                }
            } catch (final Throwable crash) {
                crashCount.incrementAndGet();
                firstCrash.compareAndSet(null, crash);
            }
        }
        writer.join(10_000);
    }

    /** The reader body: one snapshot of a live list. */
    private interface ReaderBody {
        Object[] snapshot() throws Exception;
    }

    @Test
    @DisplayName("dump-vs-insert: снимок keys/objects листа против leafscan-вставки — ни AIOOBE, ни порванных снимков")
    public void dumpVsInsert_TheMonitorExcludesTheRawIteratorAdd() throws Exception {
        final MockTransaction tx = createTx("race-seed");
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "race"), true, 500);
        tree.insert(42, "p000000", new MockStorage(), tx); // the single leaf exists
        final XdStorageBTreeNode leaf = tree.getRoot(); // t=500: no splits — the root IS the single leaf

        final AtomicReference<Throwable> firstCrash = new AtomicReference<>();
        final AtomicInteger crashCount = new AtomicInteger();
        final AtomicInteger tornCount = new AtomicInteger();

        final Thread writer = new Thread(() -> {
            try {
                insertStormDescendingPayloads(tree, 42, 600);
            } catch (final Exception e) {
                firstCrash.compareAndSet(null, e);
            }
        }, "race-inserter-dump");
        writer.start();
        raceReader(writer, firstCrash, crashCount, tornCount, () -> {
            final Object[] keys = snapshotUnderMonitor(leaf.getKeys());
            final Object[] objects = snapshotUnderMonitor(leaf.getObjects());
            final Object[] merged = new Object[keys.length + objects.length];
            System.arraycopy(keys, 0, merged, 0, keys.length);
            System.arraycopy(objects, 0, merged, keys.length, objects.length);
            return merged;
        });

        assertEquals(0, crashCount.get(), "the snapshot crashes: "
                + (firstCrash.get() == null ? "" : String.valueOf(firstCrash.get())));
        assertEquals(0, tornCount.get(), "the torn snapshots (the null tails)");
        // the parity net: the duplicates payload-sorted, all present
        final List<String> walked = new ArrayList<>();
        tree.readRange(42, true, 42, true, new MockStorage(), createTx("race-walk"),
                (k, v) -> walked.add(String.valueOf(v)));
        assertEquals(601, walked.size(), "all the inserted payloads present");
    }

    @Test
    @DisplayName("cloner-vs-insert: MVCC-клон коллекции против вставки — клонер обязан снимать под монитором")
    public void clonerVsInsert_TheClonerSnapshotsUnderTheMonitor() throws Exception {
        final MockTransaction tx = createTx("race-seed-c");
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "race-c"), true, 500);
        tree.insert(7, "p000000", new MockStorage(), tx);
        final XdStorageBTreeNode leaf = tree.getRoot(); // t=500: no splits — the root IS the single leaf

        final AtomicReference<Throwable> firstCrash = new AtomicReference<>();
        final AtomicInteger crashCount = new AtomicInteger();
        final AtomicInteger tornCount = new AtomicInteger();

        final Thread writer = new Thread(() -> {
            try {
                insertStormDescendingPayloads(tree, 7, 600);
            } catch (final Exception e) {
                firstCrash.compareAndSet(null, e);
            }
        }, "race-inserter-cloner");
        writer.start();
        raceReader(writer, firstCrash, crashCount, tornCount, () -> {
            final Object cloned = XdStorageCollectionCloner.cloneCollection(null, leaf.getKeys(),
                    new IdentityHashMap<>());
            @SuppressWarnings("unchecked") final List<Object> clonedList = (List<Object>) cloned;
            return clonedList.toArray();
        });

        assertEquals(0, crashCount.get(), "the cloner crashes: "
                + (firstCrash.get() == null ? "" : String.valueOf(firstCrash.get())));
        assertEquals(0, tornCount.get(), "the torn clones (the null tails)");
    }

    @Test
    @DisplayName("dump-vs-split: снимок корня против сплита (t=8) — итераторные remove не рвут снимок")
    public void dumpVsSplit_TheTransferRemovesHoldTheMonitor() throws Exception {
        final MockTransaction tx = createTx("race-seed-s");
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "race-s"), true, 8);
        tree.insert(1, "p000000", new MockStorage(), tx);

        final AtomicReference<Throwable> firstCrash = new AtomicReference<>();
        final AtomicInteger crashCount = new AtomicInteger();
        final AtomicInteger tornCount = new AtomicInteger();

        final Thread writer = new Thread(() -> {
            try {
                insertStormDescendingKeys(tree, 40); // the real splits fire at t=8
            } catch (final Exception e) {
                firstCrash.compareAndSet(null, e);
            }
        }, "race-inserter-split");
        writer.start();
        raceReader(writer, firstCrash, crashCount, tornCount, () -> {
            // the root migrates across the splits — re-fetch per iteration
            final XdStorageBTreeNode node = tree.getRoot();
            final Object[] keys = snapshotUnderMonitor(node.getKeys());
            final Object[] children = snapshotUnderMonitor(node.getChildren());
            final Object[] merged = new Object[keys.length + children.length];
            System.arraycopy(keys, 0, merged, 0, keys.length);
            System.arraycopy(children, 0, merged, keys.length, children.length);
            return merged;
        });

        assertEquals(0, crashCount.get(), "the snapshot crashes during the splits: "
                + (firstCrash.get() == null ? "" : String.valueOf(firstCrash.get())));
        assertEquals(0, tornCount.get(), "the torn snapshots during the splits");
        // the parity net: all 41 payloads present and sorted
        final List<String> walked = new ArrayList<>();
        tree.readRange(null, true, null, true, new MockStorage(), createTx("race-walk-s"),
                (k, v) -> walked.add(String.valueOf(v)));
        assertEquals(41, walked.size(), "all the payloads survived the splits");
        for (int i = 1; i < walked.size(); i++) {
            assertTrue(walked.get(i - 1).compareTo(walked.get(i)) <= 0,
                    "the order broke at " + i + ": " + walked.subList(Math.max(0, i - 2), Math.min(walked.size(),
                            i + 2)));
        }
    }
}
