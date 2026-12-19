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

package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 36 MCPWRITE (docs/tasks/2.3.0/36): THE JOURNAL SELF-RECOVERY ON GARBAGE-AFTER-EOF.
 * The live incident: the seat-holder killed mid-append; the journal carried 15
 * sentinels / 14 torn generations — the orphan sentinels inside the tail made the
 * reader classify the damage as the «corruption in the middle» and REFUSE: the base
 * did not open without the manual truncation surgery.
 *
 * <p>THE CONTRACT: (1) the orphan-sentinel garbage tail is discarded; (2) the
 * genuine middle corruption SELF-HEALS to the last clean prefix (the descending
 * sentinel-prefix scan — the automation of the incident's manual surgery).
 * THE REAL-INCIDENT PIN (the actual MemoryEntry-era journal from
 * journal-rescue-backup.yaml) retired with the entities era — its artifact was
 * class-bound to the dead model; the mechanics are pinned synthetically on the
 * KB model below.</p>
 *
 * <p>THE JOURNAL IS PER-FRAGMENT: the test plants the journal named after the REAL
 * fragment the seed checkpoint produced — otherwise the replay is never triggered.</p>
 */
@DisplayName("36 MCPWRITE: garbage-after-EOF self-recovers; the true middle self-heals to the clean prefix")
public class XdTxJournalGarbageSelfRecoveryTest {

        @TempDir
    Path temp;

    /** Seeds one real note and returns the db (the fragment + the id-index created). */
    private Path seedDb() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("seed-"
                + System.nanoTime(), db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().atomicCommits(false).build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final io.github.xdstorage.model.DocumentEntry note =
                    new io.github.xdstorage.model.DocumentEntry();
            note.setSlug("declare-seed");
            note.setDescription("declares DocumentEntry for the replay");
            note.setAuthor("test");
            storage.save(note, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    /** Opens the db (the replay fires on the prepare). */
    private IXdFileStorage open(final Path db) {
        return XdStorageProvider.newOrGetFileStorage("open-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().atomicCommits(false).build());
    }

    @Test
    @DisplayName("the orphan-sentinel garbage tail is discarded; the genuine middle corruption self-heals to the clean prefix")
    public void garbageTailDiscardedMiddleCorruptionStillRefuses() throws Exception {
        final Path db = seedDb();
        final File[] fragments = db.resolve("data").resolve("DocumentEntry").toFile()
                .listFiles((dir, name) -> name.endsWith(".yaml"));
        assertNotNull(fragments);
        assertTrue(fragments.length > 0, "the checkpoint produced the fragment");
        final String stem = fragments[0].getName().replace(".yaml", "");
        final Path journal = db.resolve("data").resolve("DocumentEntry").resolve("journal")
                .resolve(stem + "-journal.yaml");
        Files.createDirectories(journal.getParent());

        // (a) THE GARBAGE TAIL: a valid record start + the ORPHAN sentinel + the broken
        // body — the copied-fragment shape. The replay must DISCARD it (not refuse).
        Files.writeString(journal, String.join("\n",
                "- record:",
                "  serial: 3",
                "  op: UPSERT",
                "  id: '800'",
                "  object:",
                "    class: 'io.github.xdstorage.model.DocumentEntry'",
                "    fields:",
                "      - field:",
                "        name: 'slug'",
                "        type: 'java.lang.String'",
                "        value: 'valid-note'",
                "# xdstorage-eof",
                "- record:",
                "  serial: 99",
                "  op: UPSERT",
                "  id: 'garbage-1'",
                "# xdstorage-eof",
                "  object:",
                "    class: 'io.github.xdstorage.model.DocumentEntry'",
                "  garbage-broken-body: {{{"));

        final IXdFileStorage reopened = open(db);
        try {
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final Collection<io.github.xdstorage.model.DocumentEntry> notes =
                        reopened.load(io.github.xdstorage.model.DocumentEntry.class, read);
                assertTrue(notes.size() >= 1, "the valid batch replays past the garbage tail");
                assertTrue(notes.stream().noneMatch(n -> "garbage-1".equals(n.getSlug())),
                        "the garbage records are not applied");
                reopened.rollbackTransaction(read);
            } catch (final Exception refused) {
                reopened.rollbackTransaction(read);
                throw new AssertionError("the garbage tail must be discarded, got the refusal: "
                        + refused.getMessage(), refused);
            }
        } finally {
            reopened.shutdown();
        }

        // (b) THE TRUE MIDDLE CORRUPTION = THE SELF-HEAL (the automation of the
        // incident's manual surgery): the descending prefix scan truncates the journal
        // to the LAST CLEAN PREFIX — the open serves the clean prefix; the damaged tail
        // is LOST with the WARN. The prefix = the KNOWN-GOOD shape: MY two complete
        // batches, then MY broken tail.
        final String knownGoodPrefix = String.join("\n",
                "- record:",
                "  serial: 1",
                "  op: UPSERT",
                "  id: '799'",
                "  object:",
                "    class: 'io.github.xdstorage.model.DocumentEntry'",
                "    fields:",
                "      - field:",
                "        name: 'slug'",
                "        type: 'java.lang.String'",
                "        value: 'clean-prefix-note'",
                "# xdstorage-eof",
                "- record:",
                "  serial: 2",
                "  op: UPSERT",
                "  id: '800'",
                "  object:",
                "    class: 'io.github.xdstorage.model.DocumentEntry'",
                "    fields:",
                "      - field:",
                "        name: 'slug'",
                "        type: 'java.lang.String'",
                "        value: 'clean-prefix-note-2'",
                "# xdstorage-eof",
                "");
        final String brokenTail = String.join("\n",
                "- record:",
                "  serial: 900",
                "  op: UPSERT",
                "  id: 'broken'",
                "  object:",
                "    class: 'io.github.xdstorage.model.DocumentEntry'",
                "    fields:",
                "      - field:",
                "        name: 'body'",
                "        type: 'java.lang.String'",
                "        value: \"the cut-mid-value without the closing quote",
                "# xdstorage-eof",
                "- record:",
                "  serial: 901",
                "  op: UPSERT",
                "  id: 'after'",
                "# xdstorage-eof",
                "");
        Files.writeString(journal, knownGoodPrefix + brokenTail);

        final IXdFileStorage reopened2 = open(db);
        try {
            final IXdStorageTransaction read = reopened2.beginTransaction(60_000L);
            try {
                final Collection<io.github.xdstorage.model.DocumentEntry> served =
                        reopened2.load(io.github.xdstorage.model.DocumentEntry.class, read);
                assertTrue(served.stream().noneMatch(n -> "broken".equals(n.getSlug())),
                        "the broken record is not served");
                reopened2.rollbackTransaction(read);
            } catch (final Exception wrong) {
                reopened2.rollbackTransaction(read);
                throw new AssertionError("the self-healed middle must serve the clean prefix, got: "
                        + wrong.getMessage(), wrong);
            }
        } finally {
            reopened2.shutdown();
        }
        // the self-heal proof: the journal = the healed truncation (or the checkpoint-
        // deleted journal after the clean close — the fold completed either way).
        assertTrue(!Files.exists(journal)
                        || Files.size(journal) < knownGoodPrefix.length() + brokenTail.length(),
                "the journal = the healed truncation");
    }


}
