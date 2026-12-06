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
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * TMEFIX 82 E7 (docs/tasks/2.3.0/06): an FK pair must not outlive the parent move.
 * The filed shape: a task in project P is moved to project Q (the task's parent
 * link updated to Q); the FK pair (P → task) survives, and the task's delete is
 * vetoed until P is updated in the same transaction. GUIDE promises: the pair
 * follows the child's current parent.
 */
@DisplayName("TMEFIX 82 E7: the FK pair rebuilds on the parent move (P loses, Q gains)")
public class XdStorageFkPairMovePinTest {

    @TempDir
    Path tmp;

    private IXdFileStorage open(final Path folder) {
        return XdStorageProvider.newOrGetFileStorage("e7-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
    }

    @Test
    @DisplayName("the parent move P→Q: the delete of the moved task is not vetoed by the old parent")
    public void fkPairRebuildsOnParentMove() throws Exception {
        final Path db = tmp.resolve("e7");
        IXdFileStorage storage = open(db);

        // the seed: P, Q, the task in P
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final FkMoveProject p = new FkMoveProject();
        p.setName("P");
        storage.save(p, tx);
        final FkMoveProject q = new FkMoveProject();
        q.setName("Q");
        storage.save(q, tx);
        tx.commit();

        tx = storage.beginTransaction(60_000L);
        final FkMoveProject pl = storage.load(FkMoveProject.class, p.getId(), tx);
        final FkMoveTask task = new FkMoveTask();
        task.setTitle("the task");
        pl.addTask(task);
        storage.update(pl, tx);
        tx.commit();
        final Long taskId = task.getId();
        shutdownQuietly(storage);

        // THE MOVE: reopen, change the task's parent to Q, update
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        final FkMoveTask loaded = storage.load(FkMoveTask.class, taskId, tx);
        final FkMoveProject qLoaded = storage.load(FkMoveProject.class, q.getId(), tx);
        loaded.setProject(qLoaded);
        qLoaded.getTasks().add(loaded);
        storage.update(loaded, tx);
        storage.update(qLoaded, tx);
        tx.commit();
        shutdownQuietly(storage);

        // THE FILED SHAPE: the delete of the moved task must not be vetoed
        // (the FK pair follows the child's current parent)
        final IXdFileStorage verifyStorage = open(db);
        try {
            final IXdStorageTransaction vtx = verifyStorage.beginTransaction(60_000L);
            final FkMoveTask theTask = verifyStorage.load(FkMoveTask.class, taskId, vtx);
            verifyStorage.delete(theTask, vtx);
            assertDoesNotThrow(() -> verifyStorage.commitTransaction(vtx),
                    "the delete of the moved task must not be vetoed by the old parent's FK pair");
        } finally {
            shutdownQuietly(verifyStorage);
        }
    }

    private void shutdownQuietly(final IXdFileStorage storage) {
        try {
            storage.shutdown();
        } catch (final Throwable ignored) {
        }
    }
}
