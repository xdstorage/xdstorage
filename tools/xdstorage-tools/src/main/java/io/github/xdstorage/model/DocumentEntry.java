package io.github.xdstorage.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.*;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
@XdStorageObjectSearchIndex(indexName = "by_type", indexFieldNames = {"type"})
@XdStorageObjectSearchIndex(indexName = "by_labels", indexFieldNames = {"labels"})
public class DocumentEntry {

    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private Long id;

    @XdStorageParentObject
    @XdStorageLoadByGetMethod
    private ProjectEntry project = ProjectEntry.COMMON_PROJECT;

    /**
     * The unique handle the TargetKind.DOC links speak: &lt;kebab-name&gt; (a base note)
     * or the repo path ("docs/GUIDE.md").
     */
    private String slug;

    private DocumentType type;

    @XdStorageFullTextSearchField(index = "document-index")
    private String title;

    /** The free one-liner summary (the search-prime field; the migrated notes' description). */
    @XdStorageFullTextSearchField(index = "document-index")
    private String description;

    /** THE SEARCH MIRROR (2026-12-20): description + все тела параграфов — единый
     *  указатель полнотекстового поиска по всей заметке. Поддерживается сервисным
     *  слоем (XdKbOps): запись/дополнение пересобирают зеркало автоматически. */
    @XdStorageFullTextSearchField(index = "document-index")
    private String searchText;

    @XdStorageFullTextSearchField(index = "document-index")
    private List<String> labels;

    /** WHO filed it: zcode-main | dbms-dev | qwen | owner | importer. */
    private String author;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<DocumentParagraphEntry> paragraphs = new ArrayList<>();

    private LocalDateTime created;

    private LocalDateTime updated;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ProjectEntry getProject() {
        return project;
    }

    public void setProject(ProjectEntry project) {
        this.project = project;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public DocumentType getType() {
        return type;
    }

    public void setType(DocumentType type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<String> getLabels() {
        return labels;
    }

    public void setLabels(List<String> labels) {
        this.labels = labels;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    /** THE SEARCH MIRROR SYNC: пересобирает searchText из description + тел
     *  параграфов. Вызывается сервисным слоем (и любым прямым save — зеркала
     *  обязательны для FTS-видимости тел). */
    public void syncSearchText() {
        final StringBuilder sb = new StringBuilder();
        if (description != null && !description.isBlank()) {
            sb.append(description).append('\n');
        }
        for (final DocumentParagraphEntry p : paragraphs) {
            if (p.getBody() != null && !p.getBody().isBlank()) {
                sb.append(p.getBody()).append('\n');
            }
        }
        this.searchText = sb.toString().trim();
    }

    public String getSearchText() {
        return searchText;
    }

    public void setSearchText(String searchText) {
        this.searchText = searchText;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public List<DocumentParagraphEntry> getParagraphs() {
        return paragraphs;
    }

    public void setParagraphs(List<DocumentParagraphEntry> paragraphs) {
        this.paragraphs = paragraphs;
    }

    public LocalDateTime getCreated() {
        return created;
    }

    public void setCreated(LocalDateTime created) {
        this.created = created;
    }

    public LocalDateTime getUpdated() {
        return updated;
    }

    public void setUpdated(LocalDateTime updated) {
        this.updated = updated;
    }
}
