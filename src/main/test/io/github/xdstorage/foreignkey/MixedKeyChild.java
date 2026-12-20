package io.github.xdstorage.foreignkey;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageParentObject;

/** A2.3 MIXED-KEY: the child with the auto-LONG id + the parent back-reference
 *  (the FK relation to the STRING-id parent). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class MixedKeyChild {
    @XdStorageObjectId
    private Long id;   // the engine-generated (auto) LONG id
    private String name;
    @XdStorageParentObject
    private MixedKeyParent parent;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public MixedKeyParent getParent() { return parent; }
    public void setParent(MixedKeyParent parent) { this.parent = parent; }
}
