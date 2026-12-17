package io.github.xdstorage.fts.index;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageLoadByGetMethod;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.exceptions.XdStorageException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdStorageStringTermsCatalogue {

    @XdStorageObjectId
    private String id;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private Map<Character, XdStorageStringTermsBall> catalogue = new ConcurrentHashMap<>();;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Map<Character, XdStorageStringTermsBall> getCatalogue() {
        return catalogue;
    }

    public void setCatalogue(Map<Character, XdStorageStringTermsBall> catalogue) {
        this.catalogue = catalogue;
    }

    public XdStorageStringTermsBall getOrCreateTermsBall(IXdFileStorage storage, Character ch)
            throws XdStorageException {
        XdStorageStringTermsBall result = catalogue.putIfAbsent(ch, new XdStorageStringTermsBall(ch, this));
        storage.update(this);
        return result;
    }
}
