package tbfixtures;

import io.github.xdstorage.annotations.XdStorageObjectId;

/**
 * TRUSTBDY2 finding 3: the runtime subtype stored behind the Object-declared field.
 * TbSubtypeImpl is the REGISTERED twin (the config trusts it in the positive pin).
 */
public class TbSubtypeImpl {

    @XdStorageObjectId
    private String id;

    private String tag;

    public TbSubtypeImpl() { }
    public TbSubtypeImpl(final String id, final String tag) { this.id = id; this.tag = tag; }

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getTag() { return tag; }
    public void setTag(String v) { tag = v; }
}
