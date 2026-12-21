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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 83 AUDIT2 (docs/tasks/2.3.0/83-audit2-external.md, the real user's findings):
 * (1) THE TAGS FROM LABELS — the KB model carries the tags in `labels`
 * (DocumentEntry.labels); the cards answered tags:[] while the records held the
 * labels. probeTags now probes getTags THEN getLabels, the first non-empty wins.
 * (2) THE GIANT-NOTE CAP — the 300K-char note made the card seconds-long (the
 * user's 1.4-2.6 s); the enrichment now reads the first 60K chars per field,
 * marks enrichmentCapped, and the BEYOND-CAP matches still FIND the document
 * (the index = the full text) but the card counts stay head-based.
 */
@DisplayName("83 AUDIT2: the tags ride labels; the giant cards capped and marked")
public class XdStorageFullTextTagsAndCapPinTest {

    @TempDir
    Path temp;

    /** The KB shape: the tags live in LABELS, there is NO getTags method. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class KbDoc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String searchText;
        private List<String> labels;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getSearchText() { return searchText; }
        public void setSearchText(String searchText) { this.searchText = searchText; }
        public List<String> getLabels() { return labels; }
        public void setLabels(List<String> labels) { this.labels = labels; }
    }

    @Test
    @DisplayName("the labels surface as tags on the cards; the beyond-cap matches mark enrichmentCapped")
    public void labelsSurfaceAndGiantsCap() throws Exception {
        final Path folder = temp.resolve("tagscap");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "tagscap", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(120_000L);
            final KbDoc small = new KbDoc();
            small.setSearchText("заметка про руны и стемминг");
            final List<String> labels = new ArrayList<>(java.util.Arrays.asList("руны", "справочник"));
            small.setLabels(labels);
            s.save(small, tx);

            // THE GIANT: the head carries «голова», the marker «хвост» sits beyond 60K
            final StringBuilder big = new StringBuilder();
            while (big.length() < 64000) {
                big.append("голова документа повторяется здесь ");
            }
            big.append("хвост-за-капом");
            final KbDoc giant = new KbDoc();
            giant.setSearchText(big.toString());
            giant.setLabels(new ArrayList<>(java.util.Arrays.asList("гигант")));
            s.save(giant, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction qtx = s.beginTransaction(120_000L);
            // (1) THE TAGS FROM LABELS: the small doc's card carries the labels
            final Collection<?> smallHits =
                    s.find(KbDoc.class, null, "руны", 10, false, qtx);
            assertEquals(1, smallHits.size());
            final XdStorageStringTermsHit smallHit =
                    (XdStorageStringTermsHit) smallHits.iterator().next();
            assertTrue(smallHit.getTags().contains("руны"),
                    "the labels surface as tags on the card");
            assertFalse(smallHit.isEnrichmentCapped(), "the small doc = not capped");

            // (2) THE GIANT: the beyond-cap marker word FINDS (the index = the full
            // text), the card = capped + head-based counts
            final Collection<?> giantHits =
                    s.find(KbDoc.class, null, "хвост-за-капом", 10, false, qtx);
            assertEquals(1, giantHits.size(),
                    "the beyond-cap word still finds the document");
            final XdStorageStringTermsHit giantHit =
                    (XdStorageStringTermsHit) giantHits.iterator().next();
            assertTrue(giantHit.isEnrichmentCapped(),
                    "the giant doc's card = marked capped");
            assertFalse(giantHit.getWordCounts().containsKey("хвост-за-капом"),
                    "the beyond-cap form is not in the head-based counts");
            assertTrue(giantHit.getTags().contains("гигант"),
                    "the giant doc's labels surface too");
            qtx.rollback();
        } finally {
            s.shutdown();
        }
    }
}
