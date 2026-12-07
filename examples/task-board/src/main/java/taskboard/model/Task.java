package taskboard.model;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageParentObject;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A task: one thing to do, optionally inside a {@link Project} and carrying any number of
 * {@link Tag}s.
 * <p>
 * One relation meets here. {@code parent} is the child's side of the project foreign key (see
 * {@link Project}); the application keeps both sides in step in one transaction — set the parent,
 * add the task to the project's collection, update the project.
 * <p>
 * The tags are kept <b>by name</b>, not as object references. With the engine 2.2.0 a task–tag
 * relation made ordinary commands fail at the commit ("Index: -1"), and so did search indexes on
 * the tags and the projects (docs/tasks/2.3.0/05-task-manager-example.md, the findings). With names there is one relation
 * in the storage and one indexed field, every command stays one transaction, and a tag rename or
 * delete updates the tasks that carry it. {@link #getTags()} answers the {@link Tag}s these names
 * stand for — filled in by the application when it reads the task, never stored.
 * <p>
 * The {@code by_status} index on {@code status} serves the status filter and the dashboard
 * counts — an enum is indexed by its constant name and answers {@code EQUALS} and {@code IN}
 * (docs/SEARCH-GUIDE.md, §10 "the task manager, end to end").
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"})
public class Task {

    /** The highest priority a task can have. */
    public static final int MIN_PRIORITY = 1;

    /** The lowest priority a task can have. */
    public static final int MAX_PRIORITY = 5;

    /** The priority of a task created without one — the middle of the scale. */
    public static final int DEFAULT_PRIORITY = 3;

    @XdStorageObjectId
    private Long id;

    private String title;

    private String description;

    private TaskStatus status;

    /** 1 (the most important) to 5; {@link #MIN_PRIORITY} is the top of the scale. */
    private int priority;

    /** The day the task is due; {@code null} when it has no due date. */
    private LocalDate dueDate;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @XdStorageParentObject
    private Project parent;

    /** The names of the tags the task carries; {@code null} until the first one. */
    private List<String> tagNames;

    /**
     * What {@link #getTags()} answers. Named so on purpose: the storage persists a property when
     * a getter has a backing field of that name and a setter — {@code getTags()} has no field
     * {@code tags}, so it is a computed property and never stored; this field has no getter.
     */
    private List<Tag> resolvedTags;

    /**
     * The links this task holds — to the tasks it points at, at most one per task; {@code null}
     * until the first one. A link is the other task's id and a {@link TaskLinkKind}; the board
     * draws each one as an arrow from this task to the other.
     */
    private List<TaskLink> links;

    public Task() {
    }

    /**
     * A new open task of default priority.
     *
     * @param title the title
     */
    public Task(final String title) {
        this.title = title;
        this.status = TaskStatus.OPEN;
        this.priority = DEFAULT_PRIORITY;
    }

    public Long getId() {
        return id;
    }

    public void setId(final Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(final String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(final String description) {
        this.description = description;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(final TaskStatus status) {
        this.status = status;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(final int priority) {
        this.priority = priority;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(final LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(final LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(final LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * The project the task belongs to, or {@code null} for a standalone task. On a freshly loaded
     * task the project carries only its id until the application hydrates it.
     *
     * @return the owning project or {@code null}
     */
    public Project getParent() {
        return parent;
    }

    public void setParent(final Project parent) {
        this.parent = parent;
    }

    /**
     * The tags the task carries — never {@code null}. What the application resolved when it read
     * the task (see {@link #carryTags(List)}); a task nobody resolved yet answers an empty list.
     *
     * @return the tags, in the order they were attached
     */
    public List<Tag> getTags() {
        return resolvedTags != null ? resolvedTags : Collections.emptyList();
    }

    /**
     * Makes {@link #getTags()} answer the tags behind {@link #getTagNames()}; called by the
     * application inside the transaction that read the task.
     *
     * @param tags the tags in the order of the names; {@code null} empties the answer
     */
    public void carryTags(final List<Tag> tags) {
        this.resolvedTags = tags == null ? null : List.copyOf(tags);
    }

    /**
     * The names of the tags the task carries — what the storage keeps; never {@code null}.
     *
     * @return the names, each once
     */
    public List<String> getTagNames() {
        return tagNames != null ? tagNames : Collections.emptyList();
    }

    public void setTagNames(final List<String> tagNames) {
        this.tagNames = tagNames == null || tagNames.isEmpty() ? null : new ArrayList<>(tagNames);
    }

    /**
     * Adds a tag's name unless the task carries it already.
     *
     * @param name the name; {@code null} or blank is ignored
     */
    public void addTagName(final String name) {
        if (name == null || name.isBlank() || getTagNames().contains(name)) {
            return;
        }
        if (tagNames == null) {
            tagNames = new ArrayList<>();
        }
        tagNames.add(name);
    }

    /**
     * Removes a tag's name if the task carries it.
     *
     * @param name the name
     */
    public void removeTagName(final String name) {
        if (tagNames != null) {
            tagNames.remove(name);
            if (tagNames.isEmpty()) {
                tagNames = null;
            }
        }
    }

    /**
     * The links this task holds — what the storage keeps; never {@code null}.
     *
     * @return the links, in the order they were added, at most one per task
     */
    public List<TaskLink> getLinks() {
        return links != null ? links : Collections.emptyList();
    }

    public void setLinks(final List<TaskLink> links) {
        this.links = links == null || links.isEmpty() ? null : new ArrayList<>(links);
    }

    /**
     * Adds a link to another task. A task is linked to another at most once: a second link to the
     * same task changes what the first one means.
     *
     * @param taskId the other task's id
     * @param kind   what the link means
     */
    public void addLink(final Long taskId, final TaskLinkKind kind) {
        for (final TaskLink link : getLinks()) {
            if (taskId.equals(link.getTaskId())) {
                link.setKind(kind);
                return;
            }
        }
        if (links == null) {
            links = new ArrayList<>();
        }
        links.add(new TaskLink(taskId, kind));
    }

    /**
     * Removes the link to another task, whatever it means.
     *
     * @param taskId the other task's id
     * @return whether there was a link
     */
    public boolean removeLink(final Long taskId) {
        if (links == null) {
            return false;
        }
        final boolean removed = links.removeIf(link -> taskId.equals(link.getTaskId()));
        if (links.isEmpty()) {
            links = null;
        }
        return removed;
    }

    /** The links this task holds to another task — at most one. */
    public boolean linksTo(final Long taskId) {
        for (final TaskLink link : getLinks()) {
            if (taskId.equals(link.getTaskId())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "#" + id + " " + title + " (" + status + ")";
    }
}
