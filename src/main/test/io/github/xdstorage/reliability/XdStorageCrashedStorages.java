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

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.xdstorage.helpers.StoragePaths;
import io.github.xdstorage.utils.XdStorageFolderLock;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Runs {@link XdStorageCrashCommitter} in a child JVM and kills it once it has committed
 * (WAL, docs/tasks/2.2.0/06). The folders it committed in are then in a true post-crash
 * state — the only faithful way to get one: a folder COPY does not do, because the id-index
 * records carry the ABSOLUTE path of the data file they point at, so a copy's journal leads
 * back into the original folder.
 *
 * <p>After the kill the fixture waits until the OS locks the child held can be taken again
 * ({@link #awaitLocksReleased}): Windows releases a terminated process's locks after its
 * process object is signaled, and an open that comes before that is refused as if the holder
 * were alive. {@link XdStorageKilledHolderLockTest} pins the wait — the linger emulated on
 * every OS by {@link #crashAfterCommitsWithOutlivingLock}.</p>
 *
 * <p>Test fixture — not part of any API.</p>
 */
final class XdStorageCrashedStorages {

    /** The child gets the JVM up, generates wrappers and commits; normally a few seconds. */
    private static final long CHILD_TIMEOUT_SECONDS = 120L;

    /**
     * How long a killed process's folder locks may take to come free. Measured on Windows
     * (2026-12-01): the lock was free 8-19 ms after {@code waitFor} in five of eight kills,
     * 213 ms in the sixth; how long it stays on the CI runner was not measured. Well above both.
     */
    static final long LOCK_RELEASE_TIMEOUT_MILLIS = 10_000L;

    private static final long LOCK_RELEASE_POLL_MILLIS = 20L;

    private XdStorageCrashedStorages() {
    }

    /**
     * Commits in every folder named, then kills the process.
     *
     * @param root   a directory for the ready marker and the child's output
     * @param specs  {@code <folder>|<scenario>} entries, the scenario being one of the
     *               {@link XdStorageCrashCommitter} constants
     * @throws Exception when the child cannot be started
     */
    static void crashAfterCommits(final Path root, final String... specs) throws Exception {
        killAfterCommits(root, root.resolve("crash-" + System.nanoTime() + ".ready"), specs);
    }

    /**
     * The same kill with the OS's teardown lag emulated, so that the race can be forced on
     * any OS: another process holds {@code heldFolder} from before the committer starts until
     * {@code lingerMillis} after the committer's ready marker, i.e. past the kill. By the
     * POSIX lock semantics a killed process's locks die with it, so on Linux the real kill
     * leaves nothing to wait for; here something is still held when the kill returns, and
     * only the wait makes the reopen succeed. The committer commits nothing in that folder
     * ({@link XdStorageCrashCommitter#HELD_ELSEWHERE}).
     *
     * <p>The holder is returned ALIVE, and the caller destroys it. Killing it here would undo
     * the emulation: on POSIX its lock would die with it before the caller could reopen the
     * folder, and the pin would stay green with the wait gone (the fork's run 46704805086 —
     * green on both Linux legs, with the wait's call removed). By the time a waiting fixture
     * returns, the holder has normally released the folder and is exiting.</p>
     *
     * @param root          the directory of the real kill's marker and output
     * @param heldFolder    the folder whose lock outlives the kill
     * @param lingerMillis  how long past the committer's ready marker the lock is still held
     * @param specs         the {@code <folder>|<scenario>} entries the committer commits in
     * @return the holder, alive; it releases the folder by itself and exits — destroy it when
     *         done with it
     * @throws Exception when a child cannot be started, or the kill itself fails
     */
    static Process crashAfterCommitsWithOutlivingLock(final Path root, final Path heldFolder,
            final long lingerMillis, final String... specs) throws Exception {
        Files.createDirectories(root);
        final Path marker = root.resolve("crash-" + System.nanoTime() + ".ready");
        final Process holder = XdStorageOutlivingLockMain.hold(heldFolder,
                root.resolve("outliving-lock.ready"), marker, lingerMillis);
        final List<String> withHeld = new ArrayList<>(Arrays.asList(specs));
        withHeld.add(heldFolder + "|" + XdStorageCrashCommitter.HELD_ELSEWHERE);
        try {
            killAfterCommits(root, marker, withHeld.toArray(new String[0]));
        } catch (final Exception | Error failure) {
            holder.destroyForcibly();
            holder.waitFor(30L, TimeUnit.SECONDS);
            throw failure;
        }
        return holder;
    }

    /** Starts the committer on the specs, waits for its marker, kills it, waits its locks out. */
    private static void killAfterCommits(final Path root, final Path marker, final String... specs)
            throws Exception {
        Files.createDirectories(root);
        final File childLog = root.resolve("crash-child.log").toFile();

        final String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        // surefire hides the real classpath behind a manifest-only jar; it names it here
        final String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        final List<String> command = new ArrayList<>(Arrays.asList(javaBin, "-cp", classpath,
                XdStorageCrashCommitter.class.getName(), marker.toString()));
        command.addAll(Arrays.asList(specs));

        final Process child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(childLog).start();
        try {
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CHILD_TIMEOUT_SECONDS);
            final boolean seamExpected = Arrays.stream(specs).anyMatch(spec -> spec.contains("|seam="));
            while (!Files.exists(marker)) {
                if (!child.isAlive()) {
                    if (seamExpected && child.exitValue() == 71) {
                        // COMMITMARK: the fail-point seam halt — the DESIGNED outcome (the
                        // process died mid-commit at the named seam); the marker never comes
                        break;
                    }
                    fail("the crash committer exited before it committed (exit " + child.exitValue() + "):\n"
                            + read(childLog.toPath()));
                }
                if (System.nanoTime() > deadline) {
                    fail("the crash committer never reported its commits:\n" + read(childLog.toPath()));
                }
                Thread.sleep(25L);
            }
        } finally {
            // the marker exists: every commit() has returned. SIGKILL: no shutdown, no checkpoint.
            child.destroyForcibly();
            child.waitFor(30L, TimeUnit.SECONDS);
        }
        awaitLocksReleased(lockFilesOf(root, specs), LOCK_RELEASE_TIMEOUT_MILLIS);
    }

    /** The lock file of every spec folder — what the killed child held — in the specs' order. */
    static List<Path> lockFilesOf(final Path root, final String... specs) {
        final List<Path> lockFiles = new ArrayList<>(specs.length);
        for (final String spec : specs) {
            lockFiles.add(root.resolve(spec.substring(0, spec.indexOf('|')))
                    .resolve(XdStorageFolderLock.LOCK_FILE_NAME));
        }
        return lockFiles;
    }

    /**
     * Waits until the OS lock on every given lock file can be taken, or fails — naming the
     * files that stayed locked — once {@code timeoutMillis} has passed. A lock file that does
     * not exist holds nothing. Windows releases a terminated process's file range locks after
     * its process object is signaled: {@code waitFor} returns while the locks it held can
     * still be held, and an open that comes in that window is refused — "locked by another
     * process" with no process behind it (the Windows leg, 2026-11-28). By the POSIX lock
     * semantics the locks die with the process there: the first probe succeeds and this
     * returns at once. Pinned by {@link XdStorageKilledHolderLockTest}.
     *
     * @param lockFiles     the lock files to wait for
     * @param timeoutMillis how long to keep probing before the loud failure
     * @throws InterruptedException when the probing thread is interrupted
     */
    static void awaitLocksReleased(final List<Path> lockFiles, final long timeoutMillis)
            throws InterruptedException {
        final long start = System.nanoTime();
        while (true) {
            final List<Path> stillLocked = new ArrayList<>();
            for (final Path lockFile : lockFiles) {
                if (Files.exists(lockFile) && !lockIsFree(lockFile)) {
                    stillLocked.add(lockFile);
                }
            }
            if (stillLocked.isEmpty()) {
                return;
            }
            if (System.nanoTime() - start > TimeUnit.MILLISECONDS.toNanos(timeoutMillis)) {
                fail("the folder locks did not come free within " + timeoutMillis + " ms — Windows"
                        + " releases a killed process's locks after its death, and this wait ran out: "
                        + stillLocked);
            }
            Thread.sleep(LOCK_RELEASE_POLL_MILLIS);
        }
    }

    /**
     * True when the lock file can be opened and its whole range locked right now — by the
     * same call the engine's {@code XdStorageFolderLock.acquire} makes, so the two cannot
     * disagree about what "held" is. The probe never holds: it opens, tries, releases, closes.
     */
    static boolean lockIsFree(final Path lockFile) {
        try (FileChannel channel = FileChannel.open(lockFile,
                StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            final FileLock lock = channel.tryLock();
            if (lock != null) {
                lock.release();
                return true;
            }
            return false;
        } catch (final IOException | OverlappingFileLockException held) {
            return false;
        }
    }

    /** Every file under {@code dir} whose name ends in {@code -journal.yaml}. */
    static List<Path> journalsIn(final Path dir) throws IOException {
        final List<Path> journals = new ArrayList<>();
        try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
            files.filter(p -> p.getFileName().toString().endsWith("-journal.yaml")).forEach(journals::add);
        }
        return journals;
    }

    /** The one journal under {@code dir} that lies in the {@code classDir} directory and whose
     * name contains {@code namePart} — matched by the path's names, never by its spelling: the
     * first Windows run of the wave (2026-11-28) found no journal, because the spelling says
     * {@code \} there. */
    static Path journal(final Path dir, final String classDir, final String namePart) throws IOException {
        final List<Path> matches = new ArrayList<>();
        for (final Path journal : journalsIn(dir)) {
            if (StoragePaths.hasElement(journal, classDir) && journal.getFileName().toString()
                    .contains(namePart)) {
                matches.add(journal);
            }
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("expected exactly one " + classDir + "/" + namePart
                    + " journal under " + dir + ", found " + journalsIn(dir));
        }
        return matches.get(0);
    }

    /**
     * The data journal of one class: its records carry bodies of that class (not index records).
     *
     * @param dir        the crashed storage folder
     * @param classDir   the class's directory name under {@code data/} (the simple name)
     * @param className  the class's binary name as the {@code class:} line spells it
     */
    static Path dataJournal(final Path dir, final String classDir, final String className) throws IOException {
        for (final Path journal : journalsIn(dir)) {
            if (StoragePaths.hasElement(journal, classDir) && read(journal).contains("class: '" + className
                    + "'")) {
                return journal;
            }
        }
        throw new IllegalStateException("no journal of " + classDir + " carries bodies under " + dir + ": "
                + journalsIn(dir));
    }

    /** The id-index journal of one class ({@code index-journal.yaml} in the class's journal directory). */
    static Path indexJournal(final Path dir, final String className) throws IOException {
        return journal(dir, className, "index-journal.yaml");
    }

    static String read(final Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** How many batch trailers a journal carries — one per complete batch. */
    static int batches(final Path journal) throws IOException {
        return countOf(read(journal), "# xdstorage-eof");
    }

    static int countOf(final String text, final String fragment) {
        int count = 0;
        for (int at = text.indexOf(fragment); at >= 0; at = text.indexOf(fragment, at + fragment.length())) {
            ++count;
        }
        return count;
    }
}
