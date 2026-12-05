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

package io.github.xdstorage.performance;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JOURNALAPPEND (docs/tasks/2.2.0/24) pins: the append-path metadata cache must not
 * change the crash semantics — the journal file is created and appended exactly as
 * before; the cache answers only "exists/size" between OUR OWN operations. An EXTERNAL
 * deletion from under a live storage is outside the single-writer contract, and its
 * degradation is the LOUD refusal: the next commit fails (the primed append opens
 * WITHOUT the create option — NoSuchFileException), and the journal is NOT silently
 * recreated (the file stays absent after the failed commit).
 */
@DisplayName("JOURNALAPPEND: кэш аппенда — создание/аппенд как раньше; внешнее удаление = громкий отказ")
public class XdStorageJournalAppendCachePinTest {

    @TempDir
    Path folder;

    private static Path journalOf(final Path storageFolder) throws Exception {
        try (Stream<Path> walk = Files.walk(storageFolder.resolve("data"))) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith("-journal.yaml"))
                    .findFirst().orElse(null);
        }
    }

    @Test
    @DisplayName("аппенд создаёт журнал и пишет ровно как раньше (кэш не меняет семантику)")
    public void appendStillCreatesAndWrites_TheCacheChangesNothing() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("jna-1-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity e = new BinFeasEntity("pin-1", 1);
            e.setName("first");
            storage.save(e, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // the journal survived the shutdown checkpoint (may be checkpointed away — the
        // base carries the state); a NEW commit on the reopened storage must append fine
        IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("jna-2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
            final BinFeasEntity e = new BinFeasEntity("pin-2", 2);
            e.setName("second");
            reopened.save(e, tx);
            reopened.commitTransaction(tx);   // must NOT fail — the cache served the primed append
        } finally {
            reopened.shutdown();
        }
        final BinFeasEntity check = loadAfter(db, "pin-2");
        assertEquals("second", check.getName(), "the appended record replayed at reopen");
    }

    @Test
    @DisplayName("внешнее удаление журнала под живым хранилищем: следующий коммит = ГРОМКИЙ отказ, файл НЕ пересоздан")
    public void externalDeletionOfTheJournal_TheNextCommitRefusesLoudly_NoSilentRecreate() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("jna-3-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity e = new BinFeasEntity("pin-3", 3);
            e.setName("before");
            storage.save(e, tx);
            storage.commitTransaction(tx);
            final Path journal = journalOf(db);
            assertTrue(journal != null && Files.exists(journal), "the journal exists after a commit");

            // THE EXTERNAL DELETION (outside the single-writer contract)
            Files.delete(journal);

            final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            final BinFeasEntity e2 = new BinFeasEntity("pin-4", 4);
            e2.setName("after");
            storage.save(e2, tx2);
            assertThrows(Exception.class, () -> storage.commitTransaction(tx2),
                    "the commit after the external journal deletion must fail LOUDLY"
                            + " (the primed append opens without the create option)");
            try {
                storage.rollbackTransaction(tx2);
            } catch (final Exception alreadyFailed) {
                // the commit's loud failure already unwound the transaction
            }
            assertFalse(Files.exists(journal),
                    "the journal must NOT be silently recreated after the loud refusal");
            // and the NEXT commit refuses again (the state stays primed — no recreate)
            final IXdStorageTransaction tx3 = storage.beginTransaction(60_000L);
            final BinFeasEntity e3 = new BinFeasEntity("pin-5", 5);
            e3.setName("after2");
            storage.save(e3, tx3);
            assertThrows(Exception.class, () -> storage.commitTransaction(tx3),
                    "the refusals continue until the storage reopens");
            try {
                storage.rollbackTransaction(tx3);
            } catch (final Exception alreadyFailed) {
                // as above
            }
        } finally {
            storage.shutdown();
        }
    }

    private static BinFeasEntity loadAfter(final Path db, final String id) throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("jna-check-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity loaded = storage.load(BinFeasEntity.class, id, tx);
            storage.commitTransaction(tx);
            return loaded;
        } finally {
            storage.shutdown();
        }
    }
}
