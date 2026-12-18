package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.index.XdStorageIndexType;

import java.util.ArrayList;
import java.util.List;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.Hash)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
@XdStorageObjectSearchIndex(indexName = "by_role", indexFieldNames = {"role"})
public class SkillEntry {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.UUID_GENERATOR)
    private String id;

    /** The unique handle (&lt;kebab-name&gt;) — the side an edge references, the UUID stays the storage key. */
    private String slug;

    /** The role the skill serves ("dbms-dev", "tech-writer") — the by_role seek answers «skills for role X». */
    private String role;

    @XdStorageFullTextSearchField(index = "skill-index")
    private String description;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<SkillReceiptEntry> receipts = new ArrayList<>();

    @XdStorageFullTextSearchField(index = "skill-index")
    private String common;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<SkillReceiptEntry> getReceipts() {
        return receipts;
    }

    public void setReceipts(List<SkillReceiptEntry> receipts) {
        this.receipts = receipts;
    }

    public String getCommon() {
        return common;
    }

    public void setCommon(String common) {
        this.common = common;
    }
}
