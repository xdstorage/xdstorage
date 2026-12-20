package io.github.xdstorage.transaction;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 77 READWRITES (docs/tasks/2.3.0/77-readmode-journal-writes.md), variant A
 * (the owner's call): THE READ-ONLY MOUNT NEVER WRITES. The real user's
 * report: the mount without --write at the FIRST open after the writer closes
 * rewrote tx-commit.yaml and journal/tx-journal-v2.log (the first-open
 * recovery persists: the compaction, the v2 fold, the marker creation) —
 * and two concurrent first-readers could race the same journals. Now the
 * read-only mount classifies the recovery IN MEMORY: the open-time writes
 * (the marker creation, the discard sweep, the v1 compaction, the v2 fold,
 * the per-resource checkpoint/settlement) are the first WRITER open's work.
 * The pin: the writer commits and leaves the journals un-compacted; the
 * read-only mount opens, serves the recovered data, closes — every journal
 * file stays byte-identical; the writer's open compacts as before.
 */
@DisplayName("77 READWRITES: the read-only mount's recovery writes nothing")
public class XdStorageReadOnlyReplayPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Note {
        @XdStorageObjectId
        private Long id;
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    private static byte[] readOrNull(final Path file) throws Exception {
        return Files.exists(file) ? Files.readAllBytes(file) : null;
    }

    @Test
    @DisplayName("the writer's journals survive the read-only mount byte-identical; the writer's open folds")
    public void readOnlyMountWritesNothing() throws Exception {
        final Path folder = temp.resolve("base");

        // THE WRITER: three transactions committed — the coordinator journals hold
        // the records; the graceful shutdown folds the RESOURCE journals, the
        // coordinator journals (tx-commit.yaml + tx-journal-v2.log) compact at the
        // NEXT open — the exact state the real user's reader met
        final IXdFileStorage writer = XdStorageProvider.newOrGetFileStorage(
                "rw-writer", folder.toString(), 128, FilesFormat.YAML);
        try {
            for (int i = 0; i < 3; i++) {
                final IXdStorageTransaction tx = writer.beginTransaction(60_000L);
                final Note n = new Note();
                n.setBody("note " + i);
                writer.save(n, tx);
                writer.commitTransaction(tx);
            }
        } finally {
            writer.shutdown();
        }

        final Path commitJournal = folder.resolve("tx-commit.yaml");
        final Path v2Journal = folder.resolve("journal").resolve("tx-journal-v2.log");
        final byte[] commitBefore = readOrNull(commitJournal);
        final byte[] v2Before = readOrNull(v2Journal);
        assertTrue(commitBefore != null, "the coordinator journal exists after the commits");

        // THE READ-ONLY MOUNT: opens over the un-compacted journals, serves the
        // recovered data, closes — the journals stay BYTE-IDENTICAL
        final IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage(
                "rw-mount", folder.toString(),
                XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true).build());
        try {
            final IXdStorageTransaction rtx = mount.beginTransaction(60_000L);
            assertEquals(3, mount.load(Note.class, rtx).size(),
                    "the mount serves the recovered records (the in-memory replay)");
            mount.rollbackTransaction(rtx);
        } finally {
            mount.shutdown();
        }
        assertTrue(java.util.Arrays.equals(commitBefore, readOrNull(commitJournal)),
                "tx-commit.yaml byte-identical after the read-only mount");
        assertTrue(java.util.Arrays.equals(v2Before, readOrNull(v2Journal)),
                "tx-journal-v2.log byte-identical after the read-only mount");

        // THE SECOND MOUNT: still no writes (the user's observation preserved)
        final IXdFileStorage mount2 = XdStorageProvider.newOrGetFileStorage(
                "rw-mount-2", folder.toString(),
                XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true).build());
        try {
            final IXdStorageTransaction rtx = mount2.beginTransaction(60_000L);
            assertEquals(3, mount2.load(Note.class, rtx).size());
            mount2.rollbackTransaction(rtx);
        } finally {
            mount2.shutdown();
        }
        assertTrue(java.util.Arrays.equals(commitBefore, readOrNull(commitJournal)),
                "the second mount keeps the journals untouched too");

        // THE WRITER'S OPEN: the compaction/fold = its work again
        final IXdFileStorage writer2 = XdStorageProvider.newOrGetFileStorage(
                "rw-writer-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction rtx = writer2.beginTransaction(60_000L);
            assertEquals(3, writer2.load(Note.class, rtx).size(),
                    "the writer's open keeps every record");
            writer2.rollbackTransaction(rtx);
        } finally {
            writer2.shutdown();
        }
    }
}
