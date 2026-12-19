package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.TaskStatus;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.fts.XdStorageStringTermsHit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE KB DOMAIN MODEL pins (the owner's io.github.xdstorage.model estate, the
 * comfort round 2026-12-18). The contract under test:
 *
 * <ol>
 * <li>the paragraphs/acceptances = OWN RECORDS (StoreAsClassObjects + the
 * AutoSave cascade) — one save of the parent upserts the whole graph and
 * backfills the generated child ids into the SAME instances;</li>
 * <li>the paragraph BODIES of BOTH families (the task's and the document's)
 * are full-text searchable — a StoreWithParentObject child never passes
 * through the save path, so its FTS fields would be dead;</li>
 * <li>the unique slugs veto the duplicates by name (by_slug on Task/Document,
 * by_title on Project);</li>
 * <li>a reopen hydrates the child collections lazily (LoadByGetMethod) and the
 * acceptance toggle survives the save (the write tx loads FRESH — the same
 * instance across txs trips the concurrent-modification guard);</li>
 * <li>a document saved without an explicit project lands in the well-known
 * "common" record (the COMMON_PROJECT constant is the default parent).</li>
 * </ol>
 */
@DisplayName("KB model: the cascade graph, the FTS over the bodies, the unique slugs, the common project")
public class XdStorageKbModelPinTest {

    @TempDir
    Path folder;

    private static final String BODY_WORD = "gravitation";
    private static final String DOC_BODY_WORD = "geodesic";
    private static final String TASK_SLUG = "kb-model-pin";
    private static final String DOC_SLUG = "kb-model-doc";

    private static TaskEntry task(final String slug) {
        final TaskEntry task = new TaskEntry();
        task.setProject(ProjectEntry.COMMON_PROJECT);
        task.setSlug(slug);
        task.setTrain("2.3.0");
        task.setTitle("The KB model pin");
        task.setStatus(TaskStatus.OPEN);
        task.setLabels(Arrays.asList("kb-model", "pin"));
        task.setAuthor("zcode-main");
        final TaskParagraphEntry first = new TaskParagraphEntry();
        first.setTitle("The summary");
        first.setBody("The model keeps " + BODY_WORD + " inside the paragraph body.");
        final TaskParagraphEntry second = new TaskParagraphEntry();
        second.setTitle("The second");
        second.setBody("The second paragraph rides the same cascade.");
        task.setParagraphs(Arrays.asList(first, second));
        final TaskAcceptanceEntry fts = new TaskAcceptanceEntry();
        fts.setCriteria("the FTS finds the body word");
        final TaskAcceptanceEntry veto = new TaskAcceptanceEntry();
        veto.setCriteria("the unique slug vetoes the duplicate");
        task.setAcceptances(Arrays.asList(fts, veto));
        return task;
    }

    private static DocumentEntry document() {
        final DocumentEntry doc = new DocumentEntry();
        doc.setSlug(DOC_SLUG);
        doc.setType(DocumentType.NOTE);
        doc.setTitle("The KB document pin");
        doc.setLabels(Arrays.asList("kb-model"));
        final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
        paragraph.setTitle("The doc body");
        paragraph.setBody("The document paragraph mentions " + DOC_BODY_WORD + " once.");
        doc.setParagraphs(Arrays.asList(paragraph));
        return doc;
    }

