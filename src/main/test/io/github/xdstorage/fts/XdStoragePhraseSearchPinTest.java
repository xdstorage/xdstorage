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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 84 PHRASE (docs/tasks/2.3.0/80-kb-friction-audit.md, the owner's approved
 * «фразовый поиск»): the quoted phrase in the query = the precision operator.
 * The phrase words must appear as an ORDERED SUBSEQUENCE of the document's
 * stemmed token stream — not merely as a bag of matched stems.
 *
 * The pin: three documents — one with the contiguous phrase, one with the same
 * words scattered (the stems match but the order is wrong), one without the
 * words at all. The quoted query finds only the contiguous document.
 * The non-quoted query finds both stem-matching documents.
 */
@DisplayName("84 PHRASE: quoted phrase = the ordered subsequence post-filter")
public class XdStoragePhraseSearchPinTest {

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
    @DisplayName("quoted phrase finds the contiguous doc; scattered words = filtered out")
    public void phraseVsScattered() throws Exception {
        final Path folder = temp.resolve("phrase");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "phrase", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            // The contiguous doc: «настройка кластеров» appears in order
            final Doc contiguous = new Doc();
            contiguous.setBody("описание настройки кластеров для продакшена");
            s.save(contiguous, tx);
            // The scattered doc: same stems but wrong order — «кластеров» before «настройка»
            final Doc scattered = new Doc();
            scattered.setBody("кластеров настройка требует внимания");
            s.save(scattered, tx);
            // The unrelated doc: neither word present
            final Doc unrelated = new Doc();
            unrelated.setBody("что-то совсем другое");
            s.save(unrelated, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);

            // THE QUOTED PHRASE: only the contiguous document passes
            final Collection<?> phraseHits =
                    s.find(Doc.class, null, "\"настройка кластеров\"", 10, false, qtx);
            assertEquals(1, phraseHits.size(),
                    "the quoted phrase = only the contiguous doc");
            final XdStorageStringTermsHit phraseHit =
                    (XdStorageStringTermsHit) phraseHits.iterator().next();
            assertEquals("описание настройки кластеров для продакшена",
                    ((Doc) phraseHit.getObject()).getBody(),
                    "the contiguous doc found");

            // THE NON-QUOTED SEARCH: both stem-matching docs pass (the OR default)
            final Collection<?> orHits =
                    s.find(Doc.class, null, "настройка кластеров", 10, false, qtx);
            assertEquals(2, orHits.size(),
                    "the non-quoted search finds both (the stem search = no phrase filter)");

            qtx.rollback();
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("the phrase with stop-word gap still matches (the gap-tolerant subsequence)")
    public void phraseWithStopWordGap() throws Exception {
        final Path folder = temp.resolve("phrase-gap");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "phrase-gap", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            // The document: «настройка и кластеров» — the stop word «и» intervenes
            // between the phrase tokens. The stop words are dropped by the analyzer,
            // so the subsequence check still passes (gap-tolerant).
            final Doc doc = new Doc();
            doc.setBody("описание настройки и кластеров для работы");
            s.save(doc, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            final Collection<?> hits =
                    s.find(Doc.class, null, "\"настройка кластеров\"", 10, false, qtx);
            assertEquals(1, hits.size(),
                    "the stop-word gap between the phrase tokens = still matches");
            qtx.rollback();
        } finally {
            s.shutdown();
        }
    }
}
