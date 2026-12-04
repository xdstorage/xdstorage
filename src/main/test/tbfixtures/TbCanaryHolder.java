package tbfixtures;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * TRUSTBDY2 (docs/tasks/2.2.0/61): the single-collection-field holder — the fragment
 * carries exactly one {@code collection} block whose class token the pins rewrite to
 * the canary (the bypass shape) or leave as {@code java.util.ArrayList} (the control).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TbCanaryHolder {

    @XdStorageObjectId
    private String id;

    private List<String> tags = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> v) { tags = v; }
}
