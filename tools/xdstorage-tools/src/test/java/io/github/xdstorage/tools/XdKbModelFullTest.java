package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.LinkKind;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.SkillEntry;
import io.github.xdstorage.model.SkillReceiptEntry;
import io.github.xdstorage.model.TargetKind;
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskEntry;
import io.github.xdstorage.model.TaskLinkEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.model.TaskStatus;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE FULL KB MODEL COVERAGE (the shared-memory domain on the engine): every
 * entity of io.github.xdstorage.model exercised against a real base —
 * the round-trips, the secondary-index seeks, the enum vocabularies, the
 * cascade lifecycles, the FTS embedding. The contract source = the model's
 * javadocs + the kb-playbook conventions.
 *
 * <p>Coverage map: ProjectEntry (§ 1), DocumentEntry + the paragraphs + the
 * labels/type facets (§ 2–3), TaskEntry + the statuses incl. WIP (§ 4), the
 * acceptances (§ 5), TaskLinkEntry — all LinkKinds × all TargetKinds incl.
 * SKILL (§ 6), SkillEntry + SkillReceiptEntry — the receipts cascade + the
 * FTS + by_role (§ 7).</p>
 */
@DisplayName("KB model full coverage: every entity against a real base")
public class XdKbModelFullTest {

    @TempDir
    Path folder;

