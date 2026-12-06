package taskmgr.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A project: a named group of tasks.
 * <p>
 * {@code tasks} is the parent's side of a foreign-key relation — a {@code @XdStorageAutoSave}
 * collection whose elements carry the {@code @XdStorageParentObject} back-reference
 * ({@link Task#getParent()}). The engine maintains the relation (docs/GUIDE.md, "Foreign keys and
 * the secondary keys"): an update of a project upserts the tasks it holds, and a project that
 * still has tasks cannot be deleted — the tasks go first, then the project.
 * <p>
 * The collection is deliberately NOT lazy: the application loads what it needs inside the
 * transaction that read the project and hands out ready snapshots, so nothing depends on a
 * transaction being current at the moment of a getter call.
 * <p>
 * The lookup by name goes through the search index (the {@code proj} index on
 * {@code name}); the index is back with the engine fix — see {@link Tag}.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "proj", indexFieldNames = {"name"})
public class Project {

    @XdStorageObjectId
    private Long id;

    private String name;

    private String description;

    private LocalDateTime createdAt;

    @XdStorageAutoSave
    private List<Task> tasks;

    public Project() {
    }

    public Project(final String name) {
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

    public String getDescription() {
        return description;
    }

    public void setDescription(final String description) {
        this.description = description;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(final LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    /**
     * The tasks the project holds as the storage loaded them — never {@code null}. On a freshly
     * loaded project the elements carry only their ids until the application hydrates them.
     *
     * @return the tasks, an empty list when the project holds none
     */
    public List<Task> getTasks() {
        return tasks != null ? tasks : Collections.emptyList();
    }

    public void setTasks(final List<Task> tasks) {
        this.tasks = tasks;
    }

    /**
     * Adds a task unless the project already holds one with the same id — a duplicate
     * (parent, child) pair is refused by the engine at commit.
     *
     * @param task the task to add; {@code null} is ignored
     */
    public void addTask(final Task task) {
        if (task == null) {
            return;
        }
        if (tasks == null) {
            tasks = new ArrayList<>();
        }
        for (final Task held : tasks) {
            if (held != null && task.getId() != null && task.getId().equals(held.getId())) {
                return;
            }
        }
        tasks.add(task);
    }

    /**
     * Removes the task with the same id, if the project holds it.
     *
     * @param task the task to remove; {@code null} or without an id is ignored
     */
    public void removeTask(final Task task) {
        if (tasks == null || task == null || task.getId() == null) {
            return;
        }
        tasks.removeIf(held -> held != null && task.getId().equals(held.getId()));
    }

    @Override
    public String toString() {
        return name;
    }
}
