package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/** DATACLI 83: the project fixture (top-level: the nested classes break the wrapper codegen). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class PinProject {
    @XdStorageObjectId
    private Long id;
    private String name;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
}
