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

package io.github.xdstorage.resource.cache;

import io.github.xdstorage.resource.IXdStorageResourceObject;
import io.github.xdstorage.resource.XdStorageObjectOperationType;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransactionResourceChanges;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;

/**
 * 41 MVCC-F5 (docs/tasks/2.3.0/41-btree-first-leaf-write-conflict.md): THE POISONED
 * REGION ROOT CAUSE — the failed commit's rollback drove from the COLLECTOR's
 * committed list, not from the workspace's authoritative staged set. A record
 * staged in the workspace but absent from the collector's list (the commit failed
 * in a phase before reaching it) was never restored: it stayed {@code State.locked}
 * with the dead transaction as the owner — and a locked record is NEVER evicted
 * («its loss would break read-your-own-read»), so EVERY later transaction touching
 * it refuses with «concurrent modification … record owner is …» until the process
 * restart clears the in-memory cache. The live shape: the by_slug tree's LEFT-EDGE
 * leaf refused every write, the node ids crept 202→210 (each failed attempt staged
 * MORE locked node records), the restart healed (the cache = the memory).
 *
 * <p>THE PIN: a two-record transaction whose failed-commit rollback receives a
 * PARTIAL committed list must still unlock BOTH records; a later transaction must
 * be able to take the record the collector never named.</p>
 */
@DisplayName("41 MVCC-F5: rollbackFailedCommit unlocks EVERY staged record, not only the collector's committed ones")
class XdStorageRollbackFailedCommitCoverageTest extends CacheInvariantTestSupport {

    private StubCacheContext context;
    private XdStorageCacheMutator mutator;
    private XdStorageCacheCommitProtocol protocol;

    @BeforeEach
    void setUp() {
        context = new StubCacheContext();
        mutator = new XdStorageCacheMutator(context);
        protocol = new XdStorageCacheCommitProtocol(context);
    }

    @Test
    @DisplayName("Запись staged, но не названная committed-списком: владение снято, следующая tx серверит")
    void rollbackFailedCommitUnlocksTheRecordTheCollectorNeverNamed() throws Exception {
        // THE STORM SHAPE: tx1 stages TWO inserts (the split allocates two node
        // records); the commit fails mid-phase — the collector's committed list
        // names ONLY the first (the phases never reached the second).
        final TestEntity first = entity(301L, "node-first");
        final TestEntity second = entity(302L, "node-second");

        final XdStorageTransaction tx1 = mkTx("t-f5-poisoner", 100L);
        mutator.insertInternal(first, tx1);
        mutator.insertInternal(second, tx1);

        // BOTH staged: locked by tx1 and registered in the workspace.
        final XdStorageCacheRecord firstRecord = context.records.get(301L);
        final XdStorageCacheRecord secondRecord = context.records.get(302L);
        assertNotNull(firstRecord, "the first insert staged into the cache");
        assertNotNull(secondRecord, "the second insert staged into the cache");

        // THE FAILED COMMIT: the collector names only the first record.
        final XdStorageTransactionResourceChanges collector =
                new XdStorageTransactionResourceChanges(mock(IXdStorageResourceObject.class));
        collector.addChangeObject(XdStorageObjectOperationType.Insert, 301L, null, first);

        protocol.rollbackFailedCommit(tx1, collector.getChangesObjects());

        // THE POISON PIN: the SECOND record — staged but never named by the
        // collector — must lose the dead tx's ownership. THE PRE-FIX RED: it
        // stays locked by tx1 forever.
        assertFalse("t-f5-poisoner".equals(String.valueOf(secondRecord.getOwnerTransactionId())),
                "the unnamed staged record must not stay owned by the dead tx; owner="
                        + secondRecord.getOwnerTransactionId() + " state=" + secondRecord.getState());
        assertFalse(secondRecord.isInsertChange(),
                "the unnamed staged record must not keep the insert change after the rollback");

        // THE BEHAVIORAL HALF: a LATER transaction must be able to take the record
        // (the poisoned-owner refusal = the F5 live shape).
        final XdStorageTransaction tx2 = mkTx("t-f5-next", 200L);
        final TestEntity retry = entity(302L, "node-second-retry");
        assertDoesNotThrow(() -> mutator.insertInternal(retry, tx2),
                "the region must serve the next writer — the poisoned-owner refusal is the F5 shape");
        assertEquals("node-second-retry", ((TestEntity) context.records.get(302L).getNewObject()).getValue(),
                "tx2's insert took the record over");
    }

    @Test
    @DisplayName("Контроль: запись, НАЗВАННАЯ committed-коллектором, откатывается как прежде")
    void theCommittedNamedRecordStillRollsBack() throws Exception {
        final TestEntity only = entity(303L, "node-only");
        final XdStorageTransaction tx = mkTx("t-f5-control", 300L);
        mutator.insertInternal(only, tx);

        final XdStorageTransactionResourceChanges collector =
                new XdStorageTransactionResourceChanges(mock(IXdStorageResourceObject.class));
        collector.addChangeObject(XdStorageObjectOperationType.Insert, 303L, null, only);

        protocol.rollbackFailedCommit(tx, collector.getChangesObjects());

        assertFalse(context.records.containsKey(303L),
                "the committed-named insert is removed by the rollback as before");
    }

}
