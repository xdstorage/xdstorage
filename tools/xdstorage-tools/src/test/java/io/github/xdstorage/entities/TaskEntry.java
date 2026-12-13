package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDateTime;
import java.util.List;

/**
 * THE TASK GRAPH — THE NODE (the docs/tasks estate in the shared agent base):
 * one task of a release train. The task's references are NOT here — the edges
 * live in {@link TaskLink} (one truth per fact); the body keeps the human
 * prose (Summary/Acceptance) while the structured references are the projected
 * TaskLink records.
 *
 * <p>THE TYPED LIFECYCLE: the status enum + the provenance string apart — the
 * filed «done (2026-12-12, feature/x 409877f9): …» splits into the seekable
 * enum (the by_status index) and the free history note. THE SLUG carries the
 * name part: the 2.1.0 train has TWO tasks numbered 34.</p>
 *
 * <p>EXPERIMENT-INTERNAL: the tools' test tree beside {@link MemoryEntry} (the
 * publication decision stays the owner's).</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"})
@XdStorageObjectSearchIndex(indexName = "by_train", indexFieldNames = {"train"})
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
public class TaskEntry {

    @XdStorageObjectId
    private Long id;

    /** task-&lt;train&gt;-&lt;n&gt;-&lt;kebab-name&gt; — the unique handle. */
    private String slug;

    /** "2.3.0" — the release train (the by_train seek answers the whole train). */
    private String train;

    /** The human title (the frontmatter title, the bracket prefix stripped). */
    private String title;

    /** The full markdown body (Summary/Acceptance/the prose) without the frontmatter. */
    private String body;

    /** The seekable lifecycle: OPEN | DONE | ARCHIVED. */
    private TaskStatus status;

    /** The provenance: "done (2026-12-12, feature/search-range-api 409877f9): …". */
    private String statusNote;

    /** The frontmatter labels (the facets; the client-side contains filter). */
    private List<String> labels;

    /** WHO filed it: zcode-main | dbms-dev | qwen | owner. */
    private String author;

    private LocalDateTime created;

    private LocalDateTime updated;

    public TaskEntry() {
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(final String slug) {
        this.slug = slug;
    }

    public String getTrain() {
        return train;
    }

    public void setTrain(final String train) {
        this.train = train;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(final String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(final String body) {
        this.body = body;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(final TaskStatus status) {
        this.status = status;
    }

    public String getStatusNote() {
        return statusNote;
    }

    public void setStatusNote(final String statusNote) {
        this.statusNote = statusNote;
    }

    public List<String> getLabels() {
        return labels;
    }

    public void setLabels(final List<String> labels) {
        this.labels = labels;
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

    public LocalDateTime getUpdated() {
        return updated;
    }

    public void setUpdated(final LocalDateTime updated) {
        this.updated = updated;
    }
}
