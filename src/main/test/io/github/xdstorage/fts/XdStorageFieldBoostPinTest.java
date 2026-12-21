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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 84 FTBOOST (docs/tasks/2.3.0/80-kb-friction-audit.md, the owner's «качество
 * важное очень свойство при поиске»): the FIELD BOOST — matches in the title
 * outrank matches in the body at the same BM25 tier. The field name carries the
 * semantics: title/slug ×3, description ×2, labels ×1.5, the rest ×1. The pin:
 * two documents, one with the query word in the title, one in the body — the
 * title-document ranks FIRST. The boost = the multiplier on the raw BM25 score,
 * applied AFTER the best-field attribution (the enrichCard runs before
 * enrichPhase2 in the search loop).
 */
@DisplayName("84 FTBOOST: title matches outrank body matches")
public class XdStorageFieldBoostPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @Test
    @DisplayName("the title-document ranks before the body-document for the same query")
    public void titleMatchOutranksBodyMatch() throws Exception {
        final Path folder = temp.resolve("boost");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "boost", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            // The body-match doc: the query word in the body ONLY
            final Doc bodyDoc = new Doc();
            bodyDoc.setTitle("про деплой и мониторинг");
            bodyDoc.setBody("длинный текст про инфраструктуру и настройку серверов "
                    + "с упоминанием кластеров");
            s.save(bodyDoc, tx);
            // The title-match doc: the query word in BOTH title and body
            final Doc titleDoc = new Doc();
            titleDoc.setTitle("кластеры: архитектура и настройка");
            titleDoc.setBody("кластеры — это группы серверов для оркестрации");
            s.save(titleDoc, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            final Collection<?> hits =
                    s.find(Doc.class, null, "кластеры", 10, false, qtx);
            assertEquals(2, hits.size(), "both documents found");
            final Iterator<?> it = hits.iterator();
            final XdStorageStringTermsHit first = (XdStorageStringTermsHit) it.next();
            final XdStorageStringTermsHit second = (XdStorageStringTermsHit) it.next();
            assertEquals("кластеры: архитектура и настройка",
                    ((Doc) first.getObject()).getTitle(),
                    "the FIRST hit = the title-match doc");
            assertEquals("про деплой и мониторинг",
                    ((Doc) second.getObject()).getTitle(),
                    "the SECOND hit = the body-match doc");
            assertTrue(first.getScore() > second.getScore(),
                    "the title-match score > the body-match score");
            qtx.rollback();
        } finally {
            s.shutdown();
        }
    }
}
