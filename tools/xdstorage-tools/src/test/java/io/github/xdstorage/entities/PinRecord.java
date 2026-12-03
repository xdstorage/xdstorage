package io.github.xdstorage.entities;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;

/** The TOOLSCLI contract-pin entity (docs/tasks/2.2.0/56): a minimal named-package
 * record the tools-module tests store to produce a real storage folder. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class PinRecord {

    @XdStorageObjectId
    private String id;

    private String label;

    public PinRecord() {
    }

    public PinRecord(final String id, final String label) {
        this.id = id;
        this.label = label;
    }

    public String getId() {
        return id;
    }

    public void setId(final String id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(final String label) {
        this.label = label;
    }
}
