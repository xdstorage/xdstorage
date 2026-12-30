package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE FTS SWITCH PIN (the collab task fts-disable-switch, the owner's decision:
 * the ENGINE level — «нам незачем платить если пользоваться не будем»): the
 * ftsEnabled=false open skips the whole full-text machinery — the FTS-annotated
 * classes write and read as the plain records, no embed, no term catalogues,
 * the write path pays nothing — and the search/status refuse HONESTLY naming
 * the disable (never a silent zero). The re-enable: the new writes embed; the
 * records written in the dark stay un-embedded until fts-rebuild (the honest
 * miss, not a crash).
 */
@DisplayName("the FTS switch: the disabled open writes plain and refuses the search honestly")
public class XdStorageFtsDisabledPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @Test
    @DisplayName("the disabled open: the writes skip the embed, the search/status refuse honestly")
    public void theDisabledOpenPaysNothing() throws Exception {
        final Path folder = temp.resolve("disabled");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "fts-disabled", folder.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().ftsEnabled(false).build());
        try {
            assertFalse(s.isFtsEnabled(), "the disabled open reports the switch");
            // THE WRITE: the FTS-annotated record saves as the plain record
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Doc doc = new Doc();
            doc.setBody("the searchable needle gravitation");
            s.save(doc, tx);
            s.commitTransaction(tx);
            // THE READ: the record fully readable through the record queries
            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            assertEquals(1L, s.load(Doc.class, rtx).size(),
                    "the record survives the disabled open");
            s.rollbackTransaction(rtx);
            // THE SEARCH: the honest refusal naming the config — never a silent zero
            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            final XdStorageException refused = assertThrows(XdStorageException.class,
                    () -> s.find(Doc.class, null, "gravitation", 10, qtx));
            s.rollbackTransaction(qtx);
            assertTrue(refused.getMessage().contains("DISABLED")
                            && refused.getMessage().contains("ftsEnabled=false"),
                    "the refusal names the disable: " + refused.getMessage());
            // THE STATUS: the same honest refusal (the surfaces translate to DISABLED)
            final XdStorageException statusRefused = assertThrows(XdStorageException.class,
                    () -> s.fullTextStatus(Doc.class));
            assertTrue(statusRefused.getMessage().contains("DISABLED"),
                    "the status probe refuses the same way: " + statusRefused.getMessage());
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("the re-enable: the new writes embed; the dark-written records need fts-rebuild")
    public void theReEnableEmbedsTheNewWrites() throws Exception {
        final Path folder = temp.resolve("reenable");
        // the dark phase: the record written while disabled
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "fts-re-dark", folder.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().ftsEnabled(false).build());
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Doc dark = new Doc();
            dark.setBody("the dark-written record chandelier");
            s.save(dark, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        // the light phase: the enabled open — the new write embeds and finds
        s = XdStorageProvider.newOrGetFileStorage(
                "fts-re-light", folder.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().ftsEnabled(true).build());
        try {
            assertTrue(s.isFtsEnabled(), "the enabled open reports the switch");
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Doc lit = new Doc();
            lit.setBody("the light-written record lighthouse");
            s.save(lit, tx);
            s.commitTransaction(tx);
            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            assertEquals(1, s.find(Doc.class, null, "lighthouse", 10, qtx).size(),
                    "the light-written record embeds and finds");
            assertEquals(0, s.find(Doc.class, null, "chandelier", 10, qtx).size(),
                    "the dark-written record = the honest miss (the fts-rebuild heals)");
            s.rollbackTransaction(qtx);
        } finally {
            s.shutdown();
        }
    }
}
