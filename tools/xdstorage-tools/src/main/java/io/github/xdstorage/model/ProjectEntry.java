package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.util.List;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_title", indexFieldNames = {"title"}, unique = true)
public class ProjectEntry {

    /**
     * THE INBOX PROJECT — the home of parentless notes: a document created without an
     * explicit project defaults to this constant (its {@code project} field initializer).
     * THE CONTRACT: the setup saves this instance ONCE — the explicit id {@code "common"}
     * is honored by the save path, so the record lands with the well-known id and every
     * default declaration (childId → "common") resolves. Re-saving is a no-op (the same
     * id = update of the same record).
     */
    public static final ProjectEntry COMMON_PROJECT = new ProjectEntry("common", "common");

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.UUID_GENERATOR)
    private String id;

    private String title;

    private String description;

    private List<String> directives;

    public ProjectEntry() {

    }

    public ProjectEntry(String id, String title) {
        this.id = id;
        this.title = title;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getDirectives() {
        return directives;
    }

    public void setDirectives(List<String> directives) {
        this.directives = directives;
    }
}
