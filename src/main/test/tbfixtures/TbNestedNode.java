package tbfixtures;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * AGELIFE-57 finding #3: the SELF-TYPED fixture — the node whose AutoSave collection
 * carries its OWN type ({@code List<TbNestedNode>}). The shape that used to break the
 * save: the FK parent-reference lookup matched the collection (its info's valueClass is
 * the ELEMENT type — here the node itself) and fed the raw ArrayList down the
 * parent-reference path (the id-field read answered «object is not an instance of
 * declaring class»; the null-parent-id branch generated the raw-ArrayList observable
 * wrapper with the uncompilable generic source).
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class TbNestedNode {

    @XdStorageObjectId
    private String id;

    @XdStorageAutoSave
    private List<TbNestedNode> children = new ArrayList<>();

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public List<TbNestedNode> getChildren() { return children; }
    public void setChildren(List<TbNestedNode> v) { children = v; }
    public void addChild(TbNestedNode c) {
        if (children == null) children = new ArrayList<>();
        children.add(c);
    }
}
