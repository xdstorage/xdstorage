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

package io.github.xdstorage.utils;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * S-3: exclusive cross-process + cross-instance lock over a storage folder, held for the
 * storage's lifetime. Without it two OS processes (or two differently-named storages in one
 * JVM pointing at one folder) silently clobber each other file-by-file: last rename wins,
 * index/data pairs tear.
 *
 * <p>Two layers:</p>
 * <ul>
 *   <li>a static registry keyed by canonical folder path guards the same-JVM case
 *       (POSIX file locks would happily "succeed" twice inside one process);</li>
 *   <li>an OS {@link FileLock} on {@code <folder>/.xdstorage.lock} guards the cross-process
 *       case; the lock file carries the holder's pid + timestamp for diagnosis.</li>
 * </ul>
 */
public final class XdStorageFolderLock implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(XdStorageFolderLock.class);

    /** Name of the lock file placed inside the storage folder ({@code .xdstorage.lock}). */
    public static final String LOCK_FILE_NAME = ".xdstorage.lock";

    /** canonical folder path → held lock (same-JVM guard: POSIX locks do not fail twice in-process). */
    private static final Map<String, XdStorageFolderLock> HELD = new ConcurrentHashMap<>();

    private final Path lockFilePath;
    private final FileChannel channel;
    private final FileLock lock;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private XdStorageFolderLock(final Path lockFilePath, final FileChannel channel, final FileLock lock) {
        this.lockFilePath = lockFilePath;
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Acquires the exclusive lock on {@code folder}. Throws {@link XdStorageInUseException}
     * when the folder is already open — in this JVM (any storage instance) or in another
     * process (holder pid is reported when the lock file carries one).
     *
     * @param folder the storage folder to lock; created when absent
     * @return the held lock; keep it open for the storage's lifetime and {@link #close()} it on shutdown
     * @throws IOException when the folder cannot be created or the lock file cannot be opened/written
     * @throws XdStorageInUseException when the folder is already locked in this JVM or by another process
     */
    public static XdStorageFolderLock acquire(final File folder) throws IOException {
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException("storage folder " + folder + " does not exist and cannot be created");
        }
        final String canonical = folder.getCanonicalPath();

        final XdStorageFolderLock placeholderHeld = HELD.putIfAbsent(canonical, DUMMY);
        if (placeholderHeld != null && placeholderHeld != DUMMY) {
            throw new XdStorageInUseException("storage folder " + canonical
                    + " is already opened in this JVM (another storage instance holds it)");
        }

        final Path lockFilePath = new File(canonical, LOCK_FILE_NAME).toPath();
        FileChannel channel = null;
        try {
            // THE WINDOWS DELETE-PENDING RETRY (the C1 research 2026-12-29): the
            // shutdown/backup hygiene deletes the lock file — on Windows the
            // deletion = PENDING until every handle closes, and the recreate in
            // that window = AccessDeniedException (the KAFKA-13334 family; the
            // FILE_SHARE_DELETE = the java.nio default since JDK 19 — the
            // JDK-6607535). The retry = 3 × 150ms: the pending resolves with the
            // closers.
            int openAttempts = 0;
            while (true) {
                try {
                    channel = FileChannel.open(lockFilePath,
                            StandardOpenOption.CREATE, StandardOpenOption.READ,
                            StandardOpenOption.WRITE);
                    break;
                } catch (final java.nio.file.AccessDeniedException pendingDelete) {
                    openAttempts++;
                    if (openAttempts >= 3) {
                        throw pendingDelete;
                    }
                    try {
                        Thread.sleep(150L);
                    } catch (final InterruptedException retrySleep) {
                        Thread.currentThread().interrupt();
                        throw pendingDelete;
                    }
                }
            }
            final FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (final OverlappingFileLockException e) {
                throw new XdStorageInUseException("storage folder " + canonical
                        + " is already locked by this JVM (lock file " + lockFilePath + ")");
            }
            if (lock == null) {
                throw new XdStorageInUseException("storage folder " + canonical
                        + " is locked by another process" + holderDescription(lockFilePath)
                        + " — opening it concurrently corrupts the database; close the other storage first");
            }
            // THE ORPHANED-INODE GUARD: the OS lock = taken on the fresh file,
            // but ANOTHER process may hold the ORPHANED inode (the deleted
            // original) — validate before declaring the ownership
            validateNoLiveHolder(lockFilePath, " (deleted)", currentPid());
            writeHolderInfo(channel);

            final XdStorageFolderLock result = new XdStorageFolderLock(lockFilePath, channel, lock);
            // replace the reservation placeholder with the real lock; if another thread snuck in
            // between (only possible on the placeholder==DUMMY window), bail out cleanly
            if (!HELD.replace(canonical, DUMMY, result)) {
                result.closeInternal();
                throw new XdStorageInUseException("storage folder " + canonical
                        + " is already opened in this JVM (another storage instance holds it)");
            }
            return result;
        } catch (final IOException | RuntimeException e) {
            if (channel != null)
                channel.close();
            HELD.remove(canonical, DUMMY);
            throw e;
        }
    }

    private static void writeHolderInfo(final FileChannel channel) throws IOException {
        final String info = "pid=" + currentPid() + " opened=" + new java.util.Date()
                + " thread=" + Thread.currentThread().getName() + System.lineSeparator();
        channel.truncate(0);
        channel.write(java.nio.ByteBuffer.wrap(info.getBytes(StandardCharsets.UTF_8)));
        channel.force(false);
    }

    /** Java-8-safe pid (library bytecode stays 1.8-compatible; ProcessHandle is 9+). */
    private static String currentPid() {
        try {
            final String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName(); // "pid@host"
            final int at = name.indexOf('@');
            return at > 0 ? name.substring(0, at) : name;
        } catch (final Throwable t) {
            return "unknown";
        }
    }

    /** The /proc liveness WITH the zombie semantics: the entry exists AND the
     *  state ≠ Z (a zombie = the fds closed, the locks released = dead for the
     *  lock purposes). The missing entry = dead. The non-Linux = false (the
     *  guard degrades — see the acquire javadoc). */
    private static boolean pidProcessAlive(final String pidToken) {
        try {
            final String content = new String(Files.readAllBytes(
                    java.nio.file.Paths.get("/proc", pidToken, "stat")),
                    StandardCharsets.UTF_8);
            final int closeParen = content.lastIndexOf(')');
            final String afterComm = closeParen < 0 ? ""
                    : content.substring(closeParen + 1).trim();
            return !afterComm.isEmpty() && afterComm.charAt(0) != 'Z';
        } catch (final java.io.IOException unreadable) {
            return false;
        }
    }

    /** THE ACTIVE LOCK HOLDER CHECK — the composite (the live debugging
     *  2026-12-29): the pid ALIVE + the LOCK FILE open as its fd (the deleted
     *  original = the orphaned-inode shape, the "(deleted)" suffix tolerated)
     *  + a WRITE flock ON THAT FD'S INODE (the /proc/locks = the kernel truth).
     *  Each condition excludes the false positive: the killed-but-unreaped
     *  zombie = the fds closed (1 fails); the graceful-release linger = the
     *  lock gone (3 fails); the pid holding ANOTHER folder's flock = the inode
     *  differs (3 fails). The all-three = the second writer = refuse. */
    private static boolean activeLockHolder(final String pidToken,
            final Path lockFilePath) {
        if (!pidProcessAlive(pidToken)) {
            return false;
        }
        final java.io.File[] fds =
                new java.io.File("/proc/" + pidToken + "/fd").listFiles();
        if (fds == null) {
            return false;
        }
        final String wanted = lockFilePath.toString();
        final java.util.Set<Long> inodes = new java.util.HashSet<>();
        for (final java.io.File fd : fds) {
            try {
                final String target = java.nio.file.Files.readSymbolicLink(
                        fd.toPath()).toString();
                if (target.equals(wanted) || target.equals(wanted + " (deleted)")) {
                    try {
                        inodes.add((Long) java.nio.file.Files.getAttribute(
                                fd.toPath(), "unix:ino"));
                    } catch (final Exception attributeIgnored) {
                        // the attribute unavailable — continue
                    }
                }
            } catch (final java.io.IOException vanished) {
                // the fd closed between the list and the read — continue
            }
        }
        if (inodes.isEmpty()) {
            return false;
        }
        try {
            for (final String line : Files.readAllLines(
                    java.nio.file.Paths.get("/proc", "locks"))) {
                final String[] parts = line.trim().split("\\s+");
                if (parts.length >= 6 && "WRITE".equals(parts[3])
                        && pidToken.equals(parts[4])) {
                    final String devInode = parts[5];
                    final int colon = devInode.lastIndexOf(':');
                    final long ino = colon >= 0
                            ? Long.parseLong(devInode.substring(colon + 1)) : -1;
                    if (inodes.contains(ino)) {
                        return true;
                    }
                }
            }
        } catch (final java.io.IOException unreadable) {
            return false;
        }
        return false;
    }

    /** THE ORPHANED-INODE GUARD (task 17 C1, the live finding 2026-12-29): the
     *  lock-file hygiene deletes the file — a long-lived holder then owns the
     *  OS lock on an ORPHANED inode while the path carries a fresh UNLOCKED
     *  file (the senior-java estate: the sidecar FLOCK = the inode 29753448,
     *  the disk file = 29753454). The next opener's tryLock SUCCEEDS on the
     *  new inode — and without this guard the second writer WALKED IN (the
     *  live backup opened the live base twice).
     *
     *  THE SIGNAL = the DIRECT fd scan: another process holds an fd NAMING
     *  this lock file with the "(deleted)" suffix = the holder of the
     *  orphaned inode. THE REFINEMENTS (the reliability-suite drills of
     *  2026-12-29): the pid-alive alone = the false positive (the killed-but-
     *  unreaped zombie has the /proc entry; the lock-released linger has the
     *  live pid); the pid+flock-by-pid = the false positive (a holder of
     *  ANOTHER folder's flock matches); the lock-file CONTENT = blind (the
     *  recreated file = empty — the pid = unreadable exactly at the critical
     *  moment). THE DEAD-PID / no-holder takeover = the honest path (the
     *  crashed holder = the standard shape). */
    private static void validateNoLiveHolder(final Path lockFilePath,
            final String deletedSuffix, final String myPid) {
        final java.io.File proc = new java.io.File("/proc");
        final java.io.File[] pidDirs = proc.listFiles(file ->
                file.getName().chars().allMatch(Character::isDigit)
                        && !file.getName().equals(myPid));
        if (pidDirs == null) {
            return;   // the non-Linux or the unreadable /proc — the guard degraded
        }
        for (final java.io.File pidDir : pidDirs) {
            final java.io.File[] fds = new java.io.File(pidDir, "fd").listFiles();
            if (fds == null) {
                continue;   // the kernel threads / the unreadable
            }
            for (final java.io.File fd : fds) {
                try {
                    final String target = java.nio.file.Files.readSymbolicLink(
                            fd.toPath()).toString();
                    // THE DELETED-ONLY SIGNAL: the fd on the LIVE file = the
                    // harmless shapes (the release linger, the concurrent reader
                    // mount) — my tryLock already succeeded on it, so the OS says
                    // nobody locks the current inode. THE ORPHAN = the fd on the
                    // DELETED original (the suffix = the kernel's marker).
                    if (target.equals(lockFilePath.toString() + deletedSuffix)) {
                        throw new XdStorageInUseException("storage folder lock was"
                                + " switched under a LIVE holder (pid=" + pidDir.getName()
                                + ", fd=" + fd.getName() + " → " + target
                                + ") — the lock file was deleted and recreated while"
                                + " the holder runs; a concurrent writer already walked"
                                + " in once. Do NOT open this folder concurrently: shut"
                                + " the holder down first and verify the base");
                    }
                } catch (final java.io.IOException vanished) {
                    // the fd closed between the list and the read — continue
                }
            }
        }
    }

    private static String holderDescription(final Path lockFilePath) {
        try {
            final String content = new String(Files.readAllBytes(lockFilePath), StandardCharsets.UTF_8).trim();
            if (!content.isEmpty())
                return " (lock file says: " + content + ")";
        } catch (final IOException ignored) {
            // unreadable lock file — report without holder details
        }
        return "";
    }

    /** Releases the OS lock and the same-JVM registry entry; idempotent, safe to call from any thread. */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeInternal();
            // remove only OUR entry: by shutdown time HELD still maps this canonical path to this instance
            for (final Map.Entry<String, XdStorageFolderLock> entry : HELD.entrySet()) {
                if (entry.getValue() == this) {
                    HELD.remove(entry.getKey(), this);
                }
            }
        }
    }

    private void closeInternal() {
        try {
            lock.release();
        } catch (final IOException e) {
            log.warn("failed to release folder lock {}: {}", lockFilePath, e.getMessage());
        }
        try {
            channel.close();
        } catch (final IOException e) {
            log.warn("failed to close folder lock channel {}: {}", lockFilePath, e.getMessage());
        }
    }

    /** Thrown (unchecked) when the storage folder is already locked — the provider API cannot add checked exceptions
     * without breaking compat. */
    public static final class XdStorageInUseException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /**
         * Creates the in-use error with a diagnostic message.
         *
         * @param message the human-readable description of who holds the folder and why the open failed
         */
        public XdStorageInUseException(final String message) {
            super(message);
        }
    }

    /** reservation placeholder so a half-acquired lock still blocks concurrent acquirers */
    private static final XdStorageFolderLock DUMMY = new XdStorageFolderLock(null, null, null);
}
