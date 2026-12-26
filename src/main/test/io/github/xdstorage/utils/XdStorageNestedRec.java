package io.github.xdstorage.utils;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The nested-shape model for the 2.4.0/12 Step-0 round-trip pin: the
 *  top-level class, the private fields, the JavaBeans accessors — the house
 *  model shape (the inner classes and the public fields broke the YAML
 *  round trip during the first pin run). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdStorageNestedRec {

    @XdStorageObjectId
    private String id;
    private String title;
    private List<String> labels = new ArrayList<>();
    private Map<String, String> meta = new HashMap<>();

    public XdStorageNestedRec() {}

    public String getId() { return id; }
    public void setId(final String v) { this.id = v; }
    public String getTitle() { return title; }
    public void setTitle(final String v) { this.title = v; }
    public List<String> getLabels() { return labels; }
    public void setLabels(final List<String> v) { this.labels = v; }
    public Map<String, String> getMeta() { return meta; }
    public void setMeta(final Map<String, String> v) { this.meta = v; }
}
