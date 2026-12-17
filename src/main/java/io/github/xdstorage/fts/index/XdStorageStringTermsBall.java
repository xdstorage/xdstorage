package io.github.xdstorage.fts.index;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdStorageStringTermsBall {

    @XdStorageObjectId()
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.CUSTOM_GENERATOR)
    private Character id;

    @XdStorageParentObject
    private XdStorageStringTermsCatalogue catalogue;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private Map<Character, XdStorageStringTermsBall> children = new ConcurrentHashMap<>();

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private final AtomicReference<XdStorageStringTermsLeaf> leaf = new AtomicReference<>();

    public XdStorageStringTermsBall() {

    }

    public XdStorageStringTermsBall(Character id, XdStorageStringTermsCatalogue catalogue) {
        this.id = id;
        this.catalogue = catalogue;
    }

    public Character getId() {
        return id;
    }

    public void setId(Character id) {
        this.id = id;
    }

    public XdStorageStringTermsCatalogue getCatalogue() {
        return catalogue;
    }

    public void setCatalogue(XdStorageStringTermsCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    public XdStorageStringTermsLeaf getLeaf() {
        return leaf.get();
    }

    public void setLeaf(XdStorageStringTermsLeaf leaf) {
        this.leaf.compareAndSet(null, leaf);
    }

    public Map<Character, XdStorageStringTermsBall> getChildren() {
        return children;
    }

    public void setChildren(Map<Character, XdStorageStringTermsBall> children) {
        this.children = children;
    }

    public XdStorageStringTermsBall getOrCreateTermsBall(IXdFileStorage storage, Character ch)
            throws XdStorageException {
        XdStorageStringTermsBall result = children.putIfAbsent(ch, new XdStorageStringTermsBall(ch, catalogue));
        storage.update(this);
        return result;
    }

    public XdStorageStringTermsLeaf getOrCreateTermsLeaf(IXdFileStorage storage, Character ch)
            throws XdStorageException {
        this.leaf.compareAndSet(null, new XdStorageStringTermsLeaf(ch, this));
        storage.update(this);
        return this.leaf.get();
    }
}
