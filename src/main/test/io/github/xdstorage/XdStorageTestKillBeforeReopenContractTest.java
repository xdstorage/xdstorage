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

package io.github.xdstorage;

import io.github.xdstorage.helpers.StoragePaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-KILL: a test that kills a process does not reopen a storage folder past the lock that
 * process held. The fifth run of the Windows leg (2026-11-28, docs/tasks/2.2.0/04) lost the
 * crash tests to exactly that: {@code Process.waitFor} returns while Windows is still
 * releasing the killed process's lock, and the reopen that follows is refused. The crash
 * fixture waits the lock out ({@code XdStorageCrashedStorages.awaitLocksReleased}); a test
 * that goes around it sees nothing on Linux — there the lock dies with the process — and one
 * red run in four on the Windows leg. This contract refuses the habit at home, on every leg.
 *
 * <p>What it sees: in one test source, an open spelled after a kill — {@code destroyForcibly(}
 * or {@code destroy(}, then {@code newOrGetFileStorage(}, {@code XdStorageProvider.verify(} or
 * {@code tryLock(} — with the wait nowhere in the source. Comments are not read. What it
 * cannot see: whether the killed process really held a lock on the folder that is opened. So
 * the remedy is always the same and always harmless — wait for that folder's lock file before
 * the reopen; a free lock returns the wait at once.</p>
 */
@DisplayName("T-KILL: тест, убивший процесс, не открывает папку хранилища мимо ожидания лока")
public class XdStorageTestKillBeforeReopenContractTest {

    /** This file: its own patterns would match its own text. */
    private static final String SELF = "XdStorageTestKillBeforeReopenContractTest.java";

    private static final Pattern KILL = Pattern.compile("\\.\\s*destroyForcibly\\s*\\(|\\.\\s*destroy\\s*\\(");

    private static final Pattern OPEN = Pattern.compile(
            "newOrGetFileStorage\\s*\\(|XdStorageProvider\\s*\\.\\s*verify\\s*\\(|\\btryLock\\s*\\(");

    private static final String WAIT = "awaitLocksReleased(";

    @Test
    @DisplayName("ни один тест не открывает папку после kill, не выждав её лок")
    public void noTestReopensAFolderPastAKillWithoutTheWait() throws IOException {
        final Path tests = Paths.get("src/main/test").toAbsolutePath();
        assertTrue(Files.isDirectory(tests), "the test sources must be reachable from the run directory: "
                + tests);
        final List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(tests)) {
            for (final Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                if (file.getFileName().toString().equals(SELF)) {
                    continue;
                }
                int lastKillLine = -1;
                int firstOpenAfterKillLine = -1;
                boolean waits = false;
                final List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    final String code = lines.get(i).trim();
                    if (code.startsWith("//") || code.startsWith("/*") || code.startsWith("*")) {
                        continue;   // a comment may spell anything
                    }
                    if (code.contains(WAIT)) {
                        waits = true;
                    }
                    if (KILL.matcher(code).find()) {
                        lastKillLine = i;
                    } else if (lastKillLine >= 0 && firstOpenAfterKillLine < 0 && OPEN.matcher(code).find()) {
                        firstOpenAfterKillLine = i;
                    }
                }
                if (firstOpenAfterKillLine >= 0 && !waits) {
                    offenders.add(StoragePaths.slashes(tests.relativize(file)) + ":" + (firstOpenAfterKillLine + 1)
                            + "  an open after the kill on line " + (lastKillLine + 1));
                }
            }
        }
        assertTrue(offenders.isEmpty(), "a test kills a process and then opens a storage folder without the"
                + " fixture's wait — on Windows the killed process's lock can outlive its death and the open"
                + " is refused (docs/tasks/2.2.0/04, the fifth run). Before the reopen call"
                + " XdStorageCrashedStorages.awaitLocksReleased(lock files, timeout); a free lock returns it"
                + " at once:\n" + String.join("\n", offenders));
    }
}
