package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.LinkKind;
import io.github.xdstorage.entities.MemoryEntry;
import io.github.xdstorage.entities.TargetKind;
import io.github.xdstorage.entities.TaskEntry;
import io.github.xdstorage.entities.TaskLink;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.DocumentType;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.model.TaskAcceptanceEntry;
import io.github.xdstorage.model.TaskLinkEntry;
import io.github.xdstorage.model.TaskParagraphEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 59-MIGRATE-KB: the one-shot migration of the live memory base into the KB
 * domain model — THE TWO-FOLDER ROUTE. The source (the legacy entities
 * families: MemoryEntry / TaskEntry / TaskLink) opens read-only; the target
 * (a FRESH folder, the model families only) receives the transformed records.
 *
 * <p>WHY TWO FOLDERS: the engine keys the data folders by the CLASS SIMPLE
 * NAME (data/&lt;simpleName&gt;/) — the legacy entities.TaskEntry and the
 * model.TaskEntry would interleave in one folder silently. The old base stays
 * untouched (the forever-archive); the cutover = run_all.sh &lt;target&gt;;
 * the rollback = repointing back.
 *
 * <p>THE CONTRACTS: the ids carried verbatim (the explicit-id honoring + the
 * head-scan allocator on the fresh counter-less classes); the note description
 * lands in the search-prime field; the free type/status strings land in labels
 * (the enums cannot guess); the note/task body = paragraphs[0] ("body"); the
 * note links = RELATES_TO edges (the importer provenance, the LinkKind
 * default). NOT IDEMPOTENT: the unique slugs veto the second run loudly; the
 * folder guard aborts when the target data/model.* exists.
 *
 * <p>Run: java -cp &lt;the tools test classpath&gt; XdKbMigrateMain
 * <source-base> /home/evgeny/xdstore-kb</p>
 */
public final class XdKbMigrateMain {

    private static final int CHUNK = 200;

    private XdKbMigrateMain() {
    }

    private static <T> IXdStoragePredicate<T> everything() {
        return new IXdStoragePredicate<T>() {
            @Override
            public boolean passed(final T candidate) {
                return true;
            }
        };
    }

    public static void main(final String[] args) throws Exception {
        final Path sourceFolder = Path.of(args[0]);
        final Path targetFolder = Path.of(args[1]);
        // the folder guard (the engine-level load of an undeclared class NPEs —
        // the filesystem check answers before the engine opens)
        if (Files.exists(targetFolder.resolve("data").resolve("model.DocumentEntry"))
                || Files.exists(targetFolder.resolve("data").resolve("model.TaskEntry"))) {
            System.out.println("ABORT: the target already carries the model families"
                    + " (data/model.*) — the migration already ran");
            return;
        }

        // the source opens SECOND (the target = the writer seat)
        final IXdFileStorage target = XdStorageProvider.newOrGetFileStorage(
                "kb-migrate-target-" + System.nanoTime(), targetFolder.toString(), 128, FilesFormat.YAML);
        final IXdFileStorage source = XdStorageProvider.newOrGetFileStorage(
                "kb-migrate-source-" + System.nanoTime(), sourceFolder.toString(), 64, FilesFormat.YAML);
        try {
            // the well-known common project (the note home)
            final IXdStorageTransaction projectTx = target.beginTransaction(60_000L);
            target.save(ProjectEntry.COMMON_PROJECT, projectTx);
            target.commitTransaction(projectTx);
            System.out.println("project: common saved");

            final List<TaskLinkEntry> noteEdges = new ArrayList<>();
            final int notes = migrateNotes(source, target, noteEdges);
            final int tasks = migrateTasks(source, target);
            final int links = migrateLinks(source, target);
            // THE EDGES LAST: the auto-id space must not collide with the explicit-id
            // links — the migrated links (ids 1..N) land first, the edge auto-ids
            // start after the max (the head-scan allocator contract)
            saveAll(target, noteEdges, "note-link edges");

            // THE AUDIT: the committed counts + the FTS smoke
            final IXdStorageTransaction auditTx = target.beginTransaction(60_000L);
            System.out.println("AUDIT documents=" + target.load(DocumentEntry.class, everything(), auditTx).size()
                    + " taskParagraphs=" + target.load(TaskParagraphEntry.class, everything(), auditTx).size()
                    + " docParagraphs=" + target.load(DocumentParagraphEntry.class, everything(), auditTx).size()
                    + " acceptances=" + target.load(TaskAcceptanceEntry.class, everything(), auditTx).size()
                    + " tasks=" + target.load(io.github.xdstorage.model.TaskEntry.class, everything(), auditTx).size()
                    + " links=" + target.load(TaskLinkEntry.class, everything(), auditTx).size()
                    + " (source: notes=" + notes + " tasks=" + tasks + " links=" + links + ")");
            final Collection<io.github.xdstorage.fts.XdStorageStringTermsHit> smoke =
                    target.find(DocumentEntry.class, null, "durability", 5, false, auditTx);
            System.out.println("FTS smoke 'durability' over documents: " + smoke.size() + " hit(s)"
                    + (smoke.isEmpty() ? "" : " — first: id=" + smoke.iterator().next().getObjectId()));
            target.rollbackTransaction(auditTx);
        } finally {
            source.shutdown();
            target.shutdown();
        }
    }

