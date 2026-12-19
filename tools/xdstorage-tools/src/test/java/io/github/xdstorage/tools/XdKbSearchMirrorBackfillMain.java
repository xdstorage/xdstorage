package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 64→SEARCH-MIRROR: the one-shot backfill of the SEARCH MIRRORS on the live
 * KB base (~/xdstore-kb): for every DocumentEntry — searchText = description +
 * the paragraph bodies; for every TaskEntry — searchText = title + statusNote +
 * the paragraph bodies. The paragraphs EXITED the FTS (the annotations removed —
 * the search pointer = the owner class); their stale catalogue postings are
 * dropped by `fts-rebuild` AFTER this run.
 *
 * <p>THE CONTRACT: the update path re-embeds the FTS fields atomically (the old
 * terms OUT via the before-image, the new IN) — so the re-save of every record
 * migrates the catalogue in place. The unchanged records (searchText already
 * current) skip the write. THE SEAT: run between the sidecar generations.
 *
 * <p>Run: java -cp &lt;the tools test classpath&gt; XdKbSearchMirrorBackfillMain
 * /home/evgeny/xdstore-kb</p>
 */
public final class XdKbSearchMirrorBackfillMain {

    private XdKbSearchMirrorBackfillMain() {
    }

    public static void main(final String[] args) throws Exception {
        final Path folder = Path.of(args.length > 0 ? args[0] : "/home/evgeny/xdstore-kb");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "mirror-backfill-" + System.nanoTime(), folder.toString(), 256, FilesFormat.YAML);
        try {
            int docs = 0, docsChanged = 0;
            final IXdStorageTransaction tx = s.beginTransaction(120_000L);
            for (final DocumentEntry doc : s.load(DocumentEntry.class, r -> true, tx)) {
                docs++;
                final String before = doc.getSearchText();
                final StringBuilder sb = new StringBuilder();
                if (doc.getDescription() != null && !doc.getDescription().isBlank()) {
                    sb.append(doc.getDescription()).append('\n');
                }
                for (final DocumentParagraphEntry p : doc.getParagraphs()) {
                    if (p.getBody() != null && !p.getBody().isBlank()) {
                        sb.append(p.getBody()).append('\n');
                    }
                }
                final String mirror = sb.toString().trim();
                if (!mirror.equals(before)) {
                    doc.setSearchText(mirror);
                    doc.setUpdated(java.time.LocalDateTime.now());
                    s.update(doc, tx);
                    docsChanged++;
                }
            }
            s.commitTransaction(tx);
            System.out.println("documents: " + docs + " scanned, " + docsChanged + " mirrors written");

            int tasks = 0, tasksChanged = 0;
            final IXdStorageTransaction ttx = s.beginTransaction(120_000L);
            for (final TaskEntry task : s.load(TaskEntry.class, r -> true, ttx)) {
                tasks++;
                final StringBuilder sb = new StringBuilder();
                if (task.getTitle() != null && !task.getTitle().isBlank()) {
                    sb.append(task.getTitle()).append('\n');
                }
                if (task.getStatusNote() != null && !task.getStatusNote().isBlank()) {
                    sb.append(task.getStatusNote()).append('\n');
                }
                for (final io.github.xdstorage.model.TaskParagraphEntry p : task.getParagraphs()) {
                    if (p.getBody() != null && !p.getBody().isBlank()) {
                        sb.append(p.getBody()).append('\n');
                    }
                }
                final String mirror = sb.toString().trim();
                if (!mirror.equals(nullSafe(task.getSearchText()))) {
                    task.setSearchText(mirror);
                    task.setUpdated(java.time.LocalDateTime.now());
                    s.update(task, ttx);
                    tasksChanged++;
                }
            }
            s.commitTransaction(ttx);
            System.out.println("tasks: " + tasks + " scanned, " + tasksChanged + " mirrors written");
        } finally {
            s.shutdown();
        }
        System.out.println("NEXT STEP: fts-rebuild " + folder + " (the paragraphs exit the catalogue)");
    }

    private static String nullSafe(final String v) {
        return v == null ? "" : v;
    }
}
