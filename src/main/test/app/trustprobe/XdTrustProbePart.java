package app.trustprobe;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): the value object of the embedded-types probe — no id
 * field, embedded in its parent, with one more value object inside (the closure depth 2).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class XdTrustProbePart {

    private String name;

    private Integer weight;

    private XdTrustProbeLeaf leaf;

    public XdTrustProbePart() {
    }

    public XdTrustProbePart(final String name, final Integer weight, final XdTrustProbeLeaf leaf) {
        this.name = name;
        this.weight = weight;
        this.leaf = leaf;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public Integer getWeight() {
        return weight;
    }

    public void setWeight(final Integer weight) {
        this.weight = weight;
    }

    public XdTrustProbeLeaf getLeaf() {
        return leaf;
    }

    public void setLeaf(final XdTrustProbeLeaf leaf) {
        this.leaf = leaf;
    }
}
