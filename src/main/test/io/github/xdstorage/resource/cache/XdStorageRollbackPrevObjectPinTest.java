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

import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.XdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * TME MVCCFCW (docs/tasks/2.3.0/09): the CI red triaged on 2026-12-08 — the record's
 * rollback NULLS prevObject, and a SNAPSHOT reader whose snapshot predates the record's
 * last commit resolves through exactly that prevObject (the servesCommittedVersion
 * branch): such a reader saw a LIVE record as MISSING ("account acc-NN is missing" in
 * the bank-transfer load, READ_COMMITTED cells unaffected — the snapshot gate is off
 * there). The first-committer-wins refusals multiplied the staged-and-rolled-back
 * windows and exposed the hole. The rollback must leave prevObject pointing at the
 * restored committed state — the same post-commit convention as commit().
 */
@DisplayName("MVCCFCW: a rolled-back stage leaves the record visible to an older snapshot reader")
public class XdStorageRollbackPrevObjectPinTest extends CacheInvariantTestSupport {

    private StubCacheContext context;

    @BeforeEach
    void setUp() {
        context = new StubCacheContext();
    }

    private XdStorageCacheRecord committedRecordOf(final TestEntity entity, final XdStorageTransaction committer) {
        final XdStorageCacheRecord record = XdStorageCacheRecord.newReadRecord(context, context.idField(), entity);
        record.markUpdate(committer);
        record.setNewObject(entity);
        record.prepareCommit();
        record.performCommit();
        record.commit(committer);
        return record;
    }

    @Test
    @DisplayName("откат staged-update: старый SNAPSHOT-читатель видит запись (не null)")
    public void rollbackOfStagedUpdateKeepsTheRecordVisibleToAnOlderSnapshotReader() throws XdStorageException {
        final TestEntity v1 = entity(1L, "committed");
        final XdStorageTransaction winner = withCommitSerial(mkTx("winner", 100L), 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, winner);
        assertEquals(100L, record.getCommitSerial(), "the fixture: the record carries the winner's commit serial");

        // a foreign transaction stages an update and rolls back
        final XdStorageTransaction stager = mkTx("stager", 200L);
        record.markUpdate(stager);
        record.setNewObject(entity(1L, "staged-aborted"));
        record.rollback(stager);
        assertEquals("committed", String.valueOf(record.getState()), "the fixture: the record restored");

        // a reader whose snapshot predates the winner's commit
        final XdStorageTransaction reader = withSnapshotSerial(mkTx("reader", 50L), 50L);
        final Object visible = record.resolveVisible(reader, XdStorageCacheRecord.View.BY_ID, 0L);
        assertNotNull(visible, "a live record with an aborted foreign stage must stay visible to a reader "
                + "whose snapshot predates the record's last commit — the null here was the CI "
                + "\"account is missing\" red");
        assertEquals("committed", ((TestEntity) visible).getValue(), "the reader is served the restored "
                + "committed state");
    }

    @Test
    @DisplayName("откат staged-delete: старый SNAPSHOT-читатель видит запись (не null)")
    public void rollbackOfStagedDeleteKeepsTheRecordVisibleToAnOlderSnapshotReader() throws XdStorageException {
        final TestEntity v1 = entity(2L, "committed");
        final XdStorageTransaction winner = withCommitSerial(mkTx("winner", 100L), 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, winner);

        final XdStorageTransaction deleter = mkTx("deleter", 200L);
        record.markDelete(deleter);
        record.rollback(deleter);
        assertEquals("committed", String.valueOf(record.getState()), "the fixture: the record restored");

        final XdStorageTransaction reader = withSnapshotSerial(mkTx("reader", 50L), 50L);
        final Object visible = record.resolveVisible(reader, XdStorageCacheRecord.View.BY_ID, 0L);
        assertNotNull(visible, "a live record with an aborted foreign delete must stay visible to an older "
                + "snapshot reader");
    }
}
