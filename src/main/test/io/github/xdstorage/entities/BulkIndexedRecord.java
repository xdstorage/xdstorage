package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/**
 * BULKINDEX (docs/tasks/2.3.0/32) repro entity: the declared search index + the bulk
 * one-transaction save at the MULTI-NODE volume (>t records = the index tree splits
 * into the several node files).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_tag", indexFieldNames = {"tag"})
public class BulkIndexedRecord {

    @XdStorageObjectId
    private Long id;

    private String tag;

    private String payload;

    public BulkIndexedRecord() {
    }

    public BulkIndexedRecord(final String tag, final String payload) {
        this.tag = tag;
        this.payload = payload;
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getTag() {
        return tag;
    }

    public void setTag(final String tag) {
        this.tag = tag;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(final String payload) {
        this.payload = payload;
    }
}
