package io.github.xdstorage.resource;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;

/** W-4d step 3's retention pin entity (top-level: the runtime wrapper codegen cannot compile nested classes). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class RetentionEntity {
    @XdStorageObjectId
    private Long id;
    private String payload;

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(final String payload) {
        this.payload = payload;
    }
}
