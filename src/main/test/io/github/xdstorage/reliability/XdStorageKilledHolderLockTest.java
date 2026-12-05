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

package io.github.xdstorage.reliability;

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageFolderLock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The folder lock of a killed process and the crash fixture's wait for it (the fifth run of
 * the Windows leg, docs/tasks/2.2.0/04; FLAKY.md, 2026-11-28). Windows releases a terminated
 * process's locks after its process object is signaled: {@code waitFor} returns while the
 * lock can still be held, and the open that comes next is refused — "locked by another
 * process" with no process behind it. The crash fixture waits the lock out before any folder
 * is reopened ({@link XdStorageCrashedStorages#awaitLocksReleased}).
 *
 * <p>What is forced and what is not. The kernel's window cannot be forced. What can is its
 * consequence for the fixture — a lock still held when the kill returns: another process holds
 * a folder past the kill ({@link XdStorageOutlivingLockMain}), and the fixture must not
 * return before that lock is free. That emulation is red on any OS when the wait is gone and
 * green with it; the real kill is pinned as well, and there the red is Windows's to produce
 * (by the POSIX lock semantics the lock dies with the process, so on Linux that pin cannot go
 * red). The rest pins the wait itself — held, released, mixed, absent — against the engine's
 * own lock, and the two facts the reopen after a crash rests on.</p>
 */
@DisplayName("Лок убитого процесса переживает kill: ожидание crash-фикстуры закреплено")
public class XdStorageKilledHolderLockTest {

    /** Short enough to keep the suite quick, long enough for a few probe rounds. */
    private static final long SHORT_DEADLINE_MILLIS = 200L;

    /** A wait with this deadline can only return if it polls: it is never waited out here. */
    private static final long LONG_DEADLINE_MILLIS = 60_000L;

    /**
     * How long the emulated lock outlives the kill. The kill and the reopen that would follow
     * it take a few milliseconds, on a loaded runner a few hundred: this leaves more than a
     * second of margin either way, and a quarter of the fixture's own deadline.
     */
    private static final long LINGER_MILLIS = 1_500L;

    @TempDir
    static Path root;

    @Test
    @DisplayName("Пока лок занят, ожидание не возвращается раньше дедлайна и срывается громко, называя файл")
    public void whileALockIsHeld_TheWaitFailsAtItsDeadline_NamingTheLock() throws Exception {
        final Path lockFile = lockFileOf("held");
        final IXdFileStorage holder = open("held");
        try {
            final long started = System.nanoTime();
            final AssertionFailedError refusal = assertThrows(AssertionFailedError.class,
                    () -> XdStorageCrashedStorages.awaitLocksReleased(
                            Collections.singletonList(lockFile), SHORT_DEADLINE_MILLIS),
                    "a held lock must not be waited out silently: the wait has to give up loudly");
            final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            assertTrue(elapsedMillis >= SHORT_DEADLINE_MILLIS,
                    "the wait gave up before its deadline: " + elapsedMillis + " ms of "
                            + SHORT_DEADLINE_MILLIS);
            assertTrue(refusal.getMessage().contains(lockFile.toString()),
                    "the failure must name the lock that stayed held: " + refusal.getMessage());
        } finally {
            holder.shutdown();
        }
    }

    @Test
    @DisplayName("Лок освободился посреди ожидания: ожидание возвращается вслед за этим, не дожидаясь дедлайна")
    public void releasedMidWait_TheWaitReturnsLongBeforeItsDeadline() throws Exception {
        final Path lockFile = lockFileOf("released-mid-wait");
        final IXdFileStorage holder = open("released-mid-wait");
        final CountDownLatch returned = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread waiter = new Thread(() -> {
            try {
                XdStorageCrashedStorages.awaitLocksReleased(Collections.singletonList(lockFile),
                        LONG_DEADLINE_MILLIS);
            } catch (final Throwable t) {
                failure.set(t);
            } finally {
                returned.countDown();
            }
        }, "the-lock-wait");
        waiter.setDaemon(true);
        boolean released = false;
        try {
            waiter.start();
            assertFalse(returned.await(500L, TimeUnit.MILLISECONDS),
                    "the wait returned while the lock was still held");

            holder.shutdown();
            released = true;

            assertTrue(returned.await(20L, TimeUnit.SECONDS),
                    "the wait did not return within 20 s of the release — its deadline is "
                            + LONG_DEADLINE_MILLIS + " ms: it polls, it does not sleep the deadline out");
            assertNull(failure.get(), "the wait failed instead of returning: " + failure.get());
        } finally {
            if (!released) {
                holder.shutdown();
            }
            waiter.join(TimeUnit.SECONDS.toMillis(30L));
        }
    }

    @Test
    @DisplayName("Лок свободен с самого начала: ожидание возвращается сразу")
    public void freeFromTheStart_TheWaitReturnsAtOnce() throws Exception {
        final Path lockFile = lockFileOf("released");
        openAndShutDown("released");   // the lock file stays behind, holding nothing

        final long started = System.nanoTime();
        XdStorageCrashedStorages.awaitLocksReleased(Collections.singletonList(lockFile),
                XdStorageCrashedStorages.LOCK_RELEASE_TIMEOUT_MILLIS);

        final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(elapsedMillis < 5_000L, "a free lock must not be waited for: " + elapsedMillis + " ms");
    }

    @Test
    @DisplayName("Файла блокировки нет: ждать нечего, ожидание возвращается сразу")
    public void aMissingLockFile_HoldsNothing() throws Exception {
        final Path neverLocked = root.resolve("never-opened").resolve(XdStorageFolderLock.LOCK_FILE_NAME);

        assertDoesNotThrow(() -> XdStorageCrashedStorages.awaitLocksReleased(
                Collections.singletonList(neverLocked), XdStorageCrashedStorages.LOCK_RELEASE_TIMEOUT_MILLIS),
                "a folder that was never opened has no lock to wait for");
    }

    @Test
    @DisplayName("Из нескольких локов занят один: отказ называет только его")
    public void ofHeldAndFreeLocks_TheFailureNamesOnlyTheHeldOne() throws Exception {
        final Path released = lockFileOf("released");
        final Path held = lockFileOf("held");
        final Path neverLocked = root.resolve("never-opened").resolve(XdStorageFolderLock.LOCK_FILE_NAME);
        openAndShutDown("released");
        final IXdFileStorage holder = open("held");
        try {
            final AssertionFailedError refusal = assertThrows(AssertionFailedError.class,
                    () -> XdStorageCrashedStorages.awaitLocksReleased(
                            Arrays.asList(released, held, neverLocked), SHORT_DEADLINE_MILLIS));
            final String message = refusal.getMessage();
            assertTrue(message.contains(held.toString()), "the held lock must be named: " + message);
            assertFalse(message.contains(released.toString()), "a free lock must not be named: " + message);
            assertFalse(message.contains(neverLocked.toString()),
                    "a folder without a lock file must not be named: " + message);
        } finally {
            holder.shutdown();
        }
    }

    @Test
    @DisplayName("После ожидания папка открывается в этой же JVM: сама проверка ничего не держит")
    public void afterTheWait_TheFolderOpensHere() throws Exception {
        final Path lockFile = lockFileOf("opened-after-the-wait");
        openAndShutDown("opened-after-the-wait");
        XdStorageCrashedStorages.awaitLocksReleased(Collections.singletonList(lockFile),
                XdStorageCrashedStorages.LOCK_RELEASE_TIMEOUT_MILLIS);

        final IXdFileStorage storage = open("opened-after-the-wait");
        storage.shutdown();
    }

    @Test
    @DisplayName("Проверка согласована с локом движка в этой же JVM: занят, пока сторедж открыт")
    public void theProbeSeesTheEngineLock_HeldInThisJvm() throws Exception {
        final Path lockFile = lockFileOf("held-here");
        final IXdFileStorage storage = open("held-here");
        try {
            assertFalse(XdStorageCrashedStorages.lockIsFree(lockFile),
                    "the lock of an open storage is held — in this JVM too");
        } finally {
            storage.shutdown();
        }
        assertTrue(XdStorageCrashedStorages.lockIsFree(lockFile), "the shutdown released the lock");
    }

    @Test
    @DisplayName("Проверка согласована с локом движка в другом процессе: занят, пока тот жив")
    public void theProbeSeesTheEngineLock_HeldInAnotherProcess() throws Exception {
        final Path folder = folder("held-elsewhere");
        final Path lockFile = folder.resolve(XdStorageFolderLock.LOCK_FILE_NAME);
        final Path release = root.resolve("release-the-holder");
        final Process holder = XdStorageOutlivingLockMain.hold(folder, root.resolve("holder.ready"),
                release, 0L);
        try {
            assertFalse(XdStorageCrashedStorages.lockIsFree(lockFile),
                    "the lock of a storage open in another process is held");
            Files.write(release, new byte[0]);
            assertTrue(holder.waitFor(30L, TimeUnit.SECONDS), "the holder did not exit on its release");
        } finally {
            holder.destroyForcibly();
            holder.waitFor(30L, TimeUnit.SECONDS);
        }
        assertTrue(XdStorageCrashedStorages.lockIsFree(lockFile), "the holder's shutdown released the lock");
    }

    @Test
    @DisplayName("Из спецификаций — по одному файлу блокировки на папку, в том же порядке")
    public void lockFilesOf_ResolveEverySpecFolder() throws Exception {
        final Path first = root.resolve("first");
        final Path nested = root.resolve("nested").resolve("second");

        final List<Path> lockFiles = XdStorageCrashedStorages.lockFilesOf(root,
                first + "|" + XdStorageCrashCommitter.THREE_COMMITS,
                nested + "|" + XdStorageCrashCommitter.TWO_CLASSES + "|atomic|seam=AFTER_RESOURCE_APPEND:1");

        assertEquals(Arrays.asList(first.resolve(XdStorageFolderLock.LOCK_FILE_NAME),
                nested.resolve(XdStorageFolderLock.LOCK_FILE_NAME)), lockFiles,
                "one lock file per spec, in the specs' order: the folder is the part before the first '|'");
        assertTrue(XdStorageCrashedStorages.lockFilesOf(root).isEmpty(), "no specs — nothing to wait for");
    }

    @Test
    @DisplayName("Файл блокировки, оставленный мёртвым процессом, открытию не мешает: заперт только лок ОС")
    public void aStaleLockFileOfADeadProcess_DoesNotBlockTheOpen() throws Exception {
        final Path lockFile = lockFileOf("stale");
        Files.write(lockFile, ("pid=999999 opened=Thu Jan 01 00:00:00 MSK 1970 thread=crash-child"
                + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));

        assertTrue(XdStorageCrashedStorages.lockIsFree(lockFile),
                "a lock file nobody holds a lock on is a free lock — its text is a diagnostic, not the lock");
        final IXdFileStorage storage = open("stale");
        storage.shutdown();
    }

    @Test
    @DisplayName("После настоящего kill каждая папка открывается сразу: и последняя, и первая")
    public void afterTheRealKill_EveryFolderOpensAtOnce() throws Exception {
        final Path first = root.resolve("real-kill-first");
        final Path second = root.resolve("real-kill-second");
        XdStorageCrashedStorages.crashAfterCommits(root,
                first + "|" + XdStorageCrashCommitter.THREE_COMMITS,
                second + "|" + XdStorageCrashCommitter.UPDATE_TWICE);

        // the folder the child locked LAST is reopened FIRST: its teardown had the least time
        assertReads(second, "u-1");
        assertReads(first, "e-1");
    }

    @Test
    @DisplayName("Лок пережил kill (эмуляция задержки Windows): фикстура возвращается, только когда он освободился")
    public void whenTheLockOutlivesTheKill_TheFixtureReturnsOnlyOnceItIsFree() throws Exception {
        final Path committed = root.resolve("outliving-committed");
        final Path lingering = root.resolve("outliving-lingering");
        Process holder = null;
        try {
            final long started = System.nanoTime();
            holder = XdStorageCrashedStorages.crashAfterCommitsWithOutlivingLock(root, lingering,
                    LINGER_MILLIS, committed + "|" + XdStorageCrashCommitter.THREE_COMMITS);

            // the lingering folder first, while the holder is the fixture's caller's to destroy:
            // with the wait gone this very open is refused — the holder still holds the lock for
            // more than a second after the kill, on any OS
            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage(
                    "reopen-lingering-" + UUID.randomUUID(), lingering.toString(), 128);
            reopened.shutdown();
            assertReads(committed, "e-1");

            // the holder lets the lock go no earlier than LINGER_MILLIS after the committer's marker,
            // and the marker comes after the call began: an earlier return waited for nothing
            final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            assertTrue(elapsedMillis >= LINGER_MILLIS,
                    "the fixture returned before the holder let the lock go: " + elapsedMillis + " ms");
        } finally {
            if (holder != null) {
                holder.destroyForcibly();
                holder.waitFor(30L, TimeUnit.SECONDS);
            }
        }
    }

    // === the world ===

    private static Path folder(final String name) throws IOException {
        return Files.createDirectories(root.resolve(name));
    }

    private static Path lockFileOf(final String name) throws IOException {
        return folder(name).resolve(XdStorageFolderLock.LOCK_FILE_NAME);
    }

    private static IXdFileStorage open(final String name) throws IOException {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "killed-holder-" + name + "-" + UUID.randomUUID(), folder(name).toString(), 128);
        assertNotNull(storage, name + " must open");
        return storage;
    }

    private static void openAndShutDown(final String name) throws IOException {
        open(name).shutdown();
    }

    /** The record {@code id} loads from the reopened {@code folder}. */
    private static void assertReads(final Path folder, final String id) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("reopen-" + UUID.randomUUID(),
                folder.toString(), 128);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BenchmarkEntity byId = storage.load(BenchmarkEntity.class, id, tx);
            assertNotNull(byId, id + " must be readable after the reopen of " + folder);
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }
}
