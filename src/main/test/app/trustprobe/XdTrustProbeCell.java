package app.trustprobe;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): the value object the probe declares BEHIND NESTED
 * GENERICS only (a map of lists) - the one shape a walk that looks at the declared field
 * class alone cannot see.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class XdTrustProbeCell {

    private String label;

    public XdTrustProbeCell() {
    }

    public XdTrustProbeCell(final String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(final String label) {
        this.label = label;
    }
}
