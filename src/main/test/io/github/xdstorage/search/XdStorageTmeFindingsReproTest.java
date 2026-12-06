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

package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TMEFIX 82 (docs/tasks/2.3.0/06): the task-manager E1 repro, ported to the engine
 * suite as the red-before pin. The CLI shape: each command = its own storage
 * session (the process-equivalent = a fresh storage instance per step, the same
 * folder). The model: Tag (the "tag" name index) + Task (the "by_status" index +
 * the tags strings).
 *
 * <p>The filed matrix: {@code tag add t} → {@code add A -t t} → {@code add B -t
 * t,u} — the third command throws IndexOutOfBoundsException: Index -1 at
 * XdStorageBTreeNode.splitAndCreateNewRoot (getT()==0). The by_status index never
 * fails in any of these forms.</p>
 */
@DisplayName("TMEFIX 82 E1: the tag index + the cross-session command sequence")
public class XdStorageTmeFindingsReproTest {

    @TempDir
    Path folder;

    // ==== the helpers ====

    /** The process-equivalent: a FRESH storage instance over the same folder (the
     * CLI's per-command process shape — the fresh services/registry/caches). */
    private IXdFileStorage nextSession(final Path db, final int n) {
        return XdStorageProvider.newOrGetFileStorage("tmefix-e1-" + n + "-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
    }

    private long saveTag(final IXdFileStorage storage, final String name) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final io.github.xdstorage.search.TmeTag t = new io.github.xdstorage.search.TmeTag();
        t.setName(name);
        storage.save(t, tx);
        storage.commitTransaction(tx);
        return t.getId();
    }

    private long saveTask(final IXdFileStorage storage, final String status, final String... tags) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final io.github.xdstorage.search.TmeTask task = new io.github.xdstorage.search.TmeTask();
        task.setStatus(status);
        task.getTags().addAll(Arrays.asList(tags));
        storage.save(task, tx);
        storage.commitTransaction(tx);
        return task.getId();
    }

    private long saveProjectWithTask(final IXdFileStorage storage, final String projectName,
                                     final String status, final String... tags) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final io.github.xdstorage.search.TmeProject project =
                new io.github.xdstorage.search.TmeProject();
        project.setName(projectName);
        final io.github.xdstorage.search.TmeTask task = new io.github.xdstorage.search.TmeTask();
        task.setStatus(status);
        task.getTags().addAll(Arrays.asList(tags));
        project.addTask(task);
        storage.save(project, tx);
        storage.commitTransaction(tx);
        return task.getId();
    }

    private long saveProjectAlone(final IXdFileStorage storage, final String projectName) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final io.github.xdstorage.search.TmeProject project =
                new io.github.xdstorage.search.TmeProject();
        project.setName(projectName);
        storage.save(project, tx);
        storage.commitTransaction(tx);
        return project.getId();
    }

    private long countByTagIndex(final IXdFileStorage storage, final Class<?> cl, final String value) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.count(cl, "tag", new io.github.xdstorage.search.query.XdStorageSearchQuery(
                    new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                            io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS, value), null), tx);
        } finally {
            tx.rollback();
        }
    }

    private void shutdownQuietly(final IXdFileStorage storage) {
        try {
            storage.shutdown();
        } catch (final Throwable ignored) {
        }
    }

    // ==== the E1 matrix ====

    @Test
    @DisplayName("E1 (CROSS-PROCESS): tag add t -> add A -t t -> add B -t t,u — each command its own JVM")
    public void crossProcess_TagIndexMatrix_TheThirdCommandServes() throws Exception {
        final Path db = folder.resolve("e1");
        final String cp = System.getProperty("java.class.path");
        final Path javaExe = Paths.get(System.getProperty("java.home"), "bin", "java");

        // the command 1: tag add t
        int exit = fork(javaExe, cp, db, "addTag", "t");
        assertEquals(0, exit, "the command 1 (tag add t) exits 0");

        // the command 2: add A -t t
        exit = fork(javaExe, cp, db, "addTask", "t");
        assertEquals(0, exit, "the command 2 (add A -t t) exits 0");

        // the command 3: add B -t t,u — THE FILED CRASH SITE
        exit = fork(javaExe, cp, db, "addTask", "t", "u");
        assertEquals(0, exit, "the command 3 (add B -t t,u) exits 0 — the filed IOOBE at the split");
    }

    private int fork(final Path javaExe, final String cp, final Path db, final String command, final String... args)
            throws Exception {
        final java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add(javaExe.toString());
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(XdStorageTmeCliProbe.class.getName());
        cmd.add(db.toString());
        cmd.add(command);
        for (final String a : args) {
            cmd.add(a);
        }
        final Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        final String output;
        try (java.util.Scanner scanner = new java.util.Scanner(p.getInputStream(),
                java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
            output = scanner.hasNext() ? scanner.next() : "";
        }
        final int exit = p.waitFor();
        System.out.println("[E1-DBG] " + command + " " + String.join(",", args) + " exit=" + exit
                + (exit != 0 ? "\n" + output : ""));
        return exit;
    }
}
