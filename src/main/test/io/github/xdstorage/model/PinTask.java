package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageParentObject;

import java.util.ArrayList;
import java.util.List;

/** DATACLI 83: the app-shaped task fixture (top-level: the nested classes break the wrapper codegen). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
public class PinTask {
    @XdStorageObjectId
    private Long id;
    private String title;
    private PinStatus status;
    @XdStorageParentObject
    private PinProject parent;
    @XdStorageAutoSave
    private List<PinTag> tags = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(final String title) { this.title = title; }
    public PinStatus getStatus() { return status; }
    public void setStatus(final PinStatus status) { this.status = status; }
    public PinProject getParent() { return parent; }
    public void setParent(final PinProject parent) { this.parent = parent; }
    public List<PinTag> getTags() { return tags; }
    public void setTags(final List<PinTag> tags) { this.tags = tags; }
}
