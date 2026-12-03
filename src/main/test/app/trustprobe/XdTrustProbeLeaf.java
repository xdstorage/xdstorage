package app.trustprobe;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/** TRUSTBDY (docs/tasks/2.2.0/37): the value object nested inside the probe's value object. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class XdTrustProbeLeaf {

    private Integer rank;

    public XdTrustProbeLeaf() {
    }

    public XdTrustProbeLeaf(final Integer rank) {
        this.rank = rank;
    }

    public Integer getRank() {
        return rank;
    }

    public void setRank(final Integer rank) {
        this.rank = rank;
    }
}
