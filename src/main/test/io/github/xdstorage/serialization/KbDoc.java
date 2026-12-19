package io.github.xdstorage.serialization;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.List;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class KbDoc {
    @XdStorageObjectId
    private Long id;
    private String slug;
    @XdStorageAutoSave
    private List<KbParagraph> paragraphs = new ArrayList<>();
    public Long getId() { return id; }
    public void setId(final Long v) { id = v; }
    public String getSlug() { return slug; }
    public void setSlug(final String v) { slug = v; }
    public List<KbParagraph> getParagraphs() { return paragraphs; }
    public void setParagraphs(final List<KbParagraph> v) { paragraphs = v; }
}
