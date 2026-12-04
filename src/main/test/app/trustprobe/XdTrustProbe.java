package app.trustprobe;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.List;
import java.util.Map;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): the probe entity of the embedded-types pins. It carries
 * the field shapes a folder's directory walk CANNOT see: an enum, a value object (no id,
 * therefore no {@code data/<Class>/} directory of its own), a list of value objects, and
 * a value object behind nested generics only (a map of lists). Top-level on purpose - the
 * runtime codegen requires it.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdTrustProbe {

    @XdStorageObjectId
    private String id;

    private XdTrustProbeState state;

    private XdTrustProbePart part;

    private List<XdTrustProbePart> parts;

    private Map<String, List<XdTrustProbeCell>> cells;

    public XdTrustProbe() {
    }

    public String getId() {
        return id;
    }

    public void setId(final String id) {
        this.id = id;
    }

    public XdTrustProbeState getState() {
        return state;
    }

    public void setState(final XdTrustProbeState state) {
        this.state = state;
    }

    public XdTrustProbePart getPart() {
        return part;
    }

    public void setPart(final XdTrustProbePart part) {
        this.part = part;
    }

    public List<XdTrustProbePart> getParts() {
        return parts;
    }

    public void setParts(final List<XdTrustProbePart> parts) {
        this.parts = parts;
    }

    public Map<String, List<XdTrustProbeCell>> getCells() {
        return cells;
    }

    public void setCells(final Map<String, List<XdTrustProbeCell>> cells) {
        this.cells = cells;
    }
}
