package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/** The SIDEBATCH 45 pin fixture (docs/tasks/2.3.0/45): a record with a UNIQUE slug
 * index — the batch's honest-refusal pin rides the engine's deferred-batch unique
 * veto (the whole-batch refusal contract of the A-6 deferred mode). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
public class BatchWriteRecord {

    @XdStorageObjectId
    private Long id;

    private String slug;

    private String payload;

    public BatchWriteRecord() {
    }

    public BatchWriteRecord(final Long id, final String slug, final String payload) {
        this.id = id;
        this.slug = slug;
        this.payload = payload;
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

    public String getPayload() {
        return payload;
    }

    public void setPayload(final String payload) {
        this.payload = payload;
    }
}