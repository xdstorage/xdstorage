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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин TXJOURNAL (docs/tasks/2.3.0/19, W-4c): фолд tx-журнала никогда не заходит за
 * последний COMMITTED — committing-хвост (BEGIN/ENTRY без F/C) ПЕРЕЖИВАЕТ фолд.
 */
@DisplayName("TXJOURNAL: the checkpoint fold never crosses the last COMMITTED")
public class XdStorageCheckpointFoldBoundPinTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("committed-записи сфолдены, committing-хвост пережил фолд")
    public void theFoldKeepsTheCommittingTail() throws Exception {
        final Path journal = temp.resolve("tx-journal-v2.log");
        final StringBuilder content = new StringBuilder("XDJ v2\r\n");
        // tx 1: fully committed (serial 100)
        content.append("B 100 tx-folded\r\n");
        content.append("E tx-folded data/res-a\r\n");
        content.append("F tx-folded\r\n");
        content.append("C 100 tx-folded\r\n");
        // tx 2: committing (the entries streamed, no EOF/C — the live tail)
        content.append("B 200 tx-live\r\n");
        content.append("E tx-live data/res-b\r\n");
        Files.write(journal, content.toString().getBytes(StandardCharsets.UTF_8));

        final int removed = XdStorageTxJournalV2.foldPastCommitted(journal, Long.MAX_VALUE);

        assertTrue(removed >= 3, "the committed transaction's records folded: " + removed);
        final String after = new String(Files.readAllBytes(journal), StandardCharsets.UTF_8);
        assertTrue(after.contains("B 200 tx-live"), "the committing BEGIN survived the fold");
        assertTrue(after.contains("E tx-live data/res-b"), "the committing ENTRY survived the fold");
        assertTrue(!after.contains("tx-folded"),
                "the folded transaction's records are gone; the file: " + after);

        // the classification after the fold: the live tail is still COMMITTING
        final XdStorageTxJournalV2.Snapshot snapshot = XdStorageTxJournalV2.readStates(journal);
        assertEquals(1, snapshot.transactions.size());
        assertEquals(XdStorageTxJournalV2.TxState.COMMITTING,
                snapshot.transactions.get("tx-live").state);
        assertTrue(snapshot.committedTransactionIds.isEmpty(),
                "the folded transactions are no longer in the committed set");
    }
}
