package io.github.xdstorage.model;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DESCRIBE 2.3.0/65 (docs/tasks/2.3.0/65-describe-wrapper-hygiene.md): THE
 * DERIVED-CLASS REGISTRY pins. The engine's persistence machinery (the FTS
 * catalogue records included) is rebuildable index state, not the application's
 * data: the registry ({@link XdStorageModelDescriptor#isMachinery}) names it, the
 * MODEL.yaml generation excludes it, describe() marks every row with
 * {@code machinery: true|false} (the legacy bases whose model file still lists
 * the machinery rows read as {@code machinery: true} — nothing breaks). The
 * cold-reopen shape throughout: the second open in the test = the COLD path (the
 * wrappers re-derived, the caches empty), the shape the earlier wrapper bugs
 * hid behind.
 */
@DisplayName("65 DESCRIBE: the derived-class registry — the machinery named, marked, excluded")
public class XdStorageDerivedClassRegistryPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    @XdStorageObjectSearchIndex(indexName = "by_title", indexFieldNames = {"title"})
    public static class RegistryNote {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @Test
    @DisplayName("the fresh base: no machinery rows, describe marks machinery:false, the cold reopen serves")
    public void freshBaseExcludesMachineryAndServesColdReopen() throws Exception {
        final Path folder = temp.resolve("fresh");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "registry-pin", folder.toString(), 128, FilesFormat.YAML); // line length pad
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final RegistryNote note = new RegistryNote();
            note.setTitle("registry pin probe");
            note.setBody("the body written before the reopen");
            s.save(note, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // THE COLD REOPEN: the wrappers re-derived, the FTS manager rebuilt
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "registry-pin-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            // (a) the model rows: the machinery excluded at the generation — the
            // catalogue record the save created must NOT appear as a class row,
            // and every row carries machinery:false
            final Map<String, Object> model = XdAgentStore.describe(folder);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> rows = (List<Map<String, Object>>) model.get("classes");
            assertEquals(1, rows.size(),
                    "only the application class in the model: " + rows);
            assertTrue(String.valueOf(rows.get(0).get("class")).endsWith("RegistryNote"),
                    "the application row named: " + rows.get(0).get("class"));
            assertFalse(Boolean.TRUE.equals(rows.get(0).get("machinery")),
                    "the application row is not machinery");
            for (final Map<String, Object> row : rows) {
                assertFalse(Boolean.TRUE.equals(row.get("machinery")),
                        "no machinery rows on the fresh base: " + row);
                assertTrue(row.containsKey("machinery"), "every row carries the flag");
            }

            // (b) the cold FTS find (the manager's getEntityClass path over the
            // re-derived wrappers — the postings name the ENTITY)
            final IXdStorageTransaction rtx = cold.beginTransaction(60_000L);
            final Collection<?> hits = cold.find(RegistryNote.class, null, "registry", 50, rtx);
            assertFalse(hits.isEmpty(), "the cold fulltext find answers");
            rtx.commit();

            // (c) the criteria search over the cold wrappers
            final IXdStorageTransaction ctx = cold.beginTransaction(60_000L);
            final Collection<RegistryNote> found = cold.load(RegistryNote.class, "by_title",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS,
                    "registry pin probe"), null), ctx);
            assertEquals(1, found.size(), "the criteria search answers cold");
            ctx.commit();

            // (d) the save of a NEW record over the cold wrappers (the write path's
            // getEntityClass on the instance class)
            final IXdStorageTransaction wtx = cold.beginTransaction(60_000L);
            final RegistryNote second = new RegistryNote();
            second.setTitle("second probe");
            second.setBody("written after the reopen");
            cold.save(second, wtx);
            cold.commitTransaction(wtx);
        } finally {
            cold.shutdown();
        }
    }

    @Test
    @DisplayName("the legacy model file: the machinery rows marked machinery:true, nothing breaks")
    public void legacyModelRowIsMarkedNotBroken() throws Exception {
        final Path folder = temp.resolve("legacy");
        Files.createDirectories(folder);
        final String modelText = "model:\n"
                + "  formatVersion: '2'\n"
                + "classes:\n"
                + "- class: 'io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue'\n"
                + "  policy: 'StoreAsSingleObject'\n"
                + "  fields: {}\n"
                + "- class: 'io.github.xdstorage.model.DocumentEntry'\n"
                + "  policy: 'StoreAsClassObjects'\n"
                + "  fields: {}\n";
        Files.write(folder.resolve("MODEL.yaml"), modelText.getBytes("UTF-8"));

        final Map<String, Object> model = XdAgentStore.describe(folder);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> rows = (List<Map<String, Object>>) model.get("classes");
        assertEquals(2, rows.size());
        final boolean catalogueMarked = Boolean.TRUE.equals(rows.get(0).get("machinery"));
        final boolean modelRowUnmarked = !Boolean.TRUE.equals(rows.get(1).get("machinery"));
        assertTrue(catalogueMarked, "the machinery row carries machinery:true");
        assertTrue(modelRowUnmarked, "the application row carries machinery:false");
    }

    @Test
    @DisplayName("the registry itself: the machinery packages named, the application namespaces not")
    public void registryAnswers() {
        assertTrue(XdStorageModelDescriptor.isMachinery(
                "io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue"));
        assertTrue(XdStorageModelDescriptor.isMachinery(
                io.github.xdstorage.btree.XdStorageBTree.class));
        assertTrue(XdStorageModelDescriptor.isMachinery(
                "io.github.xdstorage.resource.SomeRecord"));
        assertFalse(XdStorageModelDescriptor.isMachinery(
                "io.github.xdstorage.model.DocumentEntry"));
        assertFalse(XdStorageModelDescriptor.isMachinery((String) null));
        assertFalse(XdStorageModelDescriptor.isMachinery("com.example.User"));
    }
}
