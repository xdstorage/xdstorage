package tbfixtures;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * TRUSTBDY2 (docs/tasks/2.2.0/61) finding 3: the Object-declared field — the runtime
 * subtype's name lives in NO closure (the declared type walks as java.lang.Object),
 * so the strict reopen refuses it unless the application registers the subtype
 * explicitly ({@code XdStorageConfig.Builder#trustedClasses}).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TbSubtypeHolder {

    @XdStorageObjectId
    private String id;

    private Object payload;

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public Object getPayload() { return payload; }
    public void setPayload(Object v) { payload = v; }
}
