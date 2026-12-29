package io.github.xdstorage.reliability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import io.github.xdstorage.utils.XdStorageFolderLock;
import static io.github.xdstorage.utils.XdStorageFolderLock.LOCK_FILE_NAME;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE ORPHANED-INODE LOCK PIN (task 17 C1, the live finding 2026-12-29): the
 * lock-file hygiene deletes the file — a long-lived holder then owns the OS
 * lock on an ORPHANED inode while the path carries a fresh UNLOCKED file (the
 * senior-java estate: the sidecar FLOCK = the inode 29753448, the disk file =
 * 29753454). The next opener's tryLock SUCCEEDS on the new inode — and without
 * the composite guard the second writer WALKED IN (the live backup opened the
 * live base twice). The guard = the three conditions AND: the pid alive + the
 * lock file open as the holder's fd (the deleted original matches) + a WRITE
 * flock on that fd's inode (the /proc/locks = the kernel truth). The dead-pid
 * takeover = the honest path.
 */
@DisplayName("the orphaned-inode takeover refused; the dead-pid takeover allowed (Linux — the /proc semantics)")
@EnabledOnOs(OS.LINUX)
public class XdStorageOrphanedInodeLockPinTest {

    @TempDir
    Path root;

    @Test
    public void orphanedInodeSwitchUnderLiveHolder_RefusesTakeover() throws Exception {
        final Path folder = root.resolve("orphan");
        final Path ready = root.resolve("orphan-ready");
        final Path trigger = root.resolve("orphan-trigger");
        final Process holder = XdStorageOutlivingLockMain.hold(folder, ready, trigger, 0L);
        try {
            // THE INODE SWITCH: the holder's lock file deleted + recreated (the
            // live shape: the hygiene deleted it, the next opener recreated it).
            // The holder = alive, its fd = the deleted original, its flock = the
            // deleted inode — the composite = all three true.
            Files.delete(folder.resolve(LOCK_FILE_NAME));
            Files.write(folder.resolve(LOCK_FILE_NAME),
                    new byte[0]);
            final XdStorageFolderLock.XdStorageInUseException refusal =
                    assertThrows(XdStorageFolderLock.XdStorageInUseException.class,
                            () -> XdStorageFolderLock.acquire(folder.toFile()),
                            "the takeover refused while the holder owns the orphaned"
                                    + " inode");
            assertTrue(String.valueOf(refusal.getMessage()).contains("switched"),
                    "the refusal names the inode-switch shape");
        } finally {
            holder.destroyForcibly();
            holder.waitFor(30L, TimeUnit.SECONDS);
        }
    }

    @Test
    public void staleLockFileOfDeadProcess_AllowsHonestTakeover() throws Exception {
        final Path folder = root.resolve("stale");
        Files.createDirectories(folder);
        // the crashed holder: the pid = not alive — the takeover = the honest path
        Files.write(folder.resolve(LOCK_FILE_NAME),
                "pid=2147483646 opened=Thu Jan 01 00:00:00 MSK 1970 thread=crash-child"
                        .getBytes(StandardCharsets.UTF_8));
        final XdStorageFolderLock lock = XdStorageFolderLock.acquire(folder.toFile());
        try {
            assertTrue(Files.exists(folder.resolve(LOCK_FILE_NAME)),
                    "the lock file rewritten by the honest takeover");
        } finally {
            lock.close();
        }
    }
}
