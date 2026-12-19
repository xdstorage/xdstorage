package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 15 DBDIFF pins: the data-level diff of two storage folders — the records by
 * id, THE FIELD GRANULARITY, the exit contract (0 identical / 1 differences /
 * 2 usage / 3 cannot-read) and the --md printer. The scenario = the realistic
 * one: base A (the backup) vs base B (the live) — the live grew a document,
 * lost one, and changed another's description.
 */
@DisplayName("15 DBDIFF: the field-granular data diff of two folders")
public class XdStorageDataDiffPinTest {

    @TempDir
    Path temp;

    private void seedBase(final Path folder) throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "seed-" + System.nanoTime(), folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry kept = new DocumentEntry();
            kept.setProject(ProjectEntry.COMMON_PROJECT);
            kept.setSlug("kept-note");
            kept.setType(DocumentType.NOTE);
            kept.setDescription("unchanged description");
            kept.syncSearchText();
            s.save(kept, tx);
            final DocumentEntry changed = new DocumentEntry();
            changed.setProject(ProjectEntry.COMMON_PROJECT);
            changed.setSlug("changed-note");
            changed.setType(DocumentType.NOTE);
            changed.setDescription("the OLD description");
            changed.syncSearchText();
            s.save(changed, tx);
            final DocumentEntry removed = new DocumentEntry();
            removed.setProject(ProjectEntry.COMMON_PROJECT);
            removed.setSlug("removed-note");
            removed.setType(DocumentType.NOTE);
            removed.setDescription("exists only in A");
            removed.syncSearchText();
            s.save(removed, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    /** B = the byte-copy of A: the diff is BY ID, so the id spaces must align — an
     *  independent seed mismatches every auto-id and fakes changes instead of the
     *  addition. The mutations go through the engine on the copy. */
    private void copyFolder(final Path from, final Path to) throws Exception {
        try (final java.util.stream.Stream<Path> walk = Files.walk(from)) {
            walk.forEach(src -> {
                try {
                    final Path dst = to.resolve(from.relativize(src).toString());
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(dst);
                    } else {
                        Files.createDirectories(dst.getParent());
                        Files.copy(src, dst);
                    }
                } catch (final java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    @Test
    public void categoriesFieldGranularityExitContractAndMd() throws Exception {
        final Path a = temp.resolve("a");
        final Path b = temp.resolve("b");
        seedBase(a);

        // B = A: removed-note deleted, changed-note re-described, added-note created —
        // the mutations on the id-aligned copy (the realistic backup→live drift)
        Files.createDirectories(b);
        copyFolder(a, b);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "seedb-" + System.nanoTime(), b.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            DocumentEntry removed = null;
            DocumentEntry changed = null;
            for (final DocumentEntry d : s.load(DocumentEntry.class, r -> true, tx)) {
                if ("removed-note".equals(d.getSlug())) removed = d;
                if ("changed-note".equals(d.getSlug())) changed = d;
            }
            s.delete(removed, tx);
            changed.setDescription("the NEW description");
            changed.syncSearchText();
            s.update(changed, tx);
            final DocumentEntry added = new DocumentEntry();
            added.setProject(ProjectEntry.COMMON_PROJECT);
            added.setSlug("added-note");
            added.setType(DocumentType.NOTE);
            added.setDescription("exists only in B");
            added.syncSearchText();
            s.save(added, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // (1) the exit contract: 1 = differences
        final int code = XdStorageDataDiff.run(new String[]{a.toString(), b.toString()},
                System.out, System.err);
        assertEquals(XdStorageDataDiff.DIFFERENCES_FOUND, code, "the differences = exit 1");

        // (2) the identical pair = exit 0
        final int same = XdStorageDataDiff.run(new String[]{b.toString(), b.toString()},
                System.out, System.err);
        assertEquals(XdStorageDataDiff.IDENTICAL, same, "the identical pair = exit 0");

        // (3) the structured result: +1 −1 ~1, the field granularity on the changed
        final XdStorageDataDiff.Result result = XdStorageDataDiff.diff(a.toString(), b.toString());
        assertEquals(1, result.added, "one added (added-note)");
        assertEquals(1, result.removed, "one removed (removed-note)");
        assertEquals(1, result.changed, "one changed (changed-note)");
        assertTrue(result.byClass.containsKey("io.github.xdstorage.model.DocumentEntry"));
        final XdStorageDataDiff.RecordDiff changed = result.byClass
                .get("io.github.xdstorage.model.DocumentEntry").stream()
                .filter(d -> d.kind == '~').findFirst().get();
        assertEquals(1, changed.fieldChanges.size(), "only the description changed");
        assertEquals("description", changed.fieldChanges.get(0).field);
        assertTrue(changed.fieldChanges.get(0).now.contains("NEW"),
                "the new value named: " + changed.fieldChanges.get(0).now);
    }

    @Test
    public void usageAndUnreadableExitCodes() {
        assertEquals(XdStorageDataDiff.USAGE, XdStorageDataDiff.run(
                new String[]{}, System.out, System.err), "no args = usage exit 2");
        assertEquals(XdStorageDataDiff.CANNOT_READ, XdStorageDataDiff.run(
                new String[]{"/nonexistent-a", "/nonexistent-b"}, System.out, System.err),
                "the unreadable folders = exit 3");
    }

    @Test
    public void mdPrinterProducesMarkdownReport() throws Exception {
        final Path a = temp.resolve("md-a");
        final Path b = temp.resolve("md-b");
        seedBase(a);
        // B = the copy of A + the added record (COMMON_PROJECT rides in the copy —
        // re-saving it here would be the «is exists» refusal).
        copyFolder(a, b);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "md-" + System.nanoTime(), b.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final DocumentEntry added = new DocumentEntry();
            added.setProject(ProjectEntry.COMMON_PROJECT);
            added.setSlug("md-added");
            added.setType(DocumentType.NOTE);
            added.setDescription("the md printer probe");
            added.syncSearchText();
            s.save(added, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        final java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        final int code = XdStorageDataDiff.run(new String[]{a.toString(), b.toString(), "--md"},
                new java.io.PrintStream(buf, true, java.nio.charset.StandardCharsets.UTF_8), System.err);
        assertEquals(XdStorageDataDiff.DIFFERENCES_FOUND, code);
        final String report = buf.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(report.contains("# data-diff: +1"), "the md headline: " + report);
        assertTrue(report.contains("md-added"), "the added record named");
        assertTrue(report.contains("| id | kind | field | was | now |"), "the md table shape");
    }
}
