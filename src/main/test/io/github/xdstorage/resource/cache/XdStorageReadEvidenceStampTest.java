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

import io.github.xdstorage.btree.XdStorageBTreeInvariants;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.resource.XdStorageObjectOperationType;
import io.github.xdstorage.transaction.XdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TME MVCCFCW (docs/tasks/2.3.0/09-mvcc-first-committer-wins.md): the READ EVIDENCE
 * contract at the record level. The evidence stamp must match the version the reader
 * was SERVED, not the wall-clock moment of the read:
 * <ul>
 *   <li>a SNAPSHOT reader served the PREVIOUS committed version (its snapshot serial is
 *   older than the foreign commit's) is stamped BEFORE that commit — both conflict
 *   gates then reject its stale write;</li>
 *   <li>a reader reading during a foreign LOCKED stage is stamped at the read moment —
 *   the foreign rollback restores an OLDER commit, which must not reject it (the B1
 *   false conflict of PR #200's stamp: {@code servesCommittedVersion} is true for the
 *   locked stage too, and its {@code commitTimeNano - 1} predates a commit that never
 *   happened);</li>
 *   <li>the READ_COMMITTED readers and the records with no in-JVM commit are stamped at
 *   the read moment (today's behavior).</li>
 * </ul>
 * The gate half of each case runs through the real phase-1 hook
 * ({@link XdStorageBTreeInvariants#simulateCommitTimeRevalidation}) with the stamp the
 * record itself produced — no hand-written stamps.
 */
@DisplayName("MVCCFCW: the read evidence matches the served version")
public class XdStorageReadEvidenceStampTest extends CacheInvariantTestSupport {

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
    @DisplayName("SNAPSHOT-читатель старше чужого коммита: штамп = commitTimeNano - 1 (перед чужим коммитом)")
    public void snapshotReaderServedPreviousVersionStampedBeforeForeignCommit() {
        final TestEntity v1 = entity(1L, "old");
        final XdStorageTransaction winner = withCommitSerial(mkTx("winner", 100L), 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, winner);
        final long commitTimeNano = record.getCommitTimeNano();
        assertTrue(commitTimeNano != 0, "the fixture: a real in-JVM commit");

        // the loser's SNAPSHOT began before the winner's commit → served prevObject
        final XdStorageTransaction loser = withSnapshotSerial(mkTx("loser", 150L), 50L);
        final long readMoment = System.nanoTime();
        assertTrue(readMoment > commitTimeNano, "the fixture: the read happens after the foreign commit");

        final long stamp = record.readEvidenceStampFor(loser, readMoment);
        assertTrue(stamp < commitTimeNano, "the served-version stamp must predate the foreign commit: stamp="
                + stamp + " vs commitTimeNano=" + commitTimeNano);
    }

    @Test
    @DisplayName("B1: чтение во время чужого LOCKED-стейджа — штамп = момент чтения (не commitTimeNano - 1)")
    public void readDuringForeignLockedStageStampedAtReadMoment() {
        final TestEntity v1 = entity(2L, "committed");
        final XdStorageTransaction owner = mkTx("owner", 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, owner);
        final long preStageCommit = record.getCommitTimeNano();

        // the foreign stage (locked, no commit)
        final XdStorageTransaction stager = mkTx("stager", 200L);
        record.markUpdate(stager);
        record.setNewObject(entity(2L, "staged"));

        // the reader (OLDER than the stager) reads during the stage
        final XdStorageTransaction reader = mkTx("reader", 50L);
        final long readMoment = System.nanoTime();
        assertTrue(readMoment > preStageCommit, "the fixture: the read happens after the pre-stage commit");

        final long stamp = record.readEvidenceStampFor(reader, readMoment);
        assertEquals(readMoment, stamp, "the locked-foreign-stage read is stamped at the read moment — "
                + "never at commitTimeNano - 1 (the PR #200 false-conflict root)");
    }

    @Test
    @DisplayName("B1 через фазу-1: штамп момента чтения на записи после отката чужого стейджа — НЕТ конфликта")
    public void b1GateRevalidationWithTheReadMomentStampNoConflict() {
        final TestEntity v1 = entity(3L, "committed");
        final XdStorageTransaction owner = mkTx("owner", 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, owner);

        final XdStorageTransaction stager = mkTx("stager", 200L);
        record.markUpdate(stager);
        record.setNewObject(entity(3L, "staged-aborted"));

        // the reader reads during the stage and registers its read-moment evidence
        final XdStorageTransaction reader = mkTx("reader", 50L);
        final long readMoment = System.nanoTime();
        record.stageWriteReadTimestamp(readMoment);

        // the stager aborts — the record restored to the pre-stage committed state
        record.rollback(stager);
        assertEquals("committed", String.valueOf(record.getState()));

        // the reader's write + its phase-1 revalidation with its OWN read stamp
        record.markUpdate(reader);
        record.setNewObject(entity(3L, "reader-value"));
        assertDoesNotThrow(() -> XdStorageBTreeInvariants.simulateCommitTimeRevalidation(
                        record, reader, true, XdStorageObjectOperationType.Update,
                        record.getWriteReadTimestamp(), record.getDeleteReadTimestamp()),
                "the aborted foreign stage must not reject the reader whose stamp is the read moment");
    }

    @Test
    @DisplayName("F2 через фазу-1: штамп commitTimeNano - 1 на SNAPSHOT-читателе — ГРОМКИЙ конфликт")
    public void f2GateRevalidationWithTheServedVersionStampLoudConflict() {
        final TestEntity v1 = entity(4L, "old");
        final XdStorageTransaction winner = withCommitSerial(mkTx("winner", 100L), 100L);
        final XdStorageCacheRecord record = committedRecordOf(v1, winner);
        final long commitTimeNano = record.getCommitTimeNano();

        // the loser's SNAPSHOT began before the winner's commit; it re-reads AFTER it
        final XdStorageTransaction loser = withSnapshotSerial(mkTx("loser", 150L), 50L);
        final long servedVersionStamp = record.readEvidenceStampFor(loser, System.nanoTime());
        assertTrue(servedVersionStamp < commitTimeNano, "the fixture: the served-version stamp");

        record.markUpdate(loser);
        record.setNewObject(entity(4L, "loser-stale"));
        final XdStorageException conflict = assertThrows(XdStorageException.class,
                () -> XdStorageBTreeInvariants.simulateCommitTimeRevalidation(
                        record, loser, true, XdStorageObjectOperationType.Update,
                        servedVersionStamp, servedVersionStamp),
                "the served-version stamp must trip the commit-time conflict loudly");
        assertTrue(conflict.getMessage().contains("COMMIT-TIME CONFLICT"), "the conflict signature");
    }

    @Test
    @DisplayName("READ_COMMITTED и без in-JVM коммита — штамп = момент чтения (сегодняшнее поведение)")
    public void readCommittedAndNoInJvmCommitStampedAtReadMoment() {
        // READ_COMMITTED: the reader is always served the latest committed state
        final TestEntity v1 = entity(5L, "committed");
        final StubCacheContext rcContext = new StubCacheContext();
        rcContext.isolationLevel = XdStorageIsolationLevel.READ_COMMITTED;
        final XdStorageTransaction winner = mkTx("winner", 100L);
        final XdStorageCacheRecord rcRecord = XdStorageCacheRecord.newReadRecord(
                rcContext, rcContext.idField(), v1);
        rcRecord.markUpdate(winner);
        rcRecord.setNewObject(v1);
        rcRecord.prepareCommit();
        rcRecord.performCommit();
        rcRecord.commit(winner);
        final XdStorageTransaction rcReader = mkTx("rc-reader", 200L);
        final long readMoment = System.nanoTime();
        assertEquals(readMoment, rcRecord.readEvidenceStampFor(rcReader, readMoment),
                "READ_COMMITTED is always stamped at the read moment");

        // no in-JVM commit (the reopened state): commitTimeNano == 0 → the read moment
        final XdStorageCacheRecord reopened = XdStorageCacheRecord.newReadRecord(
                context, context.idField(), entity(6L, "reopened"));
        final XdStorageTransaction reader = mkTx("reader", 300L);
        assertEquals(readMoment, reopened.readEvidenceStampFor(reader, readMoment),
                "a record with no in-JVM commit is stamped at the read moment");
    }
}
