package io.github.xdstorage.serialization;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE WRAPPER-TYPE LEAK PIN (2026-12-19, the live KB audit): the lazy children
 * of an AutoSave collection arrive at the writer as the observability wrappers
 * (IdObservableWrapper EXTENDS the entity) — the item node wrote
 * {@code type: 'io.github.xdstorage.code.<Entity>_<hash>IdObservableWrapper'}
 * instead of the entity FQCN. The hash-suffixed name resolves ONLY while the
 * entity's shape stays byte-stable: ANY recompile with a shape change orphans
 * every reference-bearing fragment («unreadable base file» on the open — the
 * live base carried 437 such documents). THE CONTRACT: the collection item's
 * recorded type = the ENTITY FQCN (the canonical name), never the wrapper.
 */
@DisplayName("Serialization: collection items record the ENTITY type, not the wrapper")
public class XdStorageWrapperTypeLeakPinTest {

    @TempDir
    Path temp;

    @Test
    public void collectionItemsRecordEntityTypeNotWrapper() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("wtyp-"
                + System.nanoTime(), db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().build());
        try {
            // (1) the save with the children (the cascade inserts them)
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final KbDoc doc = new KbDoc();
            doc.setSlug("wtyp-doc");
            final KbParagraph p = new KbParagraph();
            p.setBody("the body");
            doc.getParagraphs().add(p);
            storage.save(doc, tx);
            storage.commitTransaction(tx);

            // (2) the REOPEN + the lazy touch: the children hydrate AS THE WRAPPERS —
            // the leak's exact shape (the second save serializes the touched list)
            storage.shutdown();
            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("wtyp-open-"
                    + System.nanoTime(), db.toString(), 128, FilesFormat.YAML,
                    XdStorageConfig.builder().build());
            final IXdStorageTransaction tx2 = reopened.beginTransaction(60_000L);
            final KbDoc loaded = reopened.load(KbDoc.class, doc.getId(), tx2);
            assertTrue(loaded.getParagraphs().size() == 1, "the children hydrate");
            loaded.getParagraphs().get(0).setBody("the touched body");
            reopened.update(loaded, tx2);
            reopened.commitTransaction(tx2);
            reopened.shutdown();

            // (3) THE PIN: the persisted fragment's paragraph item = the ENTITY type
            final Path fragment = Files.list(db.resolve("data").resolve("KbDoc"))
                    .filter(f -> f.getFileName().toString().endsWith(".yaml")).findFirst().get();
            final String yaml = new String(Files.readAllBytes(fragment),
                    java.nio.charset.StandardCharsets.UTF_8);
            final StringBuilder allTypes = new StringBuilder();
            for (final String line : yaml.split("\n")) {
                if (line.trim().startsWith("type:")) {
                    allTypes.append(line.trim()).append(" | ");
                }
            }
            assertTrue(yaml.contains(KbParagraph.class.getName()),
                    "the entity FQCN recorded for the child item; ALL types: " + allTypes);
            assertFalse(yaml.contains("code.KbParagraph_"),
                    "NO wrapper spelling in the recorded types: "
                    + collectWrapperLines(yaml));
        } finally {
            storage.shutdown();
        }
    }

    private static String collectWrapperLines(final String yaml) {
        final StringBuilder sb = new StringBuilder();
        for (final String line : yaml.split("\n")) {
            if (line.contains("code.") && line.contains("Wrapper")) {
                sb.append(line.trim()).append(" | ");
            }
        }
        return sb.toString();
    }

    private static void assertFalse(final boolean condition, final String message) {
        org.junit.jupiter.api.Assertions.assertFalse(condition, message);
    }
}
