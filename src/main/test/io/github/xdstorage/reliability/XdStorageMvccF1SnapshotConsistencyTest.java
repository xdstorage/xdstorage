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
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 37 MVCC-F1 (docs/tasks/2.3.0/37): the REPORTED claim — a SNAPSHOT reader observes
 * a never-committed state (x=990 y=1000 z=1000, the sum 2990 vs 3000) because the
 * record keeps only ONE previous version. THE INDEPENDENT REPRO: the record
 * committed twice (x=1000 → x=990) while a reader holds its pre-update snapshot —
 * the reader's re-read must stay AT ITS SNAPSHOT (the consistent 1000-state). The
 * outcome decides the triage: the never-committed combination materializes (the
 * CONFIRMED defect — the fix = the design round) or the reader stays consistent
 * (the refutation — the reported shape = the reporter's own cache/flow).
 */
@DisplayName("37 MVCC-F1: a held snapshot survives the double update consistently")
public class XdStorageMvccF1SnapshotConsistencyTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class F1Record {
        @XdStorageObjectId
        private Long id;
        private long x;
        private long y;
        private long z;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public long getX() { return x; }
        public void setX(final long x) { this.x = x; }
        public long getY() { return y; }
        public void setY(final long y) { this.y = y; }
        public long getZ() { return z; }
        public void setZ(final long z) { this.z = z; }
    }

    @TempDir
    Path temp;

    @Test
    @DisplayName("ридер держит снапшот через ДВА обновления записи: повторное чтение = согласованный снапшот-стейт")
    public void heldSnapshotSurvivesDoubleUpdateConsistently() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("f1-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());

        // THE C1: x=1000 y=1000 z=1000.
        final IXdStorageTransaction c1 = storage.beginTransaction(60_000L);
        try {
            final F1Record record = new F1Record();
            record.setId(1L);
            record.setX(1000);
            record.setY(1000);
            record.setZ(1000);
            storage.save(record, c1);
            storage.commitTransaction(c1);
        } catch (final Exception c1Failure) {
            storage.rollbackTransaction(c1);
            throw c1Failure;
        }

        // THE READER: the snapshot begun AFTER C1 — holds the 1000-state.
        final IXdStorageTransaction reader = storage.beginTransaction(60_000L);
        final F1Record held = storage.load(F1Record.class, 1L, reader);
        assertEquals(1000, held.getX(), "the reader's initial snapshot = the C1 state");

        // THE DOUBLE UPDATE: C2 x=990, then C3 x=980 — the depth-1 stress (the
        // single prev-version overwritten twice while the reader holds the C1 view).
        final IXdStorageTransaction w2 = storage.beginTransaction(60_000L);
        try {
            final F1Record r = storage.load(F1Record.class, 1L, w2);
            r.setX(990);
            storage.update(r, w2);
            storage.commitTransaction(w2);
        } catch (final Exception w2Failure) {
            storage.rollbackTransaction(w2);
            throw w2Failure;
        }
        final IXdStorageTransaction w3 = storage.beginTransaction(60_000L);
        try {
            final F1Record r = storage.load(F1Record.class, 1L, w3);
            r.setX(980);
            storage.update(r, w3);
            storage.commitTransaction(w3);
        } catch (final Exception w3Failure) {
            storage.rollbackTransaction(w3);
            throw w3Failure;
        }

        // THE READER'S RE-READ (the same snapshot tx): per SNAPSHOT = the C1 state —
        // the consistent 1000/1000/1000. The never-committed combination (the new x
        // with the old y/z) or the lost snapshot = THE CONFIRMED DEFECT.
        final F1Record reread = storage.load(F1Record.class, 1L, reader);
        assertEquals(1000, reread.getX(), "the snapshot x = the C1 value");
        assertEquals(1000, reread.getY(), "the snapshot y = the C1 value");
        assertEquals(1000, reread.getZ(), "the snapshot z = the C1 value");
        assertEquals(3000, reread.getX() + reread.getY() + reread.getZ(),
                "the snapshot sum = the committed state (never 2990)");

        // THE FRESH READER = the C3 state.
        final IXdStorageTransaction fresh = storage.beginTransaction(60_000L);
        final F1Record freshRecord = storage.load(F1Record.class, 1L, fresh);
        assertEquals(980, freshRecord.getX(), "the fresh reader = the C3 value");
        storage.rollbackTransaction(fresh);

        reader.rollback();
        storage.shutdown();
    }
}
