package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SEARCHFIX 70, PHASE-0 repro: BUG-4 — StoreAsSingleObject + a search index = the
 * trees are created but stay EMPTY (the prototype's claim: every query returns all
 * the records ignoring the criteria, the full scan). THE PROTOTYPE ALSO SAW «load
 * returns everything» — on a SingleObject policy the plain load has NO index path at
 * all (the full scan is the designed answer), so the claim needs the SEARCH outcome
 * separated from the LOAD outcome. This probe: the seed under SingleObject + the
 * search-index → the find with a criterion → the observed outcome (the matrix cell).
 */
@DisplayName("PHASE-0 repro BUG-4: StoreAsSingleObject + search-индекс — наблюдаемое поведение")
public class XdStorageSingleObjectSearchReproTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    @XdStorageObjectSearchIndex(indexName = "doc_by_title", indexFieldNames = {"title"}, t = 16)
    public static class Doc {
        @XdStorageObjectId
        private String id;
        private String title;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(final String title) { this.title = title; }
    }

    @TempDir
    Path folder;

    @Test
    @DisplayName("SingleObject + search: seed → find(EQUALS title) — что отвечает движок")
    public void singleObjectSearch_TheObservedOutcome() throws Exception {
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("so-repro-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            for (int i = 0; i < 4; i++) {
                final Doc d = new Doc();
                d.setId("doc-" + i);
                d.setTitle("title-" + i);
                storage.save(d, tx);
            }
            storage.commitTransaction(tx);

            int found = -1;
            String outcome;
            try {
                final IXdStorageTransaction qtx = storage.beginTransaction(60_000L);
                found = storage.load(Doc.class, "doc_by_title",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.EQUALS, "title-2"), null), qtx).size();
                qtx.rollback();
                outcome = "served " + found;
            } catch (final Exception e) {
                outcome = "REFUSED: " + e;
            }
            System.out.println("[SR70-BUG4] VERDICT: " + outcome);
            // the probe documents the observed cell (the phase-3 contract decides)
            assertTrue(found == 1 || found == 0 || found == 4,
                    "the observed SingleObject search outcome: " + outcome);
            assertEquals(1, found, "the contract: only title-2 matches");
        } finally {
            storage.shutdown();
        }
    }
}
