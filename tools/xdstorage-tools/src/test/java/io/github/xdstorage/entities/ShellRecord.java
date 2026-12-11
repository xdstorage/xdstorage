package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/** The DBSHELL pins entity (docs/tasks/2.3.0/14): a labeled record with ONE declared
 * index — the shell's find/seek-refusal/edit pins run against it. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_label", indexFieldNames = {"label"})
public class ShellRecord {

    @XdStorageObjectId
    private Long id;

    private String label;

    private Long amount;

    public ShellRecord() {
    }

    public ShellRecord(final Long id, final String label, final Long amount) {
        this.id = id;
        this.label = label;
        this.amount = amount;
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(final String label) {
        this.label = label;
    }

    public Long getAmount() {
        return amount;
    }

    public void setAmount(final Long amount) {
        this.amount = amount;
    }
}
