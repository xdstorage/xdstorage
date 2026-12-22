package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 73 SEARCHFIX (docs/tasks/2.3.0/73-search-workarounds.md, the QWEN addendum
 * #16): THE EXITED-CLASS HYGIENE + THE POSTING-KEY COLLISION. Two defects lived
 * in one catalogue: (1) a class that carried FTS fields once and lost them (the
 * model moved the searchable text to the owner/mirror class — the live KB base:
 * the paragraph bodies mirror into DocumentEntry.searchText) left STALE postings
 * that answered the search as shell cards (score=0.0, the words empty — the live
 * run: DocumentParagraphEntry ids 397/901); (2) the leaf's documents map keyed
 * by the BARE id while the id spaces are PER-CLASS — the pin caught the live
 * shape: the injected PlainDoc#777 posting REPLACED the indexed FtsDoc#777
 * posting on the same root (the pre-fix persisted catalogue held one entry).
 * The fix = the composite class#id posting key everywhere (the write, the
 * search reader, both retraction sites) + the load-at-open strip of the
 * resolved-but-not-FTS classes + the query-time guard (the honest scoped zero).
 */
@DisplayName("73 SEARCHFIX: the composite posting key + the exited-class strip + the honest scoped zero")
public class XdStorageFullTextExitedClassStripPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class FtsDoc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    /** The exited shape: the record persists, the class carries NO FTS fields. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class PlainDoc {
        @XdStorageObjectId
        private Long id;
        private String name;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
    }

    private static void injectStalePosting(final IXdFileStorage s, final long plainId)
            throws Exception {
        // the raw persisted catalogue: the stale posting names PlainDoc under the
        // root «alpha» — the exact pre-migration shape (the record resolves, the
        // class carries no FTS fields anymore). The id = THE SAME 777 the indexed
        // FtsDoc carries — the pre-fix bare-id key replaced the FtsDoc posting
        // with this one; the composite key keeps both apart.
        final IXdStorageTransaction tx = s.beginTransaction(60_000L);
        try {
            final XdStorageStringTermsCatalogue catalogue = s.load(
                    XdStorageStringTermsCatalogue.class, XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID, tx);
            final XdStorageStringTermsLeaf leaf = catalogue.getOrCreateRoot("alpha");
            leaf.addDocument(String.valueOf(plainId), PlainDoc.class.getName(),
                    new HashSet<>(Arrays.asList("alpha")));
            s.update(catalogue, tx);
            s.commitTransaction(tx);
        } catch (final Exception failure) {
            s.rollbackTransaction(tx);
            throw failure;
        }
    }

    @Test
    @DisplayName("same-id cross-class postings coexist; the exited-class strip + the guard answer honestly")
    public void exitedClassPostingsStripAndGuard() throws Exception {
        final Path folder = temp.resolve("strip");
        final IXdFileStorage first = XdStorageProvider.newOrGetFileStorage(
                "strip-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = first.beginTransaction(60_000L);
            final FtsDoc doc = new FtsDoc();
            doc.setId(777L);   // THE COLLISION SHAPE: the per-class allocators both
            doc.setBody("alpha");   // count from zero — the equal ids across the
            first.save(doc, tx);    // classes are the norm, not the exception
            final PlainDoc plain = new PlainDoc();
            plain.setId(777L);
            plain.setName("bravo");
            first.save(plain, tx);
            first.commitTransaction(tx);
            injectStalePosting(first, plain.getId());
        } finally {
            first.shutdown();
        }

        // THE COLD REOPEN: the load-at-open strip runs before the catalogue is
        // published; the scoped finds answer honestly
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "strip-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            // (a) the query-time guard: the class without FTS fields = the honest
            // zero (the legacy shape answered the shell card here)
            IXdStorageTransaction tx = cold.beginTransaction(60_000L);
            assertTrue(cold.find(PlainDoc.class, null, "alpha", 10, false, tx).isEmpty(),
                    "the exited class answers the honest zero");
            tx.rollback();

            // (b) the collision immunity: the indexed class keeps its hit — the
            // pre-fix bare-id key had PlainDoc#777 replace FtsDoc#777 silently
            tx = cold.beginTransaction(60_000L);
            final java.util.Collection<?> kept =
                    cold.find(FtsDoc.class, null, "alpha", 10, false, tx);
            assertEquals(1, kept.size(), "the indexed class keeps its hit on the shared id");
            tx.rollback();

            // (c) the strip persists: the next FTS write saves the stripped graph
            final IXdStorageTransaction wtx = cold.beginTransaction(60_000L);
            final FtsDoc second = new FtsDoc();
            second.setBody("alpha two");
            cold.save(second, wtx);
            cold.commitTransaction(wtx);
        } finally {
            cold.shutdown();
        }

        // (d) the raw persisted catalogue: no posting names the exited class, the
        // indexed class keeps both documents under the composite keys
        final IXdFileStorage third = XdStorageProvider.newOrGetFileStorage(
                "strip-3", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction probe = third.beginTransaction(60_000L);
            final XdStorageStringTermsCatalogue persisted = third.load(
                    XdStorageStringTermsCatalogue.class, XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID, probe);
            // 74 L2: the strip persists at the open itself now (the per-record writes
            // never touch the base) — the persisted base answers no PlainDoc and no
            // FtsDoc (the indexed postings live in the delta below)
            int plainPostings = 0;
            final java.util.Set<String> baseKeys = new HashSet<>();
            for (final XdStorageStringTermsLeaf leaf : persisted.getRoots().values()) {
                for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                    if (PlainDoc.class.getName().equals(posting.getValue())) {
                        plainPostings++;
                    } else {
                        baseKeys.add(posting.getKey());
                    }
                }
            }
            // 74 L2: the delta carries the write-hot postings — the same composite
            // key contract, the same no-PlainDoc contract
            final io.github.xdstorage.fts.index.XdStorageStringTermsDelta persistedDelta = third.load(
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class,
                    io.github.xdstorage.fts.index.XdStorageStringTermsDelta.FTS_DELTA_ID, probe);
            final java.util.Set<String> ftsKeys = new HashSet<>();
            for (final XdStorageStringTermsLeaf leaf : persistedDelta.getRoots().values()) {
                for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                    if (PlainDoc.class.getName().equals(posting.getValue())) {
                        plainPostings++;
                    } else {
                        // 73: the composite key = the fqcn + '#' + the id; the same
                        // document rides several roots (one posting per root) — the
                        // DISTINCT keys = the documents
                        assertTrue(posting.getKey().startsWith(FtsDoc.class.getName() + "#"),
                                "the composite key shape: " + posting.getKey());
                        ftsKeys.add(posting.getKey());
                    }
                }
            }
            third.rollbackTransaction(probe);
            assertEquals(0, plainPostings, "the stale posting left the persisted catalogue");
            assertEquals(2, ftsKeys.size(), "both indexed documents under the composite keys");
            assertTrue(baseKeys.stream().noneMatch(k -> k.startsWith(PlainDoc.class.getName())),
                    "the base keeps no exited-class postings either");
            // and the guard still answers zero on the fresh open
            final IXdStorageTransaction tx = third.beginTransaction(60_000L);
            assertTrue(third.find(PlainDoc.class, null, "alpha", 10, false, tx).isEmpty(),
                    "the guard answers zero on the fresh open too");
            tx.rollback();
            final IXdStorageTransaction rtx = third.beginTransaction(60_000L);
            assertEquals(2, third.find(FtsDoc.class, null, "alpha", 10, false, rtx).size(),
                    "both indexed documents answer");
            rtx.rollback();
        } finally {
            third.shutdown();
        }
    }
}
