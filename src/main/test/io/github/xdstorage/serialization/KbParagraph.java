package io.github.xdstorage.serialization;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class KbParagraph {
    @XdStorageObjectId
    private Long id;
    private String body;
    public Long getId() { return id; }
    public void setId(final Long v) { id = v; }
    public String getBody() { return body; }
    public void setBody(final String v) { body = v; }
}
