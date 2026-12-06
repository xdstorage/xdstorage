package taskmgr.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

/**
 * A label that any number of tasks can carry. A task keeps a tag by its {@code name}
 * ({@link Task#getTagNames()}), not as an object reference — see {@link Task} for why; so a
 * rename updates the tasks that carry the tag, and a tag is deleted in one transaction with the
 * tasks that named it.
 * <p>
 * The lookup by name goes through the search index (the {@code tag} index on
 * {@code name}). The index was taken out when the engine 2.2.0 made ordinary commands
 * fail at the commit with an index here; the engine fix (docs/tasks/2.3.0/06-tme-findings-fix.md,
 * the canonical-registry admission guard) removed the failure mode, and the index is back.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "tag", indexFieldNames = {"name"})
public class Tag {

    @XdStorageObjectId
    private Long id;

    private String name;

    /** A display hint for the GUI, {@code #RRGGBB}; may be {@code null}. */
    private String color;

    public Tag() {
    }

    public Tag(final String name) {
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public String getColor() {
        return color;
    }

    public void setColor(final String color) {
        this.color = color;
    }

    @Override
    public String toString() {
        return name;
    }
}
