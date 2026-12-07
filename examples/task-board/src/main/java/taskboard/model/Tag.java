package taskboard.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * A label that any number of tasks can carry. A task keeps a tag by its {@code name}
 * ({@link Task#getTagNames()}), not as an object reference — see {@link Task} for why; so a
 * rename updates the tasks that carry the tag, and a tag is deleted in one transaction with the
 * tasks that named it.
 * <p>
 * No search index: a tracker has few tags, and the lookup by name reads them all. With the
 * engine 2.2.0 a search index here made ordinary commands fail at the commit — a new tag saved
 * in a transaction that also writes a task (docs/tasks/2.3.0/05-task-manager-example.md, the findings) — so the index
 * was taken out, not the commands.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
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