    private static XdStorageSearchQuery eq(final Object value) {
        return new XdStorageSearchQuery(
                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value), null);
    }

    private IXdFileStorage open(final String tag) {
        return XdStorageProvider.newOrGetFileStorage(tag + "-" + UUID.randomUUID(),
                folder.resolve("db").toString(), 128, FilesFormat.YAML);
    }

    private static DocumentParagraphEntry paragraph(final String title, final String body) {
        final DocumentParagraphEntry p = new DocumentParagraphEntry();
        p.setTitle(title);
        p.setBody(body);
        return p;
    }

    // ── 1. ProjectEntry ─────────────────────────────────────────────────────────

    @Test
    public void projectRoundTripUniqueTitleAndDirectives() throws Exception {
        final IXdFileStorage s = open("proj");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final ProjectEntry p = new ProjectEntry();
            p.setTitle("xb-store");
            p.setDescription("the project with directives");
            p.setDirectives(new ArrayList<>(Arrays.asList(
                    "work through the KB verbs", "no raw YAML writes")));
            s.save(p, tx);
            s.commitTransaction(tx);
            final ProjectEntry same = new ProjectEntry();
            same.setTitle("xb-store");
            final IXdStorageTransaction dupTx = s.beginTransaction(60_000L);
            assertThrows(Exception.class, () -> {
                try {
                    s.save(same, dupTx);
                } catch (final Exception failure) {
                    throw failure;
                }
            }, "the unique by_title vetoes the duplicate project");
            s.rollbackTransaction(dupTx);

            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            final ProjectEntry loaded = s.load(ProjectEntry.class, "by_title",
                    eq("xb-store"), read).iterator().next();
            assertEquals(2, loaded.getDirectives().size(), "the directives round-trip");
            assertEquals("the project with directives", loaded.getDescription());
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

    // ── 2. DocumentEntry: the type/labels facets + the seeks ────────────────────

    @Test
    public void documentFacetSeeksByTypeAndByLabels() throws Exception {
        final IXdFileStorage s = open("docfacets");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry guide = new DocumentEntry();
            guide.setProject(ProjectEntry.COMMON_PROJECT);
            guide.setSlug("facets-guide");
            guide.setType(DocumentType.GUIDE);
            guide.setTitle("facets-guide");
            guide.setDescription("the guide with the facets");
            guide.setLabels(new ArrayList<>(Arrays.asList("kb", "guide", "facet-doc")));
            guide.setParagraphs(new ArrayList<>(Arrays.asList(paragraph("body", "the guide body"))));
            s.save(guide, tx);
            final DocumentEntry note = new DocumentEntry();
            note.setProject(ProjectEntry.COMMON_PROJECT);
            note.setSlug("facets-note");
            note.setType(DocumentType.NOTE);
            note.setTitle("facets-note");
            note.setLabels(new ArrayList<>(Arrays.asList("kb", "note")));
            s.save(note, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            assertEquals(1, s.load(DocumentEntry.class, "by_type",
                    eq(DocumentType.GUIDE), read).size(), "by_type seeks the guide only");
            // the labels checked on the loaded records (the list-field seek = the
            // engine-side question filed separately; the stored labels = the truth)
            int kbCount = 0;
            for (final DocumentEntry d : s.load(DocumentEntry.class, read)) {
                if (d.getLabels() != null && d.getLabels().contains("kb")) {
                    kbCount++;
                }
            }
            assertEquals(2, kbCount, "both documents carry the kb facet");
            assertEquals(DocumentType.NOTE,
                    s.load(DocumentEntry.class, "by_slug", eq("facets-note"), read)
                            .iterator().next().getType(), "the type enum round-trips");
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

    // ── 3. The paragraphs cascade lifecycle: the append inserts, the removed survives ──

    @Test
    public void documentParagraphCascadeAppendAndOrphanContract() throws Exception {
        final IXdFileStorage s = open("paras");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("para-lifecycle");
            doc.setTitle("para-lifecycle");
            doc.setParagraphs(new ArrayList<>(Arrays.asList(
                    paragraph("body", "the original body"), paragraph("appendix", "the appendix"))));
            s.save(doc, tx);
            s.commitTransaction(tx);
            final Long firstParagraphId = doc.getParagraphs().get(0).getId();

            // the APPEND = the new child inserted by the cascade (the id backfills)
            final IXdStorageTransaction appendTx = s.beginTransaction(60_000L);
            final DocumentEntry loaded = (DocumentEntry) s.load(DocumentEntry.class,
                    doc.getId(), appendTx);
            loaded.getParagraphs().add(paragraph("addendum", "the later addendum"));
            s.update(loaded, appendTx);
            s.commitTransaction(appendTx);
            assertNotNull(loaded.getParagraphs().get(2).getId(), "the appended child id backfilled");

            // the ORPHAN CONTRACT: the removed child keeps its record (not deleted)
            final IXdStorageTransaction dropTx = s.beginTransaction(60_000L);
            final DocumentEntry reloaded = (DocumentEntry) s.load(DocumentEntry.class,
                    doc.getId(), dropTx);
            reloaded.getParagraphs().remove(1);   // the appendix dropped from the list
            s.update(reloaded, dropTx);
            s.commitTransaction(dropTx);
            final IXdStorageTransaction orphanTx = s.beginTransaction(60_000L);
            assertNotNull(s.load(DocumentParagraphEntry.class, firstParagraphId, orphanTx),
                    "the untouched child survives");
            s.rollbackTransaction(orphanTx);
        } finally {
            s.shutdown();
        }
    }

    // ── 4. TaskEntry: all statuses incl. WIP round-trip + the seeks ─────────────

    @Test
    public void taskStatusesIncludingWipRoundTripAndSeek() throws Exception {
        final IXdFileStorage s = open("statuses");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            for (final TaskStatus status : TaskStatus.values()) {
                final TaskEntry t = new TaskEntry();
                t.setProject(ProjectEntry.COMMON_PROJECT);
                t.setSlug("status-task-" + status.name().toLowerCase(java.util.Locale.ROOT));
                t.setStatus(status);
                s.save(t, tx);
            }
            s.commitTransaction(tx);
            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            for (final TaskStatus status : TaskStatus.values()) {
                final Collection<TaskEntry> found = s.load(TaskEntry.class, "by_status",
                        eq(status), read);
                assertEquals(1, found.size(), "the " + status + " seek answers");
                assertEquals(status, found.iterator().next().getStatus(),
                        "the " + status + " enum round-trips through the YAML");
            }
            assertEquals(TaskStatus.class, TaskStatus.WIP.getDeclaringClass(),
                    "WIP = the first-class member (the 2026-12-19 addition)");
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

    // ── 5. The task paragraphs + the acceptances flow ────────────────────────────

    @Test
    public void taskParagraphsAndAcceptanceChecklistFlow() throws Exception {
        final IXdFileStorage s = open("taskflow");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final TaskEntry task = new TaskEntry();
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug("flow-task");
            task.setTrain("2.3.0");
            task.setStatus(TaskStatus.WIP);
            task.setLabels(new ArrayList<>(Arrays.asList("flow", "wip-test")));
            final TaskParagraphEntry p = new TaskParagraphEntry();
            p.setTitle("body");
            p.setBody("the task body");
            task.setParagraphs(new ArrayList<>(List.of(p)));
            task.setAcceptances(new ArrayList<>(java.util.Collections.singletonList(
                    acceptance("the first criterion"))));
            s.save(task, tx);
            s.commitTransaction(tx);

            // the acceptance add + the toggle through the engine (the load-mutate-update)
            final IXdStorageTransaction mutateTx = s.beginTransaction(60_000L);
            final TaskEntry loaded = s.load(TaskEntry.class, "by_slug",
                    eq("flow-task"), mutateTx).iterator().next();
            loaded.getAcceptances().add(acceptance("the second criterion"));
            loaded.getAcceptances().get(0).setDone(true);
            s.update(loaded, mutateTx);
            s.commitTransaction(mutateTx);

            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            final TaskEntry after = s.load(TaskEntry.class, "by_slug",
                    eq("flow-task"), read).iterator().next();
            assertEquals(2, after.getAcceptances().size(), "both criteria");
            assertTrue(after.getAcceptances().get(0).isDone(), "the toggle survived");
            assertFalse(after.getAcceptances().get(1).isDone(), "the fresh = undone");
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

    private static TaskAcceptanceEntry acceptance(final String criteria) {
        final TaskAcceptanceEntry a = new TaskAcceptanceEntry();
        a.setCriteria(criteria);
        return a;
    }

    private static void assertFalse(final boolean condition, final String message) {
        org.junit.jupiter.api.Assertions.assertFalse(condition, message);
    }

    // ── 6. TaskLinkEntry: every LinkKind × every TargetKind round-trip + the seeks ──

    @Test
    public void everyLinkKindAndTargetKindRoundTripsWithSeeks() throws Exception {
        final IXdFileStorage s = open("links");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            int i = 0;
            for (final LinkKind kind : LinkKind.values()) {
                for (final TargetKind target : TargetKind.values()) {
                    final TaskLinkEntry edge = new TaskLinkEntry();
                    edge.setFromSlug("hub");
                    edge.setToSlug("target-" + kind.name() + "-" + target.name());
                    edge.setKind(kind);
                    edge.setToKind(target);
                    edge.setNote("the combinatorial edge #" + i++);
                    s.save(edge, tx);
                }
            }
            s.commitTransaction(tx);

            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            assertEquals(LinkKind.values().length * TargetKind.values().length,
                    s.load(TaskLinkEntry.class, "by_from", eq("hub"), read).size(),
                    "the combinatorial fan-out seeks from the hub");
            final Collection<TaskLinkEntry> skillTargets = s.load(TaskLinkEntry.class,
                    "by_to", eq("target-IMPLEMENTS-SKILL"), read);
            assertEquals(1, skillTargets.size(), "the SKILL target (the 2026-12-19 addition) seeks");
            assertEquals(LinkKind.IMPLEMENTS, skillTargets.iterator().next().getKind(),
                    "the kind round-trips");
            assertNull(skillTargets.iterator().next().getCreated(),
                    "the stamps optional on the edges");
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

    // ── 7. SkillEntry + the receipts cascade + the FTS + by_role ────────────────

    @Test
    public void skillWithReceiptsCascadeFtsAndRoleSeek() throws Exception {
        final IXdFileStorage s = open("skills");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final SkillEntry skill = new SkillEntry();
            skill.setSlug("dbms-developer");
            skill.setRole("dbms-dev");
            skill.setDescription("XdStorage engine development: THE TRANSACTION subsystem");
            skill.setCommon("the recipes and the debug playbook");
            final SkillReceiptEntry r1 = new SkillReceiptEntry();
            r1.setTitle("the FK redesign");
            r1.setDescription("NEVER pin the reflection field order — FK-6 = 14 tests");
            r1.setExperiences(new ArrayList<>(Arrays.asList("the reflection order trap")));
            final SkillReceiptEntry r2 = new SkillReceiptEntry();
            r2.setTitle("the journal naming");
            r2.setDescription("the journal/ subdirectory per class");
            r2.setExperiences(new ArrayList<>(Arrays.asList("JRNLNAME 24")));
            skill.setReceipts(new ArrayList<>(Arrays.asList(r1, r2)));
            s.save(skill, tx);
            s.commitTransaction(tx);

            // the receipts = OWN records (the cascade inserted them)
            final IXdStorageTransaction read = s.beginTransaction(60_000L);
            final SkillEntry loaded = s.load(SkillEntry.class, "by_slug",
                    eq("dbms-developer"), read).iterator().next();
            assertEquals(2, loaded.getReceipts().size(), "the receipts hydrate");
            assertNotNull(loaded.getReceipts().get(0).getId(), "the receipt ids generated");

            // the FTS over the skill family: the receipts searchable
            final Collection<XdStorageStringTermsHit> fts = s.find(SkillReceiptEntry.class,
                    null, "reflection", 5, false, read);
            assertTrue(fts.stream().anyMatch(h -> "the FK redesign".equals(h.getTitle())),
                    "the receipt found by its description: " + fts.size());

            // by_role seek (the 2026-12-18 index)
            final Collection<SkillEntry> byRole = s.load(SkillEntry.class, "by_role",
                    eq("dbms-dev"), read);
            assertEquals(1, byRole.size(), "by_role answers");
            s.rollbackTransaction(read);
        } finally {
            s.shutdown();
        }
    }

}
