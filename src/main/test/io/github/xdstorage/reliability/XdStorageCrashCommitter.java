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
import io.github.xdstorage.code.ValueChild;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The other half of the crash tests (WAL, docs/tasks/2.2.0/06): a SEPARATE process that opens
 * storages, commits, and then stays alive until the test kills it with SIGKILL. No shutdown
 * runs, so no checkpoint runs: every folder it touched is left exactly as a crash leaves it —
 * the commits durable in their journals only, the lock file stale.
 *
 * <p>Not a test class (the name carries no {@code Test} suffix); started by
 * {@link XdStorageCrashedStorages#crashAfterCommits}. Engine-test fixture — not part of any
 * API.</p>
 */
public final class XdStorageCrashCommitter {

    /** One transaction over two classes — four journal appends (data + id-index per class). */
    public static final String TWO_CLASSES = "two-classes";

    /** Three transactions, three new records of one class — three batches in the class's id-index journal. */
    public static final String THREE_COMMITS = "three-commits";

    /** Two transactions on one record — two batches in one data journal. */
    public static final String UPDATE_TWICE = "update-twice";
    /** THE SEARCH-INDEX CRASH PROBE (task 17 C3): two saves of the slug-indexed
     *  entity — the search-index inserts (the W-4b journal layer) = journaled;
     *  the crash; the reopen = the by_slug seeks = the flip pin's point. */
    public static final String SEARCH_INDEX = "search-index";

    /** Nothing is committed here: the folder's lock is another process's, which keeps it past this
     * process's death — the linger emulation of {@link XdStorageCrashedStorages#crashAfterCommitsWithOutlivingLock}. */
    public static final String HELD_ELSEWHERE = "held-elsewhere";

    private XdStorageCrashCommitter() {
    }

    /**
     * Commits in every folder given, writes the ready marker and then never returns.
     *
     * @param args {@code [0]} the ready marker path; {@code [1..]} {@code <folder>|<scenario>}
     * @throws Exception when a commit fails — the process exits and the marker is never written
     */
    public static void main(final String[] args) throws Exception {
        for (int i = 1; i < args.length; i++) {
            final String[] parts = args[i].split("\\|");
            // the flags = everything after the scenario segment, re-joined (the folder path
            // may itself contain no '|', but a seam spec carries ':occurrence' after '|seam='
            // — actually the seam spec is '|'-free; re-join guards future comma-flags anyway)
            final StringBuilder flagBuilder = new StringBuilder();
            for (int f = 2; f < parts.length; f++) {
                if (flagBuilder.length() > 0) {
                    flagBuilder.append('|');
                }
                flagBuilder.append(parts[f]);
            }
            final String flags = flagBuilder.toString();
            commitAndStayAlive(java.nio.file.Paths.get(parts[0]), parts[1], flags);
        }
        Files.write(java.nio.file.Paths.get(args[0]), new byte[0]);
        Thread.sleep(Long.MAX_VALUE);   // until the test sends SIGKILL
    }

    /**
     * COMMITMARK (docs/tasks/2.2.0/50): the flags part of the spec (the third
     * {@code |}-separated segment, optional) — comma-separated:
     * <ul>
     *   <li>{@code atomic} — open with {@code atomicCommits(true)} (the commit marker);</li>
     *   <li>{@code seam=POINT[:occurrence]} — halt the process ({@code Runtime.halt}) at
     *       the Nth crossing of the named {@code XdStorageCommitSeams.Point} (default 1) —
     *       the fail-point seam: a REAL kill between two appends of one commit.</li>
     * </ul>
     */
    static void commitAndStayAlive(final Path folder, final String scenario, final String flags) throws Exception {
        if (HELD_ELSEWHERE.equals(scenario)) {
            return;   // another process holds this folder: opening it here would be refused
        }
        Files.createDirectories(folder);
        final boolean atomic = flags.contains("atomic");
        final int seamAt = flags.indexOf("seam=");
        if (seamAt >= 0) {
            String spec = flags.substring(seamAt + "seam=".length());
            final int comma = spec.indexOf(',');
            if (comma >= 0) {
                spec = spec.substring(0, comma);
            }
            final String[] seamParts = spec.split(":");
            final io.github.xdstorage.transaction.XdStorageCommitSeams.Point point =
                    io.github.xdstorage.transaction.XdStorageCommitSeams.Point.valueOf(seamParts[0]);
            final int occurrence = seamParts.length > 1 ? Integer.parseInt(seamParts[1]) : 1;
            final int[] crossings = {0};
            io.github.xdstorage.transaction.XdStorageCommitSeams.setHook(event -> {
                if (event.point != point) {
                    return;
                }
                crossings[0]++;
                if (crossings[0] >= occurrence) {
                    System.out.println("[SEAM] halting at " + event);
                    System.out.flush();
                    Runtime.getRuntime().halt(71);   // SIGKILL-grade: no shutdown, no checkpoint
                }
            });
        }
        final IXdFileStorage storage = atomic
                ? XdStorageProvider.newOrGetFileStorage("crash-" + System.nanoTime(), folder.toString(), 128,
                        io.github.xdstorage.serialization.FilesFormat.YAML,
                        new io.github.xdstorage.XdStorageConfig.Builder().atomicCommits(true).build())
                : XdStorageProvider.newOrGetFileStorage("crash-" + System.nanoTime(), folder.toString(), 128);
        switch (scenario) {
            case TWO_CLASSES: {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                storage.save(new BenchmarkEntity("c-1", "Alice"), tx);
                final ValueChild child = new ValueChild();
                child.setId(1L);
                child.setLabel("child");
                storage.save(child, tx);
                storage.commitTransaction(tx);
                break;
            }
            case THREE_COMMITS: {
                for (int i = 1; i <= 3; i++) {
                    final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                    storage.save(new BenchmarkEntity("e-" + i, "v-" + i), tx);
                    storage.commitTransaction(tx);
                }
                break;
            }
            case UPDATE_TWICE: {
                IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                storage.save(new BenchmarkEntity("u-1", "first"), tx);
                storage.commitTransaction(tx);
                tx = storage.beginTransaction(60_000L);
                final BenchmarkEntity loaded = storage.load(BenchmarkEntity.class, "u-1", tx);
                loaded.setPayload("second");
                storage.update(loaded, tx);
                storage.commitTransaction(tx);
                break;
            }
            case SEARCH_INDEX: {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                storage.save(new io.github.xdstorage.SlugEntity(
                        "slug-1", "flip-first", "the first flip probe"), tx);
                storage.save(new io.github.xdstorage.SlugEntity(
                        "slug-2", "flip-second", "the second flip probe"), tx);
                storage.commitTransaction(tx);
                break;
            }
            default:
                throw new IllegalArgumentException("unknown crash scenario: " + scenario);
        }
    }
}
