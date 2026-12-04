/** MULTIAGENT (docs/tasks/2.2.0/59): the scenario fixture entity. */
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class AgentNote {

    @XdStorageObjectId
    private String id;

    private String payload;

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getPayload() { return payload; }
    public void setPayload(String v) { payload = v; }
}
