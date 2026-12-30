package io.github.xdstorage.autosave;

import io.github.xdstorage.annotations.XdStorageLoadByGetMethod;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;

/** The lazy-reference children pin model (XdStorageLazyReferenceChildrenPinTest). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class LazyRefChild {
    @XdStorageObjectId
    private Long id;
    @XdStorageLoadByGetMethod
    private String body;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
}
