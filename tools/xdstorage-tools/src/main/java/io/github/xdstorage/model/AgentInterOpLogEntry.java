package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.index.XdStorageIndexType;

import java.time.LocalDateTime;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 32)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
public class AgentInterOpLogEntry {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private String uuid;

    private LocalDateTime created;

    private String author;

    /**
     * The unique handle the TargetKind.DOC links speak: &lt;kebab-name&gt; (a base note)
     * or the repo path ("docs/GUIDE.md").
     */
    private String slug;

    @XdStorageFullTextSearchField(index = "agent_work_memory")
    private String message;

    public String getUuid() {
        return uuid;
    }

    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    public LocalDateTime getCreated() {
        return created;
    }

    public void setCreated(LocalDateTime created) {
        this.created = created;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
