package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MULTIREAD (docs/tasks/2.3.0/28): the read-only mount — the second open of a LIVE base
 * WITHOUT the writer seat. The single-writer contract stands: the writer's exclusive
 * lock is untouched, and the MOUNT = a no-seat, no-open-time-writes, committed-snapshot
 * reader whose mutations refuse loudly. The in-flight (uncommitted) records of the
 * writer stay invisible to the mount — the committed-only guarantee.
 */
@DisplayName("MULTIREAD: read-only mount beside the writer — the reads served, the writes refused, the seat free")
public class XdReadOnlyMountTest {

    @TempDir
    Path folder;

    private IXdFileStorage open(final String name, final boolean mount) {
        final XdStorageConfig config = mount
                ? XdStorageConfig.builder().readOnlyMount(true).build()
                : XdStorageConfig.defaults();
        return XdStorageProvider.newOrGetFileStorage(name, folder.toString(), 128, FilesFormat.YAML, config);
    }

    private static LcAccount account(final String id, final long balance) {
        final LcAccount a = new LcAccount();
        a.setId(id);
        a.setBalance(balance);
        return a;
    }

    @Test
    @DisplayName("the mount opens beside the writer, reads the committed state, refuses every write; "
            + "the writer's in-flight transaction stays invisible")
    public void theMountReadsALiveBaseAndRefusesWrites() throws Exception {
        final IXdFileStorage writer = open("mr-writer", false);
        try {
            final IXdStorageTransaction tx = writer.beginTransaction(60_000L);
            writer.save(account("a1", 100), tx);
            writer.save(account("a2", 200), tx);
            writer.commitTransaction(tx);

            // THE MOUNT: the second open of the SAME folder — before MULTIREAD the lock
            // refuses any second open; with the flag it opens WITHOUT touching the seat
            final IXdFileStorage mount = open("mr-mount", true);
            try {
                final IXdStorageTransaction read = mount.beginTransaction(60_000L);
                assertEquals(2, mount.load(LcAccount.class, read).size(),
                        "the mount reads the committed state");

                // the writer's IN-FLIGHT (uncommitted) record stays invisible to the mount
                final IXdStorageTransaction wtx = writer.beginTransaction(60_000L);
                writer.save(account("a3", 300), wtx);
                assertEquals(2, mount.load(LcAccount.class, read).size(),
                        "the mount never sees an uncommitted record");
                writer.rollbackTransaction(wtx);

                // THE MOUNT'S OWN WRITES refuse loudly — the writes belong to the writer process
                final io.github.xdstorage.exceptions.XdStorageException saveRefused = assertThrows(
                        io.github.xdstorage.exceptions.XdStorageException.class,
                        () -> {
                            final IXdStorageTransaction mtx = mount.beginTransaction(60_000L);
                            mount.save(account("hack", 1), mtx);
                        });
                assertTrue(saveRefused.getMessage().contains("read-only"),
                        "the refusal names the mount: " + saveRefused.getMessage());

                final io.github.xdstorage.exceptions.XdStorageException updateRefused = assertThrows(
                        io.github.xdstorage.exceptions.XdStorageException.class,
                        () -> {
                            final IXdStorageTransaction mtx = mount.beginTransaction(60_000L);
                            final LcAccount existing = mount.load(LcAccount.class, "a1", mtx);
                            existing.setBalance(1);
                            mount.update(existing, mtx);
                        });
                assertTrue(updateRefused.getMessage().contains("read-only"),
                        updateRefused.getMessage());

                final io.github.xdstorage.exceptions.XdStorageException deleteRefused = assertThrows(
                        io.github.xdstorage.exceptions.XdStorageException.class,
                        () -> {
                            final IXdStorageTransaction mtx = mount.beginTransaction(60_000L);
                            final LcAccount existing = mount.load(LcAccount.class, "a1", mtx);
                            mount.delete(existing, mtx);
                        });
                assertTrue(deleteRefused.getMessage().contains("read-only"),
                        deleteRefused.getMessage());
            } finally {
                mount.shutdown();
            }

            // the writer keeps working after the mount came and went
            final IXdStorageTransaction tx2 = writer.beginTransaction(60_000L);
            writer.save(account("a4", 400), tx2);
            writer.commitTransaction(tx2);
            final IXdStorageTransaction check = writer.beginTransaction(60_000L);
            assertEquals(3, writer.load(LcAccount.class, check).size());
        } finally {
            writer.shutdown();
        }
    }

    @Test
    @DisplayName("without the flag the second open still refuses — the single-writer guard stands")
    public void theGuardStandsWithoutTheFlag() {
        final IXdFileStorage first = open("mr-guard-a", false);
        try {
            final RuntimeException second = assertThrows(RuntimeException.class,
                    () -> open("mr-guard-b", false));
            assertTrue(second.getMessage().contains("lock") || second.getMessage().contains("already")
                    || second.getMessage().contains("in use"),
                    "the second seat-holder refusal: " + second.getMessage());
        } finally {
            first.shutdown();
        }
    }
}
