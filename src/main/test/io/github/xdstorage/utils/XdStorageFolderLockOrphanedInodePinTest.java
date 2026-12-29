package io.github.xdstorage.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE ORPHANED-INODE GUARD PIN (task 17 C1, the live finding 2026-12-29): the
 * shutdown/backup hygiene DELETES the lock file — a long-lived holder then owns
 * the OS lock on an ORPHANED inode while the path carries a fresh UNLOCKED file
 * (the senior-java estate: the sidecar held FLOCK on the inode 29753448, the
 * file on disk = 29753454). The next opener's tryLock SUCCEEDS on the new inode
 * — and without this guard the second writer WALKED IN (the live backup opened
 * the live base twice). The guard: after a successful tryLock, a lock file
 * naming a LIVE foreign pid = the takeover refused. A dead pid = the honest
 * takeover (the crashed holder).
 */
@DisplayName("the folder lock: the orphaned-inode takeover refused when the lock file names a live pid")
public class XdStorageFolderLockOrphanedInodePinTest {

    @TempDir
    Path temp;

    @Test
    public void liveForeignPidRefusesTakeover() throws Exception {
        final Path folder = temp.resolve("base");
        Files.createDirectories(folder);
        // THE SCENE: no OS lock holder (the fresh file), but the lock file names
        // pid=1 (the init — alive on every Linux). The tryLock succeeds; the
        // guard must refuse.
        Files.write(folder.resolve(".xdstorage.lock"),
                "pid=1 opened=the-orphaned-inode-scenario".getBytes(StandardCharsets.UTF_8));
        final XdStorageFolderLock.XdStorageInUseException refusal = assertThrows(
                XdStorageFolderLock.XdStorageInUseException.class,
                () -> XdStorageFolderLock.acquire(folder.toFile()),
                "the takeover refused while the lock file names a live pid");
        assertTrue(String.valueOf(refusal.getMessage()).contains("switched"),
                "the refusal names the inode-switch shape");
    }

    @Test
    public void deadPidAllowsHonestTakeover() throws Exception {
        final Path folder = temp.resolve("base-dead");
        Files.createDirectories(folder);
        // the crashed holder: the pid = not alive — the takeover = the honest path
        Files.write(folder.resolve(".xdstorage.lock"),
                "pid=2147483646 opened=the-crashed-holder".getBytes(StandardCharsets.UTF_8));
        final XdStorageFolderLock lock = XdStorageFolderLock.acquire(folder.toFile());
        try {
            assertTrue(Files.exists(folder.resolve(".xdstorage.lock")),
                    "the lock file rewritten by the honest takeover");
        } finally {
            lock.close();
        }
    }
}
