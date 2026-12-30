package io.github.xdstorage.autosave;

import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;

import java.util.ArrayList;
import java.util.List;

/** The lazy-reference children pin model (XdStorageLazyReferenceChildrenPinTest). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class LazyRefParent {
    @XdStorageObjectId
    private Long id;
    private String title;
    @XdStorageAutoSave
    private List<LazyRefChild> children = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public List<LazyRefChild> getChildren() { return children; }
    public void setChildren(List<LazyRefChild> children) { this.children = children; }
}
