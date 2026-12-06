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
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * TMEFIX 82 E4 (docs/tasks/2.3.0/06): the veto-aftermath pin. The filed shape: an
 * FK-vetoed commit (the tag a task refers to is deleted) + a rollback poisons the
 * OPEN process — the tag stays byId but VANISHES from the search index, and the
 * update of ANOTHER class sharing the id throws «object with id N does not exists
 * in index keys»; the same-JVM reopen doesn't heal; a new process reads fine.
 * The contract: the veto-rollback restores the index state exactly — the byId and
 * the byIndex answers return to the pre-veto shape and the unrelated updates keep
 * working.
 */
@DisplayName("TMEFIX 82 E4: veto aftermath — the rollback restores the index state")
public class XdStorageVetoAftermathPinTest {

    @TempDir
    Path tmp;

    private IXdFileStorage open(final Path folder) {
        return XdStorageProvider.newOrGetFileStorage("veto-pin-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
    }

    private long tagByIndex(final IXdFileStorage storage, final String name) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(VetoAftermathTag.class, "tag", new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, name), null), tx);
        } finally {
            tx.rollback();
        }
    }

    @Test
    @DisplayName("veto + rollback: the tag stays byId AND byIndex; the project update works (no cross-class poison)")
    public void vetoRollback_RestoresTheIndexState() throws Exception {
        final Path db = tmp.resolve("veto");
        IXdFileStorage storage = open(db);

        // the seed: the project, the two tags, the task referring to one of them
        long projectId;
        long bugId;
        final long docId;
        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final VetoAftermathProject p1 = new VetoAftermathProject();
        p1.setName("P1");
        storage.save(p1, tx);
        final VetoAftermathTag bug = new VetoAftermathTag();
        bug.setName("bug");
        storage.save(bug, tx);
        final VetoAftermathTag doc = new VetoAftermathTag();
        doc.setName("doc");
        storage.save(doc, tx);
        tx.commit();
        projectId = p1.getId();
        bugId = bug.getId();
        docId = doc.getId();

        tx = storage.beginTransaction(60_000L);
        final VetoAftermathTask t1 = new VetoAftermathTask();
        t1.setTitle("T1");
        t1.setProject(p1);
        p1.getTasks().add(t1);
        final VetoAftermathTag bugRef = storage.load(VetoAftermathTag.class, bugId, tx);
        t1.addTag(bugRef);
        storage.update(p1, tx);
        tx.commit();

        // the pre-veto sanity: the tag serves byId and byIndex
        assertEquals(1, tagByIndex(storage, "bug"), "the pre-veto: the tag index serves");
        try {
            final IXdStorageTransaction vetoTx = storage.beginTransaction(60_000L);
            storage.delete(storage.load(VetoAftermathTag.class, bugId, vetoTx), vetoTx);
            try {
                vetoTx.commit();
                throw new AssertionError("the veto was expected");
            } catch (final RuntimeException expected) {
                // the FK veto — the filed shape
            }
            vetoTx.rollback();

            // THE CONTRACT: the rollback restores the index state
            assertEquals(1, tagByIndex(storage, "bug"),
                    "the vetoed-then-rolled-back tag keeps its index entry");
            try {
                final IXdStorageTransaction utx = storage.beginTransaction(60_000L);
                final VetoAftermathProject project = storage.load(VetoAftermathProject.class, projectId, utx);
                storage.update(project, utx);
                utx.commit();
            } catch (final Throwable poison) {
                throw new AssertionError("the update of ANOTHER class must not be poisoned by the veto: "
                        + poison, poison);
            }
            try {
                final IXdStorageTransaction utx2 = storage.beginTransaction(60_000L);
                final VetoAftermathTag bugFresh = storage.load(VetoAftermathTag.class, bugId, utx2);
                bugFresh.setName("bug");
                storage.update(bugFresh, utx2);
                utx2.commit();
            } catch (final Throwable poison2) {
                throw new AssertionError("the update of the veto-deleted-then-restored tag must work: "
                        + poison2, poison2);
            }
        } finally {
            shutdownQuietly(storage);
        }

        // the reopen: the state is durable and clean
        storage = open(db);
        try {
            assertEquals(1, tagByIndex(storage, "bug"), "after the reopen the tag index still serves");
            final IXdStorageTransaction ctx = storage.beginTransaction(60_000L);
            assertNotNull(storage.load(VetoAftermathTag.class, bugId, ctx), "the tag byId after the reopen");
            ctx.rollback();
        } finally {
            storage.shutdown();
        }
    }

    private void shutdownQuietly(final IXdFileStorage storage) {
        try {
            storage.shutdown();
        } catch (final Throwable ignored) {
        }
    }
}
