package io.github.xdstorage.serialization.yaml;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * THE META-SERIAL PIN (task 18, the C3 vanished-write root): the writer stamps
 * the serial in the META line («# xdstorage-meta serial=N tx=…») and the EOF
 * line = the bare sentinel WITHOUT the serial. THE OLD PARSER read only the
 * EOF form — never matched — returned MAX_VALUE = the compaction treated every
 * resource journal as retainer-less and DROPPED ALL THE COMMIT MARKERS → the
 * next replay skipped the journaled records (the senior-java soak finding
 * 2026-12-29: the write ok:true → kill -9 → the restart → NOT FOUND). The fix:
 * the serial = read from the META line too — the compaction retains the
 * markers the replay needs.
 */
@DisplayName("the meta-serial trailer: the compaction retention reads the serial the writer stamps")
public class XdStorageCommitJournalMetaSerialPinTest {

    @TempDir
    Path temp;

    @Test
    public void metaLineSerialRetainsTheMarker() throws Exception {
        final Path journal = temp.resolve("DocumentEntry-314-journal.yaml");
        // THE EXACT LIVE SHAPE (the senior-java DocumentEntry-314, 2026-12-29):
        // the serial = in the META line, the EOF = the bare sentinel
        Files.write(journal, (
                "- record:\n"
                + "  serial: 5\n"
                + "  op: UPSERT\n"
                + "  id: '314'\n"
                + "\n"
                + "# xdstorage-meta serial=5 tx=43390deb-0ffc-49c0-a2e8-2843d4a4f306\n"
                + "# xdstorage-eof\n").getBytes(StandardCharsets.UTF_8));

        final long lowest = XdStorageTxCommitJournal.lowestSerialOfResourceJournal(journal);
        assertEquals(5L, lowest,
                "the meta-line serial = read (the old parser = MAX_VALUE = the compaction"
                        + " dropped the marker → the replay skipped the record)");
    }

    @Test
    public void legacyEofSerialStillReads() throws Exception {
        final Path journal = temp.resolve("legacy-journal.yaml");
        // THE LEGACY EOF FORM stays supported (the old-format journals)
        Files.write(journal, (
                "- record:\n"
                + "  serial: 7\n"
                + "  op: UPSERT\n"
                + "  id: '7'\n"
                + "\n"
                + "# xdstorage-eof serial=7 tx=legacy\n"
                + "# xdstorage-eof\n").getBytes(StandardCharsets.UTF_8));

        final long lowest = XdStorageTxCommitJournal.lowestSerialOfResourceJournal(journal);
        assertEquals(7L, lowest, "the legacy EOF-serial form still reads");
    }

    @Test
    public void mixedFilesKeepTheLowest() throws Exception {
        final Path metaForm = temp.resolve("meta-form.yaml");
        final Path legacyForm = temp.resolve("legacy-form.yaml");
        Files.write(metaForm, (
                "# xdstorage-meta serial=5 tx=abc\n# xdstorage-eof\n").getBytes(StandardCharsets.UTF_8));
        Files.write(legacyForm, (
                "- record:\n  serial: 3\n\n# xdstorage-eof serial=3 tx=def\n# xdstorage-eof\n")
                .getBytes(StandardCharsets.UTF_8));

        assertEquals(5L, XdStorageTxCommitJournal.lowestSerialOfResourceJournal(metaForm),
                "the meta form reads its own serial");
        assertEquals(3L, XdStorageTxCommitJournal.lowestSerialOfResourceJournal(legacyForm),
                "the legacy form reads its own serial");
    }
}
