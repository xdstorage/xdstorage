package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDateTime;

/**
 * THE TASK GRAPH — THE EDGE (the References sections as FIRST-CLASS storage):
 * one directed reference from a task (or a note) to a task/doc/test/commit.
 *
 * <p>DESIGN DECISIONS (the owner's «references — возможностями нашего
 * хранилища»): (1) the SLUG references, not ids — the YAML files stay
 * human-readable (the project's core value); (2) NOT an FK cascade — a
 * standalone record, so appending an edge = saving one small record (the
 * cascade forces the parent load-mutate-save per edge mutation, and the
 * children-join-before-save contract is our own solar-round trap); (3) ONE
 * direction stored — the backlinks are a by_to SEEK, never a derivation scan;
 * (4) the multi-index pair = the MULTIIDX 34 pattern live in the wild;
 * (5) the edges are a PROJECTION of the bodies (the importer extracts them)
 * plus the manual additions (author=importer vs a role id — the provenance
 * says which).</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_from", indexFieldNames = {"fromSlug"})
@XdStorageObjectSearchIndex(indexName = "by_to", indexFieldNames = {"toSlug"})
public class TaskLinkEntry {

    @XdStorageObjectId
    private Long id;

    /** The referencing side: "task-2.3.0-35-qwen-tools". */
    private String fromSlug;

    /**
     * The referenced side, per toKind: TASK = the task slug; DOC = the document slug
     * (a base record) or the repo path ("docs/GUIDE.md"); TEST = the test class name;
     * COMMIT = the hash. Free-form by design — the YAML stays human-readable.
     */
    private String toSlug;

    /** TASK | DOC | TEST | COMMIT. */
    private TargetKind toKind;

    /** BLOCKS | RELATES_TO | SUPERSEDES | IMPLEMENTS — the extracted default = RELATES_TO. */
    private LinkKind kind;

    /** The free one-liner from the References bullet («MOVED from 2.2.0/60 …»). */
    private String note;

    /** importer (the projection) | zcode-main | dbms-dev | qwen | owner (the manual edges). */
    private String author;

    private LocalDateTime created;

    public TaskLinkEntry() {
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getFromSlug() {
        return fromSlug;
    }

    public void setFromSlug(final String fromSlug) {
        this.fromSlug = fromSlug;
    }

    public String getToSlug() {
        return toSlug;
    }

    public void setToSlug(final String toSlug) {
        this.toSlug = toSlug;
    }

    public TargetKind getToKind() {
        return toKind;
    }

    public void setToKind(final TargetKind toKind) {
        this.toKind = toKind;
    }

    public LinkKind getKind() {
        return kind;
    }

    public void setKind(final LinkKind kind) {
        this.kind = kind;
    }

    public String getNote() {
        return note;
    }

    public void setNote(final String note) {
        this.note = note;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(final String author) {
        this.author = author;
    }

    public LocalDateTime getCreated() {
        return created;
    }

    public void setCreated(final LocalDateTime created) {
        this.created = created;
    }
}