    private static XdStorageSearchQuery eq(final Object value) {
        return new XdStorageSearchQuery(
                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value), null);
    }

    private Path db() {
        return folder.resolve("db");
    }

    private IXdFileStorage open() {
        return XdStorageProvider.newOrGetFileStorage(
                "kbpin-" + UUID.randomUUID(), db().toString(), 128, FilesFormat.YAML);
    }

    /** The seed: the "common" project (the well-known explicit id) + the task with
     *  the nested graph + the default-parent document — one tx, then shutdown. */
    private void seedAndClose() throws Exception {
        final IXdFileStorage storage = open();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry seededTask = task(TASK_SLUG);
            seededTask.syncSearchText();
            storage.save(seededTask, tx);
            final DocumentEntry seededDoc = document();
            seededDoc.syncSearchText();
            storage.save(seededDoc, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    public void nestedCreateBackfillsChildIdsFtsSeesBodiesAndVetoesDuplicateSlug() throws Exception {
        final IXdFileStorage storage = open();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TaskEntry saved = task(TASK_SLUG);
            saved.syncSearchText();
            final DocumentEntry savedDoc = document();
            savedDoc.syncSearchText();
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            storage.save(saved, tx);
            storage.save(savedDoc, tx);
            storage.commitTransaction(tx);

            // the generated child ids backfill the SAME instances (the AutoSave contract)
            assertNotNull(saved.getParagraphs().get(0).getId(), "the paragraph id backfilled");
            assertNotNull(saved.getParagraphs().get(1).getId(), "the second paragraph id backfilled");
            assertNotNull(saved.getAcceptances().get(0).getId(), "the acceptance id backfilled");
        } finally {
            storage.shutdown();
        }

        // the reopen = the committed catalogue (the cross-session FTS flow)
        final IXdFileStorage reopened = open();
        try {
            final IXdStorageTransaction readTx = reopened.beginTransaction(60_000L);
            assertEquals(1, reopened.find(TaskEntry.class, null, BODY_WORD, 10, false, readTx)
                    .size(), "the task body word found via the TaskEntry pointer");
            assertEquals(1, reopened.find(DocumentEntry.class, null, DOC_BODY_WORD, 10, false, readTx)
                    .size(), "the document body word found via the DocumentEntry pointer");
            assertEquals(0, reopened.find(TaskParagraphEntry.class, null, BODY_WORD, 10, false, readTx)
                    .size(), "the paragraphs exited the FTS");
            reopened.rollbackTransaction(readTx);

            // the unique by_slug veto names the index
            final IXdStorageTransaction vetoTx = reopened.beginTransaction(60_000L);
            final XdStorageException veto = assertThrows(XdStorageException.class,
                    () -> reopened.save(task(TASK_SLUG), vetoTx));
            assertTrue(veto.getMessage().contains("by_slug"),
                    "the veto names the index: " + veto.getMessage());
            reopened.rollbackTransaction(vetoTx);
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    public void reopenHydratesGraphAndCommonProjectResolves() throws Exception {
        seedAndClose();
        final IXdFileStorage storage = open();
        try {
            // READ tx: the hydration asserts + the parent resolve; a read tx ROLLS BACK
            final IXdStorageTransaction readTx = storage.beginTransaction(60_000L);
            final TaskEntry probe = storage.load(TaskEntry.class, "by_slug", eq(TASK_SLUG), readTx)
                    .iterator().next();
            assertEquals(2, probe.getParagraphs().size(), "the paragraphs hydrate lazily");
            assertEquals(2, probe.getAcceptances().size(), "the acceptances hydrate lazily");

            final DocumentEntry doc = storage.load(DocumentEntry.class, "by_slug", eq(DOC_SLUG), readTx)
                    .iterator().next();
            final ProjectEntry parent = doc.getProject();
            assertNotNull(parent, "the default parent resolves");
            assertEquals("common", parent.getId(), "the document lands in the common project");
            storage.rollbackTransaction(readTx);

            // WRITE tx: a FRESH load + the toggle + the cascade save (the tool pattern —
            // the existing id routes through update(), the facade save() = insert-only)
            final IXdStorageTransaction writeTx = storage.beginTransaction(60_000L);
            final TaskEntry loaded = storage.load(TaskEntry.class, "by_slug", eq(TASK_SLUG), writeTx)
                    .iterator().next();
            loaded.getAcceptances().get(0).setDone(true);
            storage.update(loaded, writeTx);
            storage.commitTransaction(writeTx);

            // READ tx: the toggle survived the cascade update
            final IXdStorageTransaction reTx = storage.beginTransaction(60_000L);
            final TaskEntry after = storage.load(TaskEntry.class, "by_slug", eq(TASK_SLUG), reTx)
                    .iterator().next();
            assertTrue(after.getAcceptances().get(0).isDone(), "the toggle survives the cascade update");
            storage.rollbackTransaction(reTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    public void ftsIndexNameScopesKbGraphs() throws Exception {
        // 58 FTIDXSCOPE over the KB model: the named FTS indexes (task-index /
        // document-index) are real scopes now — the first live client of the feature
        seedAndClose();
        final IXdFileStorage storage = open();
        try {
            final IXdStorageTransaction readTx = storage.beginTransaction(60_000L);
            assertEquals(1, storage.find(TaskEntry.class, "task-index", BODY_WORD, 10, false, readTx)
                    .size(), "the task-index scope finds the task body word");
            assertEquals(0, storage.find(DocumentEntry.class, "document-index", BODY_WORD, 10, false, readTx)
                    .size(), "the task body word does not leak into the document-index scope");
            assertEquals(1, storage.find(DocumentEntry.class, "document-index", DOC_BODY_WORD, 10, false, readTx)
                    .size(), "the document-index scope finds the document body word");
            assertEquals(0, storage.find(TaskEntry.class, "task-index", DOC_BODY_WORD, 10, false, readTx)
                    .size(), "the doc body word does not leak into the task-index scope");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }
}
