package io.github.xdstorage.fts.index;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdStorageStringTermsBall {

    /** 47 FTS: the id = THE PATH PREFIX ("в", "во", "вос"...), not a single Character —
     *  the engine's identity = (class, id), so the per-level Character ids collided
     *  ACROSS the trie levels (every 'о' ball of every term = ONE resource, the last
     *  write won) and the persisted/live tries cross-wired (the round-trip revealer
     *  caught it: one Leaf-а file for the whole base). */
    @XdStorageObjectId()
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.CUSTOM_GENERATOR)
    private String id;

    @XdStorageParentObject
    private XdStorageStringTermsCatalogue catalogue;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private Map<Character, XdStorageStringTermsBall> children = new ConcurrentHashMap<>();

    // 47 FTS: the PLAIN field, not AtomicReference — the engine's field-shape model
    // knows field/collection/map/array only; an AtomicReference-typed AutoSave field
    // registered the FK relation to AtomicReference.class (no id field) and the FK
    // enforcement NPE'd on getIdField().get(child) (the round-trip revealer caught it).
    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private XdStorageStringTermsLeaf leaf;

    public XdStorageStringTermsBall() {

    }

    public XdStorageStringTermsBall(String id, XdStorageStringTermsCatalogue catalogue) {
        this.id = id;
        this.catalogue = catalogue;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public XdStorageStringTermsCatalogue getCatalogue() {
        return catalogue;
    }

    public void setCatalogue(XdStorageStringTermsCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    public XdStorageStringTermsLeaf getLeaf() {
        return leaf;
    }

    public void setLeaf(XdStorageStringTermsLeaf leaf) {
        this.leaf = leaf;
    }

    public Map<Character, XdStorageStringTermsBall> getChildren() {
        return children;
    }

    public void setChildren(Map<Character, XdStorageStringTermsBall> children) {
        this.children = children;
    }

    public XdStorageStringTermsBall getOrCreateTermsBall(IXdFileStorage storage, Character ch)
            throws XdStorageException {
        children.putIfAbsent(ch, new XdStorageStringTermsBall(this.id + ch, catalogue));
        storage.update(this);
        return children.get(ch);
    }

    public XdStorageStringTermsLeaf getOrCreateTermsLeaf(IXdFileStorage storage, Character ch)
            throws XdStorageException {
        if (leaf == null) {
            // the leaf id = the FULL term (the path + the last char) — unique per node
            leaf = new XdStorageStringTermsLeaf(this.id + ch, this);
            storage.update(this);
        }
        return leaf;
    }
}
