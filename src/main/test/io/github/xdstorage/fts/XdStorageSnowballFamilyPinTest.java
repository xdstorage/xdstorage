package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.fts.index.XdStorageSnowballRussianStemmer;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 79 SNOWBALL (docs/tasks/2.3.0/79-snowball-inhouse.md): THE FAMILY PINS — the
 * real user's tears from the live probes, now healed by the in-house Snowball
 * Russian stemmer. The unit part = the stem identities; the E2E part = the FTS
 * search across the whole stack (the analyzer seam feeds the index and the
 * query alike). The SUPPLETIVE honesty: день/дня/дни = different historical
 * roots (ден-/дн-) — no suffix algorithm merges suppletion; the minimal pair
 * день/деньги MUST stay apart (the tests pin the actual behavior).
 */
@DisplayName("79 SNOWBALL: the RU families hold; the minimal pairs stay apart")
public class XdStorageSnowballFamilyPinTest {

    @Test
    @DisplayName("unit: база-family one stem; файл-family one stem; день/деньги apart")
    public void familyStems() {
        // THE USER'S TEAR #1: «базой» was its own family, «базу» never joined
        final String sBase = stem("база");
        for (final String form : new String[]{"базы", "базу", "базе", "базой", "баз"}) {
            assertEquals(sBase, stem(form),
                    "«база» and «" + form + "» = the same family now");
        }
        // THE USER'S TEAR #2: файлы/файлов/файлам split from файл/файла
        final String sFile = stem("файл");
        for (final String form : new String[]{"файла", "файлы", "файлов", "файлом",
                "файле", "файлам"}) {
            assertEquals(sFile, stem(form),
                    "«файл» and «" + form + "» = the same family now");
        }
        // the suppletive honesty: день/дня/дни = the documented limitation
        assertNotEquals(stem("день"), stem("дня"),
                "the suppletive пары stay split (the exception-table territory)");
        // THE MINIMAL PAIR: день ≠ деньги (the false merge = the worse sin)
        assertNotEquals(stem("день"), stem("деньги"),
                "день and деньги = different words, different stems");
        // новый-family
        assertEquals(stem("новый"), stem("нового"));
        assertEquals(stem("новый"), stem("новые"));
    }

    private static String stem(final String w) {
        return XdStorageSnowballRussianStemmer.stem(w);
    }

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
    @DisplayName("E2E: the search «базой» finds the document with «база» (the user's original complaint)")
    public void e2eFamilySearch() throws Exception {
        final Path folder = temp.resolve("fam");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "fam", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Doc a = new Doc();
            a.setBody("описание базы данных и её структуры");
            s.save(a, tx);
            final Doc b = new Doc();
            b.setBody("заметка про автоматизацию деплоя");
            s.save(b, tx);
            s.commitTransaction(tx);

            // THE USER'S EXACT COMPLAINT: the search by the oblique form («базой»)
            // used to find only the notes carrying the exact form — now the family
            // search finds «база»-documents regardless of the case form
            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            final Collection<?> byBase =
                    s.find(Doc.class, null, "база", 10, false, qtx);
            assertEquals(1, byBase.size(), "the nominative finds the base-note");
            final Collection<?> byInstr =
                    s.find(Doc.class, null, "базой", 10, false, qtx);
            assertEquals(1, byInstr.size(),
                    "the instrumental finds it too (the family search)");
            qtx.rollback();
        } finally {
            s.shutdown();
        }
    }

    @TempDir
    Path temp;
}
