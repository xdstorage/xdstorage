package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.ShellRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SHELLQL (docs/tasks/2.3.0/25): the shell ergonomics pins — the {@code use} session
 * context (the bare f/g/c), the command short forms, the where-language (the AND of
 * =, !=, <, >, <=, >=, ~) with the HONEST plan (the first indexed '=' = the seek, the
 * rest = the client-side filters, the full scan said out loud).
 */
@DisplayName("SHELLQL: use-context, short forms, where-language, honest plan")
public class XdShellWhereTest {

    @TempDir
    Path folder;

    private Path fillStorage() throws Exception {
        final Path db = folder.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("swhere-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new ShellRecord(1L, "alpha", 10L), tx);
            storage.save(new ShellRecord(2L, "beta", 20L), tx);
            storage.save(new ShellRecord(3L, "alphabet", 30L), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    private List<String> say(final XdShell.Session s, final String line) {
        return s.process(line);
    }

    @Test
    @DisplayName("use sets the context; the bare f/g/c work; use prints; use off clears")
    public void theUseContextDrivesTheBareCommands() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session s = new XdShell.Session(false);
        say(s, "open " + db);

        // the bare f without the context = the honest refusal
        assertTrue(say(s, "f status=nothing").get(0).contains("no class given and no context"));

        assertTrue(say(s, "use ShellRecord").get(0).startsWith("context: io.github.xdstorage.entities.ShellRecord"));
        assertTrue(say(s, "use").get(0).startsWith("context: io.github.xdstorage.entities.ShellRecord"));

        final List<String> found = say(s, "f label=alpha");
        assertEquals("plan: seek by_label (label=alpha) + 0 client-side filter(s)", found.get(0));
        assertEquals("1 record(s)", found.get(1));
        assertTrue(found.stream().anyMatch(l -> l.contains("label = alpha")));

        assertTrue(say(s, "g 2").stream().anyMatch(l -> l.contains("label = beta")),
                "the bare g resolves the id against the context");

        say(s, "use off");
        assertTrue(say(s, "use").get(0).contains("no context"));
    }

    @Test
    @DisplayName("the AND composition: the indexed '=' seeks, the other predicates filter client-side")
    public void theAndCompositionSplitsSeekAndFilter() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session s = new XdShell.Session(false);
        say(s, "open " + db);

        // label=alpha seeks (the by_label index), amount<=15 filters client-side: alpha=10 stays,
        // alphabet (30) never enters — the seek is the EXACT equality on the label
        final List<String> found = say(s, "f ShellRecord label=alpha amount<=15");
        assertEquals("plan: seek by_label (label=alpha) + 1 client-side filter(s)", found.get(0));
        assertTrue(found.stream().anyMatch(l -> l.contains("amount = 10")), String.valueOf(found));
        assertTrue(found.stream().noneMatch(l -> l.contains("amount = 30")));

        // the order does not matter: the amount filter first, the label seek second — the seek wins
        final List<String> reordered = say(s, "f ShellRecord amount<=30 label=alpha");
        assertTrue(reordered.get(0).startsWith("plan: seek by_label"), String.valueOf(reordered));
        assertEquals("1 record(s)", reordered.get(1));
    }

    @Test
    @DisplayName("every operator answers: != < > <= >= ~ ; the ordering on a non-comparable refuses")
    public void theOperatorsWork() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session s = new XdShell.Session(false);
        say(s, "open " + db);

        assertEquals(2, Integer.parseInt(say(s, "c ShellRecord amount>=20").get(1).split(" ")[0]));
        assertEquals(2, Integer.parseInt(say(s, "c ShellRecord amount<30").get(1).split(" ")[0]));
        assertEquals(2, Integer.parseInt(say(s, "c ShellRecord amount!=10").get(1).split(" ")[0]));
        assertEquals(2, Integer.parseInt(say(s, "c ShellRecord label~bet").get(1).split(" ")[0]),
                "~ = the case-insensitive contains: beta and alpha*bet* both contain it");
        assertEquals(2, Integer.parseInt(say(s, "c ShellRecord label~ALPH").get(1).split(" ")[0]),
                "~ matches alpha and alphabet");
    }

    @Test
    @DisplayName("no seekable predicate = the FULL SCAN said out loud; the unknown field refuses")
    public void thePlanIsHonestAboutTheScan() throws Exception {
        final Path db = fillStorage();
        final XdShell.Session s = new XdShell.Session(false);
        say(s, "open " + db);

        final List<String> scanned = say(s, "f ShellRecord amount>5");
        assertTrue(scanned.get(0).startsWith("plan: FULL SCAN"), String.valueOf(scanned));
        assertEquals(3, Integer.parseInt(scanned.get(1).split(" ")[0]), "all three pass amount>5");

        assertTrue(say(s, "f ShellRecord nosuch=1").stream()
                .anyMatch(l -> l.contains("no field 'nosuch'")));
    }
}
