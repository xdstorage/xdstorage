package io.github.xdstorage.foreignkey;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/** A2.3 MIXED-KEY: the parent with the STRING (UUID-shaped) id + the AutoSave
 *  children with the auto-LONG ids — the estate gap shape (the FK estate used
 *  the same-typed ids everywhere). Top-level public per the fixture rule. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class MixedKeyParent {
    @XdStorageObjectId
    private String uuid;   // the app-set string id
    private String name;
    @XdStorageAutoSave
    private List<MixedKeyChild> children = new ArrayList<>();

    public String getUuid() { return uuid; }
    public void setUuid(String uuid) { this.uuid = uuid; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<MixedKeyChild> getChildren() { return children; }
    public void setChildren(List<MixedKeyChild> children) { this.children = children; }
    public void addChild(MixedKeyChild c) { children.add(c); }
}
