package io.github.xdstorage;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/** THE SEARCH-INDEX CRASH PROBE (task 17 C3): the slug-indexed entity for the
 *  crash-reopen pin — the saves = the search-index inserts (the W-4b journal
 *  layer); the crash = the kill; the reopen = the by_slug seek = the pin's
 *  point. The id = the string (the primary index), the slug = the unique
 *  search index. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_slug", indexFieldNames = {"slug"}, unique = true)
public class SlugEntity {
    @XdStorageObjectId
    private String id;
    private String slug;
    private String title;

    public SlugEntity() {
    }

    public SlugEntity(final String id, final String slug, final String title) {
        this.id = id;
        this.slug = slug;
        this.title = title;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
}
