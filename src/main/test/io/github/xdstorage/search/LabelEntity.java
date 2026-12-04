package io.github.xdstorage.search;

/** IDXPT B: the fixture entity — TOP-LEVEL (the nested-class wrapper generation = the
 * fragile path; the generated source for a static-nested entity does not compile). */
@io.github.xdstorage.annotations.XdStorageObjectSearchIndex(indexName = "label_idx",
        indexFieldNames = {"label"}, t = 8)
@io.github.xdstorage.annotations.XdStorageObjectPolicy(policy =
        io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects)
public class LabelEntity {

    @io.github.xdstorage.annotations.XdStorageObjectId
    private String id;

    @io.github.xdstorage.annotations.XdStorageObjectFieldProperties(length = 4000)
    private String label;

    public String getId() { return id; }
    public void setId(String v) { id = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { label = v; }
}
