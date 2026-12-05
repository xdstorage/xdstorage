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

package io.github.xdstorage.durability;

import io.github.xdstorage.serialization.XdStorageSearchIndexJournalRecord;
import io.github.xdstorage.serialization.search.XdStorageSearchIndexJournal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SRCHJNL (docs/tasks/2.2.0/48): the durability-contract pins. THE HISTORY: the
 * search-index journal never synced in any mode (the lossy window = the file's whole
 * life); since variant (a) the journal honors {@code durableWrites} — the durable
 * append fsyncs BEFORE returning.
 *
 * <p>THE KILL PIN uses a separate child process and {@code Runtime.halt()} right after
 * the durable append: an in-JVM assert cannot observe the fsync, but the halt AFTER a
 * COMPLETED append proves the kill-safety half of the contract — the bytes are on disk
 * (the OS page cache holds the unbuffered write) and the journal is NOT empty and IS
 * replayable after the hardest restart the process can suffer. The fsync half (the
 * power-loss safety) is unverifiable in-JVM by construction — it is asserted by the
 * wire audit (the sync call on the durable path) and stated in the EMBEDDING matrix.</p>
 */
@DisplayName("SRCHJNL: durableWrites-контракт — kill после durable-аппенда → журнал не пуст и восстанавливается")
public class XdStorageSearchJournalDurabilityPinTest {

    @TempDir
    Path folder;

    /** The child: performs the DURABLE append, then halts (the closest to kill -9). */
    public static final class DurableAppendChild {
        public static void main(final String[] args) throws Exception {
            final Path journal = java.nio.file.Paths.get(args[0]);
            final List<XdStorageSearchIndexJournalRecord> records = Collections.singletonList(
                    new XdStorageSearchIndexJournalRecord(1, "tree-1", "ADDKEY", "the pinned key", "obj-1"));
            XdStorageSearchIndexJournal.append(journal, 1, records, true);
            Runtime.getRuntime().halt(0);   // the kill: no cleanup, no shutdown hooks
        }
    }

    @Test
    @DisplayName("КИЛЛ-ПИН: child halt сразу после durable-аппенда → файл не пуст, replay восстанавливает")
    public void killAfterDurableAppend_TheJournalIsNotEmptyAndReplayable() throws Exception {
        final Path journal = folder.resolve("tree-1").resolve("search-journal.yaml");
        Files.createDirectories(journal.getParent());

        // the child performs the durable append and halts immediately (the kill -9 analog)
        final String javaBin = System.getProperty("java.home") + java.io.File.separator + "bin"
                + java.io.File.separator + "java";
        final String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        final Process child = new ProcessBuilder(javaBin, "-cp", classpath,
                DurableAppendChild.class.getName(), journal.toString())
                .redirectErrorStream(true).start();
        assertTrue(child.waitFor(60, TimeUnit.SECONDS), "the child must finish");
        assertEquals(0, child.exitValue(), "the child must exit cleanly after the durable append");

        // THE CONTRACT: after the hardest kill the journal is NOT empty and IS replayable
        assertTrue(Files.exists(journal), "the journal file exists");
        final String content = new String(Files.readAllBytes(journal), StandardCharsets.UTF_8);
        assertTrue(content.contains("the pinned key"), "the appended record is on disk: " + content);
        assertTrue(content.contains("# xdstorage-eof"), "the sentinel survived: " + content);

        final List<XdStorageSearchIndexJournalRecord> replayed =
                XdStorageSearchIndexJournal.readForReplay(journal);
        assertEquals(1, replayed.size(), "the journal replays after the kill");
        assertEquals("the pinned key", replayed.get(0).key, "the replayed record carries the key");
    }

    @Test
    @DisplayName("контракт: durable-аппенд синхронен — append вернулся → байты переданы ОС (behavioral)")
    public void durableAppend_IsSynchronous_BytesTransferredToOs() throws Exception {
        final Path journal = folder.resolve("sync").resolve("search-journal.yaml");
        final List<XdStorageSearchIndexJournalRecord> records = Collections.singletonList(
                new XdStorageSearchIndexJournalRecord(2, "tree-2", "ADDKEY", "sync-check", "obj-2"));
        // the durable append returns only after the flush+sync — the bytes are in the OS
        // by the time the call returns; an immediately-following fresh reader sees them
        XdStorageSearchIndexJournal.append(journal, 2, records, true);
        final String onDisk = new String(Files.readAllBytes(journal), StandardCharsets.UTF_8);
        assertTrue(onDisk.contains("sync-check"), "the durable append's bytes are on the storage");
        assertEquals(1, XdStorageSearchIndexJournal.readForReplay(journal).size(),
                "the replay sees the record");
    }
}
