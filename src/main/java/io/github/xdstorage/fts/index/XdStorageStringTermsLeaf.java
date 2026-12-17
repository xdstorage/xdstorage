package io.github.xdstorage.fts.index;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdStorageStringTermsLeaf {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.CUSTOM_GENERATOR)
    private Character id;

    @XdStorageParentObject
    private XdStorageStringTermsBall parent;

    // [objectId, object]
    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private Map<Object, Object> objects = new ConcurrentHashMap<>();

    public XdStorageStringTermsLeaf() {

    }

    public XdStorageStringTermsLeaf(Character id, XdStorageStringTermsBall parent) {
        this.id = id;
        this.parent = parent;
    }

    public Character getId() {
        return id;
    }

    public void setId(Character id) {
        this.id = id;
    }

    public XdStorageStringTermsBall getParent() {
        return parent;
    }

    public void setParent(XdStorageStringTermsBall parent) {
        this.parent = parent;
    }

    public Map<Object, Object> getObjects() {
        return objects;
    }

    public void setObjects(Map<Object, Object> objects) {
        this.objects = objects;
    }

    public void addObject(IXdFileStorage storage, Object objectId, Object object)
            throws XdStorageException {
        objects.put(objectId, object);
        storage.update(this);;
    }

    public void removeObject(IXdFileStorage storage, Object objectId, Object object)
            throws XdStorageException {
        objects.remove(objectId);
        storage.update(this);
    }
}
