package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * THE CAS-GUARD PIN (task 2.4.0/13; the b1054387 stale-pass hunt): the claim
 * race = IMPOSSIBLE in-JVM on the current tree — the guard reads the CURRENT
 * committed state inside the same tx as the apply, so the second writer with
 * the stale guard = the honest refusal, never the silent double claim.
 *
 * The two field-proof shapes from the live proof (e75c4cc2), now pinned:
 * 1. the scalar guard: A claims status OPEN-&gt;WIP ok; B with the SAME guard
 *    {status: OPEN} = the refusal naming the current (WIP), the value intact;
 * 2. the list-aware guard: A swaps the claim tag [unclaimed]-&gt;[claimed-by-A]
 *    ok; B with the guard {labels: unclaimed} = the refusal (the list no
 *    longer CONTAINS the tag, the current names the rival's tag).
 */
@DisplayName("2.4.0/13: the CAS-guard — the claim race impossible (the in-JVM pin)")
public class XdAgentAccessCasGuardPinTest {

    @TempDir
    Path temp;

    private Long seedTask(final String folder, final String seederName) throws Exception {
        // THE SCHEMA-SEED RITUAL (the sideload precedent): the seed = a SEPARATE
        // seeder instance, shut down before the test's own storage works — the
        // typed save declares the model row (the trustedClass gate opens the
        // declared classes only) and the thread-local tx binding stays clean
        final IXdFileStorage seeder = XdStorageProvider.newOrGetFileStorage(
                seederName, folder, 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = seeder.beginTransaction(60_000L);
            // THE PROJECT ROW FIRST: the update path resolves the FK references
            // (the fresh base = no ProjectEntry#common = the lazy-load vetoes the
            // update as rollback-only — the seed order matters)
            seeder.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("claim-me");
            task.setTrain("2.4.0");
            task.setTitle("The claim race pin");
            task.setStatus(TaskStatus.OPEN);
            task.setLabels(new ArrayList<>(Collections.singletonList("unclaimed")));
            seeder.save(task, tx);
            seeder.commitTransaction(tx);
            return task.getId();
        } finally {
            seeder.shutdown();
        }
    }

    private static Map<String, Object> fields(final String key, final Object value) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    @Test
    @DisplayName("the scalar guard: the second claim with the same guard = the honest refusal")
    public void scalarGuardRefusesSecondClaim() throws Exception {
        final String folder = temp.resolve("scalar").toString();
        final Long taskId = seedTask(folder, "cas-guard-seed-scalar");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "cas-guard-scalar", folder, 128, FilesFormat.YAML);
        try {
            final Map<String, Object> guard = fields("status", "OPEN");
            // A claims: OPEN -> WIP under the guard {status: OPEN}
            final Map<String, Object> a = XdAgentAccess.write(storage, folder,
                    "update", "TaskEntry", taskId, fields("status", "WIP"), guard);
            assertEquals(Boolean.TRUE, a.get("ok"), "A's claim must pass: " + a);
            // B claims with the SAME (now stale) guard: the honest refusal
            final Map<String, Object> b = XdAgentAccess.write(storage, folder,
                    "update", "TaskEntry", taskId, fields("status", "DONE"), guard);
            assertEquals(Boolean.FALSE, b.get("ok"), "B's stale claim must refuse: " + b);
            assertEquals("status", b.get("guard-mismatch"));
            assertEquals("OPEN", b.get("expected"));
            assertEquals("WIP", b.get("current"));
            // the value = intact (the refusal = no write at all)
            final IXdStorageTransaction readTx = storage.beginTransaction(60_000L);
            final TaskEntry after = storage.load(TaskEntry.class, taskId, readTx);
            storage.commitTransaction(readTx);
            assertEquals(TaskStatus.WIP, after.getStatus(), "the refused write must not touch the value");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the list-aware guard: the claim tag swap = the rival refuses")
    public void listGuardRefusesRivalClaim() throws Exception {
        final String folder = temp.resolve("list").toString();
        final Long taskId = seedTask(folder, "cas-guard-seed-list");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "cas-guard-list", folder, 128, FilesFormat.YAML);
        try {
            final Map<String, Object> guard = fields("labels", "unclaimed");
            // A claims: the tag swap [unclaimed] -> [claimed-by-A]
            final Map<String, Object> a = XdAgentAccess.write(storage, folder,
                    "update", "TaskEntry", taskId,
                    fields("labels", Collections.singletonList("claimed-by-A")), guard);
            assertEquals(Boolean.TRUE, a.get("ok"), "A's claim must pass: " + a);
            // B claims with the SAME guard: the list no longer CONTAINS unclaimed
            final Map<String, Object> b = XdAgentAccess.write(storage, folder,
                    "update", "TaskEntry", taskId,
                    fields("labels", Collections.singletonList("claimed-by-B")), guard);
            assertEquals(Boolean.FALSE, b.get("ok"), "B's rival claim must refuse: " + b);
            assertEquals("labels", b.get("guard-mismatch"));
            assertEquals("unclaimed", b.get("expected"));
            assertEquals("[claimed-by-A]", b.get("current"));
        } finally {
            storage.shutdown();
        }
    }
}
