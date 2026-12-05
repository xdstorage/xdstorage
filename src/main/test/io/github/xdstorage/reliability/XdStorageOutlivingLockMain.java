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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Test helper (not a test): ANOTHER PROCESS holding a storage folder's lock — the engine's
 * own, taken by opening a storage — past a trigger, the way Windows holds a killed process's
 * lock past that process's death. It holds from its start until {@code lingerMillis} after the
 * trigger file appears, then shuts the storage down and exits. Told to release at once (the
 * trigger appears, no linger), it stands for a live holder too.
 *
 * <p>Started by {@link #hold}; {@code main} takes: {@code [0]} the folder, {@code [1]} the
 * marker written once the folder is held, {@code [2]} the trigger file, {@code [3]} the linger
 * in milliseconds, {@code [4]} the longest it holds without a trigger, in seconds.</p>
 */
public final class XdStorageOutlivingLockMain {

    /** The holder gets the JVM up and opens the storage; normally about a second. */
    private static final long READY_TIMEOUT_SECONDS = 120L;

    private XdStorageOutlivingLockMain() {
    }

    /**
     * Opens the storage, reports it, holds the lock until the linger has passed.
     *
     * @param args as described on the class
     * @throws Exception when the storage cannot be opened or shut down
     */
    public static void main(final String[] args) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "outliving-lock-" + System.nanoTime(), args[0], 128);
        try {
            Files.write(Paths.get(args[1]), new byte[0]);
            final Path trigger = Paths.get(args[2]);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Long.parseLong(args[4]));
            while (!Files.exists(trigger) && System.nanoTime() < deadline) {
                Thread.sleep(20L);
            }
            Thread.sleep(Long.parseLong(args[3]));
        } finally {
            storage.shutdown();
        }
    }

    /**
     * Starts the holder and returns once it holds {@code folder}.
     *
     * @param folder        the storage folder to hold
     * @param ready         the marker the holder writes once it holds the folder
     * @param trigger       the file whose appearance starts the linger
     * @param lingerMillis  how long past the trigger the lock is still held
     * @return the holder, alive and holding; destroy it when done with it
     * @throws Exception when the holder cannot be started, or exits before it holds the folder
     */
    static Process hold(final Path folder, final Path ready, final Path trigger, final long lingerMillis)
            throws Exception {
        final Path directory = ready.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        final File log = directory.resolve("outliving-lock-holder.log").toFile();
        final String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        // surefire hides the real classpath behind a manifest-only jar; it names it here
        final String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        final Process holder = new ProcessBuilder(javaBin, "-cp", classpath,
                XdStorageOutlivingLockMain.class.getName(), folder.toString(), ready.toString(),
                trigger.toString(), String.valueOf(lingerMillis), "60").redirectErrorStream(true)
                .redirectOutput(log).start();
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(READY_TIMEOUT_SECONDS);
        while (!Files.exists(ready)) {
            if (!holder.isAlive()) {
                fail("the lock holder exited before it held " + folder + " (exit " + holder.exitValue()
                        + "):\n" + read(log));
            }
            if (System.nanoTime() > deadline) {
                holder.destroyForcibly();
                fail("the lock holder never reported that it holds " + folder + ":\n" + read(log));
            }
            Thread.sleep(25L);
        }
        return holder;
    }

    private static String read(final File file) throws IOException {
        return file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
    }
}
