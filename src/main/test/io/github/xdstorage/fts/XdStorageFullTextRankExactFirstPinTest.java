package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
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
import java.util.Iterator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 76 RUSTEM (the rank half; docs/tasks/2.3.0/76-russian-stem-families.md):
 * THE EXACT MATCHES OUTRANK THE FUZZY AT THE SAME MATCHED-COUNT LEVEL. The
 * real user's case: the query «рукой» ranked the note with «щукой» (the fuzzy
 * neighbor, the Damerau distance 1) FIRST and the note with the exact word
 * second — the BM25 idf favors the RARE fuzzy root over the exact match. The
 * fuzzy = the degraded confidence: the rank = the matched-count, then the
 * exact-over-fuzzy, then the score. The pin uses the long nonsense stems
 * (the 3-char stems sit in the exact-only tier — the typo scan never fires
 * there, the user's short-stem tears = the separate stemmer round 79).
 */
@DisplayName("76 RUSTEM: the exact match outranks its fuzzy neighbor at the same count")
public class XdStorageFullTextRankExactFirstPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Note {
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
    @DisplayName("the exact «руководство» doc ranks before the fuzzy «щуководство» doc")
    public void exactOutranksFuzzy() throws Exception {
        final Path folder = temp.resolve("rank");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "rank", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            // THE FUZZY DOC SAVED FIRST (the pre-fix inversion was order-sensitive —
            // the rare-root idf won regardless; the pin proves the rank, not the luck)
            final Note fuzzy = new Note();
            fuzzy.setBody("щуководство хранит редкий корень");
            s.save(fuzzy, tx);
            final Note exact = new Note();
            exact.setBody("руководство проекта описывает семью слова");
            s.save(exact, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            final Collection<?> hits = s.find(Note.class, null, "руководство", 10, false, qtx);
            qtx.rollback();
            assertEquals(2, hits.size(), "both the exact and the fuzzy neighbor answer");
            final Iterator<?> it = hits.iterator();
            final XdStorageStringTermsHit first = (XdStorageStringTermsHit) it.next();
            final XdStorageStringTermsHit second = (XdStorageStringTermsHit) it.next();
            assertFalse(first.isFuzzy(), "the FIRST hit = the exact match");
            assertTrue(second.isFuzzy(), "the SECOND hit = the fuzzy neighbor");
            assertTrue(((Note) first.getObject()).getBody().contains("руководство"),
                    "the first hit's document carries the exact word");
        } finally {
            s.shutdown();
        }
    }
}
