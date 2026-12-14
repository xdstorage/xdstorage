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

package io.github.xdstorage.foreignkey;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.exceptions.XdStorageReferenceInvisibleException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 40 MVCC-F4 (docs/tasks/2.3.0/40): the REPORTED shape — in SNAPSHOT a parent still
 * lists a child a concurrent commit already deleted, and that child fails to load.
 * THE CONTRACT (GUIDE § load): the single-form load of an MVCC-invisible reference
 * throws the TYPED XdStorageReferenceInvisibleException; the collection form skips
 * the invisible elements quietly. THIS TEST pins the contract on the reported
 * scenario: the reader holds a snapshot of the parent, a concurrent writer runs the
 * legal FK delete cycle (remove → update → delete), and the reader's subsequent
 * child resolution must stay inside the contract — the parent functional, the
 * failure (if any) typed, never raw. The outcome decides the F4 triage: the
 * contract holds (the refutation of the defect claim) or the raw failure (the fix).
 */
@DisplayName("40 MVCC-F4: the stale child under a held snapshot stays inside the load contract")
public class XdStorageMvccF4SnapshotStaleChildTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("held-SNAPSHOT читатель: удалённый чужим коммитом ребёнок = типизированное или тихий скип, не raw")
    public void staleChildStaysInsideTheLoadContract() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("f4-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());

        // TX0: the parent P with the child C (the FK pair).
        final Long parentId;
        final IXdStorageTransaction seed = storage.beginTransaction(60_000L);
        try {
            final E2Project project = new E2Project("p");
            final E2Task task = new E2Task("t");
            project.getTasks().add(task);
            storage.save(project, seed);
            storage.commitTransaction(seed);
            parentId = project.getId();
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(seed);
            throw seedFailure;
        }
        assertNotNull(parentId);

        final CountDownLatch readerHolding = new CountDownLatch(1);
        final CountDownLatch writerDone = new CountDownLatch(1);
        // THE OUTCOMES: the parent's post-commit state + anything the child resolution threw.
        final AtomicReference<Object> parentAfter = new AtomicReference<>();
        final AtomicReference<Throwable> childResolutionFailure = new AtomicReference<>();

        // THE READER THREAD: begin, load P (the snapshot held), wait for the writer,
        // then resolve the child through the parent's collection (the contract surface).
        final Thread reader = new Thread(() -> {
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                try {
                    final E2Project held = storage.load(E2Project.class, parentId, tx);
                    assertNotNull(held, "the parent loads in the reader's snapshot");
                    readerHolding.countDown();
                    writerDone.await(30, TimeUnit.SECONDS);
                    // THE CONTRACT SURFACE: the child resolution after the concurrent delete-commit.
                    try {
                        final List<E2Task> tasks = held.getTasks();
                        assertNotNull(tasks, "the parent's task collection resolves");
                        for (final E2Task task : tasks) { // the collection form = the skip per contract
                            assertNotNull(task.getId());
                        }
                    } catch (final Throwable resolutionOutcome) {
                        childResolutionFailure.set(resolutionOutcome);
                    }
                    parentAfter.set(held);
                    storage.rollbackTransaction(tx);
                } catch (final Exception readerFailure) {
                    childResolutionFailure.set(readerFailure);
                }
            } catch (final Exception outer) {
                childResolutionFailure.set(outer);
            }
        });
        reader.start();
        assertTrue(readerHolding.await(30, TimeUnit.SECONDS), "the reader holds its snapshot");

        // THE WRITER THREAD: the legal FK delete cycle — remove → update → delete.
        final AtomicReference<String> writerOutcome = new AtomicReference<>("ok");
        final Thread writer = new Thread(() -> {
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                try {
                    final E2Project fresh = storage.load(E2Project.class, parentId, tx);
                    final E2Task stale = fresh.getTasks().get(0);
                    final Long childId = stale.getId();
                    fresh.getTasks().clear();
                    storage.update(fresh, tx);
                    final E2Task child = storage.load(E2Task.class, childId, tx);
                    storage.delete(child, tx);
                    storage.commitTransaction(tx);
                } catch (final Exception writerFailure) {
                    storage.rollbackTransaction(tx);
                    writerOutcome.set("writer failed: " + writerFailure);
                }
            } catch (final Exception outer) {
                writerOutcome.set("writer outer: " + outer);
            } finally {
                writerDone.countDown();
            }
        });
        writer.start();
        writer.join(30_000);
        reader.join(30_000);

        assertTrue("ok".equals(writerOutcome.get()),
                "the legal delete cycle commits: " + writerOutcome.get());
        // THE PARENT STAYS FUNCTIONAL for the reader — whatever the child resolution did.
        assertNotNull(parentAfter.get(), "the reader's parent survives the concurrent delete");

        // THE CONTRACT: any failure = the TYPED invisible-reference family, never raw.
        final Throwable failure = childResolutionFailure.get();
        if (failure != null) {
            assertTrue(failure instanceof XdStorageReferenceInvisibleException
                            || failure instanceof XdStorageException
                            && String.valueOf(failure.getMessage()).toLowerCase().contains("invisible"),
                    "the child resolution failure must be the typed invisible-reference family, got: "
                            + failure.getClass().getName() + ": " + failure.getMessage());
        }
        storage.shutdown();
    }
}
