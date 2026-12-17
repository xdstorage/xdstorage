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

    /** 47 FTS: the id = the FULL TERM (the path-qualified, see the Ball id note) —
     *  the single-Character id collapsed every leaf into one (class, id) resource. */
    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.CUSTOM_GENERATOR)
    private String id;

    @XdStorageParentObject
    private XdStorageStringTermsBall parent;

    /** 47 FTS: the postings = objectId → the document class FQCN — a PLAIN
     *  (non-AutoSave) String map. The entity-referencing AutoSave map violated the
     *  cascade contract (the map values must carry id fields — the engine's loud
     *  refusal, the pinned XdStorageAutoSaveCascadeTest.mapValuesCascade) and pulled
     *  the FK enforcement into the trie. The plain map = the leaf's own persisted
     *  data; the documents resolve by load(class, id) at the query time = the
     *  MVCC-consistent hits (the round-trip revealer round). */
    private Map<String, String> documents = new ConcurrentHashMap<>();

    public XdStorageStringTermsLeaf() {

    }

    public XdStorageStringTermsLeaf(String id, XdStorageStringTermsBall parent) {
        this.id = id;
        this.parent = parent;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public XdStorageStringTermsBall getParent() {
        return parent;
    }

    public void setParent(XdStorageStringTermsBall parent) {
        this.parent = parent;
    }

    public Map<String, String> getDocuments() {
        return documents;
    }

    public void setDocuments(Map<String, String> documents) {
        this.documents = documents;
    }

    public void addObject(IXdFileStorage storage, Object objectId, Object object)
            throws XdStorageException {
        documents.put(String.valueOf(objectId), object.getClass().getName());
        storage.update(this);
    }

    public void removeObject(IXdFileStorage storage, Object objectId, Object object)
            throws XdStorageException {
        documents.remove(String.valueOf(objectId));
        storage.update(this);
    }
}
