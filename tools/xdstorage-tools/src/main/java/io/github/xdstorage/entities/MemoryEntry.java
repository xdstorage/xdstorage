package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDateTime;
import java.util.List;

/**
 * THE SHARED-MEMORY MODEL — ships INSIDE the tools jar (the owner's directive,
 * 2026-12-14: the model goes with the sidecar and xdstorage-tools, no classpath
 * juggling, no seed dance, no trust-gate surprises for the MCP clients).
 *
 * <p>One entry of the agents' shared knowledge base (/home/evgeny/xdstore-memory
 * by default): the slug (the unique handle), the description (the recall hook),
 * the type, the markdown body, the [[links]] — plus the tags (the indexed
 * orientation) and the write provenance (the author, the stamps) for the
 * multi-role attribution.</p>
 *
 * <p>THE DEPLOYMENT CONTRACT: the sidecar/MCP launched with the tools jar ALONE
 * get this model — the class loads from the jar, the declare-on-first-save
 * registers it in MODEL.yaml on the first note, the trust gate passes for every
 * MCP client. The base's MODEL.yaml must declare MemoryEntry (the restored/
 * migrated bases already do).</p>
 *
 * <p>THE HISTORY: born in the agent-memory experiment (docs/tasks/2.3.0/30+35),
 * lived in the test tree while experimental — promoted to the main tree when
 * the shared memory became the product surface (the AGENT-ACCESS-GUIDE).</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"})
public class MemoryEntry {

    @XdStorageObjectId
    private Long id;

    /** The note's slug — the file name without the extension (the unique handle). */
    private String slug;

    /** The one-line recall hook: when this note matters. */
    @XdStorageFullTextSearchField
    private String description;

    /** user | feedback | project | reference — the note's kind. */
    private String type;

    /** The full markdown note (the traps, the recipes, the state). */
    @XdStorageFullTextSearchField
    private String body;

    /** The [[slugs]] this note references. */
    private List<String> links;

    /** The facets + the free keywords (the orientation index; the harness filters by them). */
    @XdStorageFullTextSearchField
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
