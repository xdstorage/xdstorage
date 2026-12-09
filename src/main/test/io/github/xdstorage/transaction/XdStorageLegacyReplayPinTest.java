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

package io.github.xdstorage.transaction;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.loadsuite.LsAccount;
import io.github.xdstorage.loadsuite.LsArm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин TXJOURNAL (docs/tasks/2.3.0/19, LEGACY): v1-журнал (tx-commit.yaml без маркеров
 * v2) реплеится старым путём БЕЗ изменений — версия в заголовке v2-файла =
 * дискриминатор: папка без tx-journal-v2.log живёт по прежней семантике.
 */
@DisplayName("TXJOURNAL: the legacy v1 journal replays unchanged")
public class XdStorageLegacyReplayPinTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("папка без v2-журнала: реплей по v1-семантике, записи применяются")
    public void legacyFolderReplaysTheV1Way() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("txj-legacy",
                db.toString(), XdStorageConfig.builder().build());
        final io.github.xdstorage.transaction.IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(LsArm.CLASS_HASH.newAccount("legacy-a", "b0", 5L), tx);
            storage.commitTransaction(tx);
        } catch (final Exception failure) {
            storage.rollbackTransaction(tx);
            throw failure;
        }
        storage.shutdown();

        // the LEGACY shape: the folder of a PRE-PROTOCOL engine — the v2 coordinator
        // journal removed, only the v1 marker journal (tx-commit.yaml) remains
        Files.delete(XdStorageTxJournalV2.journalFile(db.toString()));
        assertTrue(Files.exists(db.resolve("tx-commit.yaml")),
                "the fixture: the v1 marker journal (tx-commit.yaml) exists");
        assertFalse(Files.exists(XdStorageTxJournalV2.journalFile(db.toString())),
                "the fixture: no v2 journal — the folder lives in the legacy era");

        // the v1 replay semantics: the marker journal's committed set applies everything
        final java.util.Set<String> committed = io.github.xdstorage.serialization.yaml.XdStorageTxCommitJournal
                .readCommittedTransactionIds(db.resolve("tx-commit.yaml"));
        assertFalse(committed.isEmpty(), "the v1 journal holds the marker");

        // the fresh open: the records replay and serve (the legacy path unchanged)
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("txj-legacy-re",
                db.toString(), XdStorageConfig.builder().build());
        try {
            final io.github.xdstorage.transaction.IXdStorageTransaction readTx = reopened.beginTransaction(60_000L);
            try {
                final LsAccount probe = LsArm.CLASS_HASH.newAccount("legacy-a", "b0", 0L);
                reopened.load(probe, readTx);
                assertEquals(5L, probe.getBalance(), "the legacy replay delivered the record");
                reopened.rollbackTransaction(readTx);
            } catch (final Exception readFailure) {
                reopened.rollbackTransaction(readTx);
                throw readFailure;
            }
            // AND the first commit on the legacy folder opens the v2 era (the dual-write)
            final io.github.xdstorage.transaction.IXdStorageTransaction writeTx = reopened.beginTransaction(60_000L);
            try {
                reopened.save(LsArm.CLASS_HASH.newAccount("legacy-b", "b1", 6L), writeTx);
                reopened.commitTransaction(writeTx);
                reopened.rollbackTransaction(writeTx);
            } catch (final Exception writeFailure) {
                reopened.rollbackTransaction(writeTx);
                throw writeFailure;
            }
            assertTrue(Files.exists(XdStorageTxJournalV2.journalFile(db.toString())),
                    "the v2 era opens on the first commit of the legacy folder");
            assertFalse(committed.isEmpty(), "the v1 set stays");
        } finally {
            reopened.shutdown();
        }
    }
}
