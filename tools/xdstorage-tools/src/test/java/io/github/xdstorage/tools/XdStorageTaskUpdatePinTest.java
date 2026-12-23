package io.github.xdstorage.tools;

import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.serialization.FilesFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE TASK UPDATE pin (2026-12-23, the Qwen verify-journal-entry-001 reminder):
 * a LIVING task's body/labels/status had NO verb (taskAdd accepted the body only
 * at CREATE, acceptance touched only the checklist) — the reminder's content
 * could never move into the task. The update channels must land and the honest
 * refusals must refuse.
 */
@DisplayName("task-update: the body/title/status/labels channels land on a living task")
public class XdStorageTaskUpdatePinTest {

    @TempDir
    Path temp;

    private static Map<String, Object> args(final Object... pairs) {
        final Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return m;
    }

    private static XdStorageSearchQuery bySlug(final String slug) {
        return new XdStorageSearchQuery(
                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, slug), null);
    }

    @Test
    @DisplayName("the create-without-body then the update fills it; the channels land; the refusals refuse")
    public void updateChannelsLand() throws Exception {
        final Path folder = temp.resolve("tasks");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "tup-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            // create WITHOUT the body (the exact Qwen shape: the task exists, the
            // content transfer pending) + one acceptance to prove it survives
            XdKbOps.taskAdd(s, folder.toString(), args(
                    "slug", "pin-reminder", "title", "Напоминание", "body", ""));
            XdKbOps.acceptance(s, folder.toString(), args(
                    "slug", "pin-reminder", "op", "add", "criteria", "сверить дословно"));

            // THE HONEST REFUSALS first
            assertThrows(IllegalArgumentException.class, () -> XdKbOps.taskUpdate(s,
                    folder.toString(), args("slug", "pin-reminder")),
                    "nothing to update = the refusal");
            assertThrows(IllegalArgumentException.class, () -> XdKbOps.taskUpdate(s,
                    folder.toString(), args("append_body", "x")),
                    "no slug = the refusal");
            assertThrows(IllegalArgumentException.class, () -> XdKbOps.taskUpdate(s,
                    folder.toString(), args("slug", "no-such-task", "append_body", "x")),
                    "unknown slug = the refusal");

            // THE CHANNELS LAND: the body fills, the labels replace, the status flips
            final Map<String, Object> answer = XdKbOps.taskUpdate(s, folder.toString(), args(
                    "slug", "pin-reminder",
                    "append_body", "перенесённое содержание напоминания",
                    "labels", "журнал,верификация",
                    "status", "WIP",
                    "title", "Напоминание (перенесено)"));
            assertEquals("task-update", answer.get("op"));
            assertEquals("WIP", answer.get("status"));
            assertEquals(2, ((java.util.List<?>) answer.get("labels")).size(),
                    "the csv labels both land");
        } finally {
            s.shutdown();
        }

        // THE COLD READ: the body paragraph exists, the acceptance survived
        // (the cascade keeps the anchored children), the searchtext syncs
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "tup-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            // the lazy fields (paragraphs/acceptances) need the LIVE transaction —
            // read everything inside it, roll back at the end
            final IXdStorageTransaction rtx = s2.beginTransaction(60_000L);
            final java.util.Collection<?> found = s2.load(TaskEntry.class, "by_slug",
                    bySlug("pin-reminder"), rtx);
            assertEquals(1, found.size(), "the task reads back by slug");
            final TaskEntry task = (TaskEntry) found.iterator().next();
            assertEquals(1, task.getParagraphs().size(), "the body paragraph landed");
            assertTrue(task.getParagraphs().get(0).getBody().contains("перенесённое содержание"),
                    "the transferred content is in the body");
            assertEquals(1, task.getAcceptances().size(),
                    "the acceptance stays anchored through the task update");
            assertEquals("WIP", task.getStatus().name(), "the status flip landed");
            assertEquals("Напоминание (перенесено)", task.getTitle(), "the title channel landed");
            rtx.rollback();
        } finally {
            s2.shutdown();
        }
    }
}