    private static int migrateNotes(final IXdFileStorage source, final IXdFileStorage target,
            final List<TaskLinkEntry> edges) throws Exception {
        final IXdStorageTransaction readTx = source.beginTransaction(120_000L);
        final Collection<MemoryEntry> notes = source.load(MemoryEntry.class, everything(), readTx);
        source.rollbackTransaction(readTx);
        final List<DocumentEntry> documents = new ArrayList<>();
        // the probe litter: the allocator-verify probes saved the SAME slug twice
        // (the id-collision retry round) — the unique by_slug veto refuses the
        // second copy, the honest migration keeps the FIRST and logs the skip
        final java.util.Set<String> seenSlugs = new java.util.HashSet<>();
        int skipped = 0;
        for (final MemoryEntry note : notes) {
            if (note.getSlug() != null && !seenSlugs.add(note.getSlug())) {
                skipped++;
                System.out.println("duplicate slug skipped: '" + note.getSlug() + "' id=" + note.getId());
                continue;
            }
            final DocumentEntry doc = new DocumentEntry();
            doc.setId(note.getId());
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug(note.getSlug());
            doc.setType(DocumentType.NOTE);
            doc.setTitle(note.getSlug());
            doc.setDescription(note.getDescription());
            final LinkedHashSet<String> labels = new LinkedHashSet<>();
            if (note.getTags() != null) {
                labels.addAll(note.getTags());
            }
            if (note.getType() != null && !note.getType().trim().isEmpty()) {
                labels.add(note.getType());
            }
            if (note.getStatus() != null && !note.getStatus().trim().isEmpty()) {
                labels.add("status:" + note.getStatus());
            }
            doc.setLabels(new ArrayList<>(labels));
            doc.setAuthor(note.getAuthor());
            doc.setCreated(note.getCreated());
            doc.setUpdated(note.getUpdated());
            if (note.getBody() != null && !note.getBody().trim().isEmpty()) {
                final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
                paragraph.setTitle("body");
                paragraph.setBody(note.getBody());
                doc.setParagraphs(new ArrayList<>(java.util.Collections.singletonList(paragraph)));
            }
            documents.add(doc);
            // the note links = the pre-extracted projection → RELATES_TO edges (the importer provenance)
            if (note.getLinks() != null) {
                for (final String link : note.getLinks()) {
                    if (link == null || link.trim().isEmpty()) {
                        continue;
                    }
                    final TaskLinkEntry edge = new TaskLinkEntry();
                    edge.setFromSlug(note.getSlug());
                    edge.setToSlug(link.trim());
                    edge.setToKind(io.github.xdstorage.model.TargetKind.DOC);
                    edge.setKind(io.github.xdstorage.model.LinkKind.RELATES_TO);
                    edge.setAuthor("importer");
                    edges.add(edge);
                }
            }
        }
        saveAll(target, documents, "documents");
        System.out.println("notes: " + notes.size() + " read → " + documents.size() + " documents ("
                + skipped + " duplicate-slug skips), " + edges.size() + " edges deferred");
        return notes.size();
    }

