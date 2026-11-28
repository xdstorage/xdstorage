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
 * <p>Test fixture — not part of any API.</p>
 */
final class XdStorageCrashedStorages {

    /** The child gets the JVM up, generates wrappers and commits; normally a few seconds. */
    private static final long CHILD_TIMEOUT_SECONDS = 120L;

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
        Files.createDirectories(root);
        final Path marker = root.resolve("crash-" + System.nanoTime() + ".ready");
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
        waitForChildLocksReleased(root, specs);
    }

    /**
     * Waits until the OS lock the killed child held on every folder's {@code .xdstorage.lock}
     * can actually be taken again. Windows tears a terminated process down asynchronously:
     * the process object is signaled ({@code waitFor} returns) while the file range locks
     * can still be held for tens to hundreds of milliseconds, and the first reopen loses
     * that race — {@code XdStorageInUseException} ("locked by another process") with no
     * process behind it (the 2026-11-28 Windows CI leg: 3 failures in 4 runs, always the
     * first open after the kill, measured ~37 ms on a fast desktop and longer on the
     * loaded 2-vCPU runner). On POSIX the locks die with the process and the first probe
     * succeeds. The probe itself never holds: it opens, tries, releases, closes.
     *
     * @param root  the directory the spec folders live in
     * @param specs the {@code <folder>|<scenario>} entries the child committed in
     */
    private static void waitForChildLocksReleased(final Path root, final String... specs) throws Exception {
        final long start = System.nanoTime();
        while (true) {
            final List<Path> stillLocked = new ArrayList<>();
            for (final String spec : specs) {
                final Path lockFile = root.resolve(spec.substring(0, spec.indexOf('|')))
                        .resolve(XdStorageFolderLock.LOCK_FILE_NAME);
                if (Files.exists(lockFile) && !lockIsFree(lockFile)) {
                    stillLocked.add(lockFile);
                }
            }
            if (stillLocked.isEmpty()) {
                return;
            }
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(10L)) {
                fail("the killed committer's folder locks never came free (a Windows teardown"
                        + " lags the process death — see the method javadoc): " + stillLocked);
            }
            Thread.sleep(20L);
        }
    }

    /** True when the lock file can be opened and its whole range locked right now. */
    private static boolean lockIsFree(final Path lockFile) {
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
