package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.entities.TaskStatus;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.index.XdStorageIndexType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
@XdStorageObjectSearchIndex(indexName = "by_train", indexFieldNames = {"train"})
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
@XdStorageObjectSearchIndex(indexName = "by_labels", indexFieldNames = {"labels"})
public class TaskEntry {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private Long id;

    @XdStorageParentObject
    @XdStorageLoadByGetMethod
    private ProjectEntry project;

    /** task-&lt;train&gt;-&lt;n&gt;-&lt;kebab-name&gt; — the unique handle. */
    private String slug;

    /** "2.3.0" — the release train (the by_train seek answers the whole train). */
    private String train;

    /** The human title (the frontmatter title, the bracket prefix stripped). */
    @XdStorageFullTextSearchField(index = "task-index")
    private String title;

    /** The seekable lifecycle: OPEN | DONE | ARCHIVED. */
    private TaskStatus status;

    /** The provenance: "done (2026-12-12, feature/search-range-api 409877f9): …". */
    private String statusNote;

    /** The frontmatter labels (the facets; the client-side contains filter). */
    @XdStorageFullTextSearchField(index = "task-index")
    private List<String> labels;

    /** WHO filed it: zcode-main | dbms-dev | qwen | owner. */
    private String author;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<TaskParagraphEntry> paragraphs = new ArrayList<>();

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<TaskAcceptanceEntry> acceptances = new ArrayList<>();

    private LocalDateTime created;

    private LocalDateTime updated;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ProjectEntry getProject() {
        return project;
    }

    public void setProject(ProjectEntry project) {
        this.project = project;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getTrain() {
        return train;
    }

    public void setTrain(String train) {
        this.train = train;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
    }

    public String getStatusNote() {
        return statusNote;
    }

    public void setStatusNote(String statusNote) {
        this.statusNote = statusNote;
    }

    public List<String> getLabels() {
        return labels;
    }

    public void setLabels(List<String> labels) {
        this.labels = labels;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public List<TaskParagraphEntry> getParagraphs() {
        return paragraphs;
    }

    public void setParagraphs(List<TaskParagraphEntry> paragraphs) {
        this.paragraphs = paragraphs;
    }

    public List<TaskAcceptanceEntry> getAcceptances() {
        return acceptances;
    }

    public void setAcceptances(List<TaskAcceptanceEntry> acceptances) {
        this.acceptances = acceptances;
    }

    public LocalDateTime getCreated() {
        return created;
    }

    public void setCreated(LocalDateTime created) {
        this.created = created;
    }

    public LocalDateTime getUpdated() {
        return updated;
    }

    public void setUpdated(LocalDateTime updated) {
        this.updated = updated;
    }
}
