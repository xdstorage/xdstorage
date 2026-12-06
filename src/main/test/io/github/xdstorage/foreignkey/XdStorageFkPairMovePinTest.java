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
 * vetoed until P is ALSO updated in the same transaction — the filed veto names
 * Project#tasks → Task. The application's workaround was updateEveryProject; the
 * natural flow (only the CURRENT parent updated with the delete) must suffice.
 * The delete still carries the current parent's update — the delete-child-alone
 * veto is the documented canon (DeleteScenarios.testDeleteOnlyOneChildThrows),
 * not this finding. GUIDE promises: the pair follows the child's current parent.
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
    @DisplayName("the parent move P→Q: deleting the moved task with only Q updated is not vetoed by P")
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

        // THE MOVE: reopen, change the task's parent to Q, update — P gets NO update
        // (the filed point: the move must not require touching the old parent)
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

        // THE FILED SHAPE: the delete of the moved task with only the CURRENT parent
        // (Q) updated in the same transaction — the natural flow, no updateEveryProject
        // workaround. The stale (P, task) pair must not veto it.
        final IXdFileStorage verifyStorage = open(db);
        try {
            final IXdStorageTransaction vtx = verifyStorage.beginTransaction(60_000L);
            final FkMoveTask theTask = verifyStorage.load(FkMoveTask.class, taskId, vtx);
            final FkMoveProject qHolder = verifyStorage.load(FkMoveProject.class, q.getId(), vtx);
            qHolder.getTasks().remove(theTask);
            verifyStorage.update(qHolder, vtx);
            verifyStorage.delete(theTask, vtx);
            assertDoesNotThrow(() -> verifyStorage.commitTransaction(vtx),
                    "the delete of the moved task must not be vetoed by the old parent's FK pair");
        } finally {
            shutdownQuietly(verifyStorage);
        }
    }

    @Test
    @DisplayName("the parent move P→Q: deleting the OLD project P is not vetoed by the stale declaration")
    public void oldParentDeletableAfterMove() throws Exception {
        final Path db = tmp.resolve("e7-decl");
        IXdFileStorage storage = open(db);

        // the seed: P, Q, the task in P (the same shape as the filed repro)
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
        final Long pId = p.getId();
        shutdownQuietly(storage);

        // THE MOVE: the task's parent changes to Q; P gets no update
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

        // the stale (task → P) declaration must not veto P's delete: the task's
        // direct move-update rebuilds the declaration (the UPDATE diff walk), so
        // deleting P has no live referencer left
        final IXdFileStorage verifyStorage = open(db);
        try {
            final IXdStorageTransaction vtx = verifyStorage.beginTransaction(60_000L);
            final FkMoveProject pLoaded = verifyStorage.load(FkMoveProject.class, pId, vtx);
            verifyStorage.delete(pLoaded, vtx);
            assertDoesNotThrow(() -> verifyStorage.commitTransaction(vtx),
                    "the old project's delete must not be vetoed by the stale (task → P) declaration");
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
