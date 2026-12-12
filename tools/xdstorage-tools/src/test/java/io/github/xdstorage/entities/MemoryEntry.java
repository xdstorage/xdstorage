package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDateTime;
import java.util.List;

/**
 * THE AGENT-MEMORY EXPERIMENT v2 (feature/memory-tags, docs/tasks/2.3.0/30+35):
 * one entry of the agent memory — now with the TAG/keyword field for the indexed
 * orientation (the harness's memory_tags map + the tag-filtered search) and the
 * PROVENANCE fields (the author, the stamps) for the multi-role attribution.
 *
 * <p>The schema mirrors the assistant's own note format: the slug (the file name),
 * the description (the recall hook), the type, the markdown body, the [[links]] —
 * plus tags and the write provenance.</p>
 *
 * <p>EXPERIMENT-INTERNAL: lives in the tools' test tree (not published — the
 * publication decision stays the owner's). The base served by the experiment = the
 * classpath includes this test tree.</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"})
public class MemoryEntry {

    @XdStorageObjectId
    private Long id;

    /** The note's slug — the file name without the extension (the unique handle). */
    private String slug;

    /** The one-line recall hook: when this note matters. */
    private String description;

    /** user | feedback | project | reference — the note's kind. */
    private String type;

    /** The full markdown note (the traps, the recipes, the state). */
    private String body;

    /** The [[slugs]] this note references. */
    private List<String> links;

    /** The facets + the free keywords (the orientation index; the harness filters by them). */
    private List<String> tags;

    /** WHO wrote this: zcode-main | dbms-dev | qwen | owner (the multi-role attribution). */
    private String author;

    private LocalDateTime created;

    private LocalDateTime updated;

    /** active | archived — the soft delete (the stale notes are marked, not lost). */
    private String status;

    public MemoryEntry() {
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

    public String getDescription() {
        return description;
    }

    public void setDescription(final String description) {
        this.description = description;
    }

    public String getType() {
        return type;
    }

    public void setType(final String type) {
        this.type = type;
    }

    public String getBody() {
        return body;
    }

    public void setBody(final String body) {
        this.body = body;
    }

    public List<String> getLinks() {
        return links;
    }

    public void setLinks(final List<String> links) {
        this.links = links;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(final List<String> tags) {
        this.tags = tags;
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

    public String getStatus() {
        return status;
    }

    public void setStatus(final String status) {
        this.status = status;
    }
}
