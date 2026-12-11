package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.List;

/**
 * THE AGENT-MEMORY EXPERIMENT (feature/agent-memory, docs/tasks/2.3.0/30): one entry of
 * the AI assistant's working memory — the distilled note about the project. The schema
 * mirrors the assistant's own note format: the slug (the file name), the description
 * (the recall hook), the type, the markdown body and the [[links]] to the other entries.
 *
 * <p>EXPERIMENT-INTERNAL: lives in the tools' test tree (not published — the publication
 * decision stays the owner's). The base served by the experiment = the classpath
 * includes this test tree.</p>
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
// THE SEARCH INDEX REMOVED (the experiment v1): the bulk import of 71 records with the
// index produced a header-only tree (the node records never folded) — the engine bug
// filed as docs/tasks/2.3.0/32-bulk-index-tree.md; the v1 harness reads via load-all
// (the export), the indexed seek returns in v2 with the bug fix.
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
}
