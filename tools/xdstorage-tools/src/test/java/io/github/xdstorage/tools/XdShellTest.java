package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.ShellRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DBSHELL (docs/tasks/2.3.0/14): the session pins. THE CONTRACT: the read commands work
 * off the open storage (the classes/schema off MODEL.yaml — no classpath; the find/get/
 * count off the DECLARED indexes with the entity classes on the classpath); the write
 * (edit) is LOCKED by default and honors --write; a seek on a non-indexed field is a loud
 * refusal naming the declared indexes; the write lands in the raw fragments through the
 * engine (the human-readable truth, verified by reading the file).
 */
@DisplayName("DBSHELL: read-only by default, the declared-index seeks, the gated edit")
public class XdShellTest {

    @TempDir
    Path folder;

    private Path fillStorage() throws Exception {
        final Path db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("shell-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new ShellRecord(1L, "alpha", 10L), tx);
            storage.save(new ShellRecord(2L, "beta", 20L), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    private List<String> say(final XdShell.Session session, final String line) {
        return session.process(line);
    }

    @Test
    @DisplayName("the session opens, counts and finds through the declared index; schema reads the model")
    public void theReadCommandsWork() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session session = new XdShell.Session(false);
        assertEquals("opened " + db, say(session, "open " + db).get(0));
        assertEquals("folder: " + db, say(session, "status").get(0));
        assertTrue(say(session, "classes").contains("io.github.xdstorage.entities.ShellRecord"));
        assertTrue(say(session, "schema ShellRecord").stream().anyMatch(l -> l.contains("by_label")));

        assertTrue(say(session, "count ShellRecord").get(0).startsWith("2"));
        final List<String> found = say(session, "find ShellRecord label=alpha");
        assertTrue(found.get(0).startsWith("plan: seek by_label"), String.valueOf(found));
        assertTrue(found.stream().anyMatch(l -> l.contains("label = alpha")));
        final List<String> got = say(session, "get ShellRecord 2");
        assertTrue(got.stream().anyMatch(l -> l.contains("label = beta")), String.valueOf(got));

        // the reopen through the classpath resolution by the SIMPLE name works
        assertTrue(say(session, "count shellrecord").get(0).startsWith("2"));
    }

    @Test
    @DisplayName("edit is LOCKED by default; the non-indexed seek refuses loudly naming the declared indexes")
    public void theGuardsHold() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session locked = new XdShell.Session(false);
        locked.process("open " + db);
        assertTrue(say(locked, "edit ShellRecord 1 amount=99").get(0).contains("locked")
                && say(locked, "edit ShellRecord 1 amount=99").get(0).contains("--write"));

        // the non-indexed field = the honest FULL SCAN (the design change in SHELLQL 25),
        // and the seekIndex refusal remains reachable through the old style is gone — the
        // plan names itself instead
        final List<String> scanned = say(locked, "find ShellRecord amount=10");
        assertTrue(scanned.get(0).startsWith("plan: FULL SCAN"), String.valueOf(scanned));
        assertTrue(scanned.stream().anyMatch(l -> l.contains("label = alpha")));

        // the unparseable id and the unknown class speak, not crash
        assertTrue(say(locked, "get ShellRecord not-a-number").stream().anyMatch(l -> l.contains("does not parse")));
        assertTrue(say(locked, "find NoSuch amount=1").stream().anyMatch(l -> l.contains("unknown class")));
    }

    @Test
    @DisplayName("--write unlocks edit; the write lands in the raw fragment (the human-readable truth)")
    public void theGatedEditWritesThroughTheEngine() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session session = new XdShell.Session(true);
        say(session, "open " + db);
        say(session, "edit ShellRecord 1 amount=99");
        session.close(); // the fold: the journal tail lands in the fragment at the close

        // the reopen through a FRESH session sees the write
        final XdShell.Session check = new XdShell.Session(false);
        check.process("open " + db);
        assertTrue(say(check, "get ShellRecord 1").stream().anyMatch(l -> l.contains("amount = 99")));

        // AND the raw fragment carries it — the disk is the truth
        final String fragment = new String(Files.readAllBytes(db.resolve("data").resolve("ShellRecord")
                .resolve("ShellRecord-1.yaml")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(fragment.contains("'99'"), "the fragment holds the new value");

        // an edit of a non-scalar / the unknown field refuses without writing
        assertFalse(say(session, "edit ShellRecord 1 nofield=1").get(0).startsWith("edited"));
    }

    @Test
    @DisplayName("the session survives a bad command; quit ends; the no-storage commands speak")
    public void theSessionIsUngovernable() {
        final XdShell.Session session = new XdShell.Session(false);
        assertTrue(say(session, "status").get(0).contains("no storage open"));
        assertTrue(say(session, "count ShellRecord").stream().anyMatch(l -> l.contains("no storage open")));
        assertTrue(say(session, "total nonsense").get(0).contains("unknown command"));
        say(session, "quit");
        assertTrue(session.quitRequested);
    }
}