    private static int migrateTasks(final IXdFileStorage source, final IXdFileStorage target) throws Exception {
        final IXdStorageTransaction readTx = source.beginTransaction(120_000L);
        final Collection<TaskEntry> tasks = source.load(TaskEntry.class, everything(), readTx);
        source.rollbackTransaction(readTx);
        final List<io.github.xdstorage.model.TaskEntry> migrated = new ArrayList<>();
        // the same probe-litter disease as the notes: the duplicate slugs skip loudly
        final java.util.Set<String> seenSlugs = new java.util.HashSet<>();
        int skipped = 0;
        for (final TaskEntry old : tasks) {
            if (old.getSlug() != null && !seenSlugs.add(old.getSlug())) {
                skipped++;
                System.out.println("duplicate task slug skipped: '" + old.getSlug() + "' id=" + old.getId());
                continue;
            }
            final io.github.xdstorage.model.TaskEntry task = new io.github.xdstorage.model.TaskEntry();
            task.setId(old.getId());
            task.setProject(ProjectEntry.COMMON_PROJECT);
            task.setSlug(old.getSlug());
            task.setTrain(old.getTrain());
            task.setTitle(old.getTitle());
            task.setStatus(old.getStatus() == null ? null
                    : io.github.xdstorage.model.TaskStatus.valueOf(old.getStatus().name()));   // the LEGACY enum → the model enum BY NAME (the entities-package retirement)
            task.setStatusNote(old.getStatusNote());
            task.setLabels(old.getLabels());
            task.setAuthor(old.getAuthor());
            task.setCreated(old.getCreated());
            task.setUpdated(old.getUpdated());
            if (old.getBody() != null && !old.getBody().trim().isEmpty()) {
                final TaskParagraphEntry paragraph = new TaskParagraphEntry();
                paragraph.setTitle("body");
                paragraph.setBody(old.getBody());
                task.setParagraphs(new ArrayList<>(java.util.Collections.singletonList(paragraph)));
            }
            task.setAcceptances(new ArrayList<TaskAcceptanceEntry>());   // the honest empty (the extraction = later)
            migrated.add(task);
        }
        saveAll(target, migrated, "tasks");
        System.out.println("tasks: " + tasks.size() + " read → " + migrated.size() + " migrated ("
                + skipped + " duplicate-slug skips)");
        return tasks.size();
    }

    private static int migrateLinks(final IXdFileStorage source, final IXdFileStorage target) throws Exception {
        final IXdStorageTransaction readTx = source.beginTransaction(120_000L);
        final Collection<TaskLink> links = source.load(TaskLink.class, everything(), readTx);
        source.rollbackTransaction(readTx);
        final List<TaskLinkEntry> migrated = new ArrayList<>();
        // the source litter guard: the same-id duplicates skip loudly (the identity = the id)
        final java.util.Set<Long> seenIds = new java.util.HashSet<>();
        int skipped = 0;
        for (final TaskLink old : links) {
            if (old.getId() != null && !seenIds.add(old.getId())) {
                skipped++;
                System.out.println("duplicate link id skipped: " + old.getId());
                continue;
            }
            final TaskLinkEntry edge = new TaskLinkEntry();
            edge.setId(old.getId());
            edge.setFromSlug(old.getFromSlug());
            edge.setToSlug(old.getToSlug());
            edge.setToKind(old.getToKind() != null
                    ? io.github.xdstorage.model.TargetKind.valueOf(old.getToKind().name()) : null);
            edge.setKind(old.getKind() != null
                    ? io.github.xdstorage.model.LinkKind.valueOf(old.getKind().name()) : null);
            edge.setNote(old.getNote());
            edge.setAuthor(old.getAuthor());
            edge.setCreated(old.getCreated());
            migrated.add(edge);
        }
        saveAll(target, migrated, "task links");
        System.out.println("task links: " + links.size() + " read → " + migrated.size() + " migrated ("
                + skipped + " duplicate-id skips)");
        return links.size();
    }

    private static <T> void saveAll(final IXdFileStorage target, final List<T> records,
            final String tag) throws Exception {
        int done = 0;
        for (int i = 0; i < records.size(); i += CHUNK) {
            final List<T> chunk = records.subList(i, Math.min(i + CHUNK, records.size()));
            final IXdStorageTransaction tx = target.beginTransaction(120_000L);
            for (final T record : chunk) {
                target.save(record, tx);
            }
            target.commitTransaction(tx);
            done += chunk.size();
            System.out.println(tag + ": " + done + "/" + records.size());
        }
    }
}
