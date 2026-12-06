package taskmgr.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The parity between the records and the structures derived from them: the search index on the
 * status, the project relation, the tag names. The records are the truth an index and a
 * collection are built from — so each comparison counts one thing twice, once from the records
 * and once from what a lookup serves, and names every id the two disagree on.
 * <p>
 * This is the search-coverage parity of the engine's own matrix ({@code count == find ==
 * brute force}) run on a real folder. It sees what the file-level inspection cannot: an index
 * whose files are whole and whose answers are not (docs/tasks/2.3.0/07 — the records a search
 * by status does not return; on a folder built before that fix, every write to them is refused
 * too — measured on a copy of a live folder: 145 of 145).
 * <p>
 * A lookup that fails is a finding too, never the end of the check: the report is what
 * {@code inspect} prints, and an inspection that dies says nothing.
 */
final class Parity {

    /** How many ids a message names before it only counts them. */
    private static final int NAMED = 12;

    private Parity() {
    }

    /**
     * One disagreement.
     *
     * @param message the finding in words — what {@code findings} lists
     * @param detail  what was compared, as plain JSON values
     */
    record Finding(String message, Map<String, Object> detail) {

        /** The finding for the JSON document: the detail, then the message. */
        Map<String, Object> json() {
            final Map<String, Object> json = new LinkedHashMap<>(detail);
            json.put("message", message);
            return json;
        }
    }

    /**
     * The check of one folder.
     *
     * @param counts   what was counted
     * @param findings the disagreements, in the order checked
     */
    record Report(Map<String, Object> counts, List<Finding> findings) {
    }

    /**
     * Checks the folder: its tasks against the status index, its projects against the tasks that
     * point at them, its tags against the names the tasks carry.
     *
     * @param s  the storage
     * @param tx the transaction — read-only; nothing here writes
     * @return the report
     * @throws XdStorageException when the records themselves cannot be read
     */
    static Report check(final IXdFileStorage s, final IXdStorageTransaction tx) throws XdStorageException {
        final List<Task> tasks = new ArrayList<>(s.load(Task.class, tx));
        tasks.sort(Comparator.comparing(Task::getId));
        final List<Project> projects = new ArrayList<>(s.load(Project.class, tx));
        final List<Tag> tags = new ArrayList<>(s.load(Tag.class, tx));
        final List<Finding> findings = new ArrayList<>();

        final Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("tasks", ordered("records", size(tasks), "byStatus", statusIndex(s, tx, tasks, findings)));
        counts.put("projects", relation(projects, tasks, findings));
        counts.put("tags", tagNames(tags, tasks, findings));
        return new Report(counts, findings);
    }

    /**
     * The tasks a search for their own status does not return. On a folder built before the
     * engine's enum-index fix these are the records the storage refuses a write to
     * ({@link IndexRefusal}) — measured on a copy of a live folder: 145 of 145. A refused write
     * names its records by the refusal itself; this only narrows which of them the search misses.
     * <p>
     * Not the same set in general: a record the fixed engine writes into such a folder
     * afterwards is returned by no search either, and its writes go through (measured: a task
     * marked done there stays writable, and is listed here).
     *
     * @param s  the storage
     * @param tx the transaction
     * @return their ids; empty when the search returns every record
     * @throws XdStorageException when the records cannot be read
     */
    static Set<Long> missedByTheStatusIndex(final IXdFileStorage s, final IXdStorageTransaction tx)
            throws XdStorageException {
        final List<Task> tasks = new ArrayList<>(s.load(Task.class, tx));
        final Set<Long> missed = new LinkedHashSet<>();
        for (final TaskStatus status : TaskStatus.values()) {
            final List<Long> records = new ArrayList<>();
            for (final Task task : tasks) {
                if (task.getStatus() == status) {
                    records.add(task.getId());
                }
            }
            missed.addAll(without(records, ids(TaskManager.tasksByStatus(s, tx, List.of(status)))));
        }
        return missed;
    }

    /** The application's entity classes, as the file-level report names them. */
    private static final Set<String> ENTITIES = Set.of("Task", "Project", "Tag");

    /**
     * What the file-level report counts but does not judge: a class whose records are all gone
     * while its id index still lists them. The engine compares the two only while the data
     * directory is there to count — a missing one is answered OK, and the storage then loads
     * nothing (measured: {@code data/Task} removed from a folder with one task).
     *
     * @param classes the {@code classes} of the engine's report
     * @return the findings; empty when every entity class has its records
     */
    static List<Finding> missingRecords(final List<?> classes) {
        final List<Finding> findings = new ArrayList<>();
        for (final Object row : classes) {
            final Map<?, ?> counts = (Map<?, ?>) row;
            if (!ENTITIES.contains(String.valueOf(counts.get("class")))) {
                continue;
            }
            final long records = ((Number) counts.get("records")).longValue();
            final long entries = ((Number) counts.get("indexEntries")).longValue();
            if (records == 0 && entries != 0) {
                findings.add(new Finding(counts.get("class") + ": the files hold no record while the id index holds "
                        + count(entries, "entry") + " — the records of the class are gone; restore the folder"
                        + " from a copy",
                        ordered("check", "records", "class", counts.get("class"), "records", records,
                                "indexEntries", entries)));
            }
        }
        return findings;
    }

    // ---------------------------------------------------------------- the status index

    /** Every status separately (what {@code --status} asks) and all of them together. */
    private static Map<String, Object> statusIndex(final IXdFileStorage s, final IXdStorageTransaction tx,
                                                   final List<Task> tasks, final List<Finding> findings) {
        final Map<TaskStatus, List<Long>> records = new EnumMap<>(TaskStatus.class);
        for (final TaskStatus status : TaskStatus.values()) {
            records.put(status, new ArrayList<>());
        }
        final List<Long> noStatus = new ArrayList<>();
        for (final Task task : tasks) {
            if (task.getStatus() == null) {
                noStatus.add(task.getId());
            } else {
                records.get(task.getStatus()).add(task.getId());
            }
        }

        final Map<String, Object> counts = new LinkedHashMap<>();
        for (final TaskStatus status : TaskStatus.values()) {
            final int found = records.get(status).size();
            final Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("check", "Task.by_status");
            detail.put("status", status.name());
            detail.put("records", (long) found);
            try {
                final Collection<Task> answered = TaskManager.tasksByStatus(s, tx, List.of(status));
                int hollow = 0;
                for (final Task task : answered) {
                    if (task == null) {
                        hollow++;
                    }
                }
                final Set<Long> indexed = ids(answered);
                final long counted = TaskManager.countByStatus(s, tx, status);
                final List<Long> notReturned = without(records.get(status), indexed);
                final List<Long> notOfStatus = without(indexed, new LinkedHashSet<>(records.get(status)));
                detail.put("index", (long) answered.size());
                detail.put("counted", counted);
                detail.put("notReturned", notReturned);
                detail.put("notRecordsOfStatus", notOfStatus);
                counts.put(status.name(), ordered("records", (long) found, "index", (long) indexed.size()));
                if (!notReturned.isEmpty() || !notOfStatus.isEmpty() || counted != indexed.size() || hollow > 0) {
                    detail.put("loadNoRecord", hollow);
                    findings.add(new Finding(statusGap(status, found, answered.size(), hollow, indexed.size(),
                            counted, notReturned, notOfStatus), detail));
                }
            } catch (final XdStorageException | RuntimeException e) {
                detail.put("error", said(e));
                counts.put(status.name(), ordered("records", (long) found, "index", null));
                findings.add(new Finding("Task.by_status [" + status + "]: the index could not be read — "
                        + said(e), detail));
            }
        }

        // the union of every status: the IN a multi-status filter asks
        final Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("check", "Task.by_status");
        detail.put("status", "every status together");
        try {
            final Set<Long> union = ids(TaskManager.tasksByStatus(s, tx, List.of(TaskStatus.values())));
            final List<Long> outside = without(ids(tasks), union);
            detail.put("records", size(tasks));
            detail.put("index", (long) union.size());
            detail.put("notReturned", outside);
            if (!outside.isEmpty()) {
                findings.add(new Finding("Task.by_status [every status together]: the index answers "
                        + union.size() + " of " + tasks.size() + " records — not returned by the search: "
                        + named(outside),
                        detail));
            }
        } catch (final XdStorageException | RuntimeException e) {
            detail.put("error", said(e));
            findings.add(new Finding("Task.by_status [every status together]: the index could not be read — "
                    + said(e), detail));
        }
        if (!noStatus.isEmpty()) {
            findings.add(new Finding(noStatus.size() + (noStatus.size() == 1 ? " task carries" : " tasks carry")
                    + " no status: " + named(noStatus), ordered("check", "Task.status", "ids", noStatus)));
        }
        return counts;
    }

    private static String statusGap(final TaskStatus status, final int found, final int answered, final int hollow,
                                    final int indexed, final long counted, final List<Long> notReturned,
                                    final List<Long> notOfStatus) {
        final StringBuilder message = new StringBuilder("Task.by_status [" + status + "]: the index answers ")
                .append(answered).append(" of ").append(found).append(" records");
        if (hollow > 0) {
            message.append(" — ").append(hollow).append(hollow == 1 ? " of them loads no record"
                    : " of them load no record");
        }
        if (!notReturned.isEmpty()) {
            // what was measured: the search for this status does not return them. Whether a write
            // goes through is the write's own to say (INDEX_GAP names it there)
            message.append(" — not returned by the search: ").append(named(notReturned));
        }
        if (!notOfStatus.isEmpty()) {
            message.append("; answers ").append(named(notOfStatus)).append(", which are not ").append(status)
                    .append(" records");
        }
        if (counted != indexed) {
            message.append("; count() says ").append(counted);
        }
        return message.toString();
    }

    // ---------------------------------------------------------------- the project relation

    /** Each project's collection against the tasks whose parent points at it. */
    private static Map<String, Object> relation(final List<Project> projects, final List<Task> tasks,
                                                final List<Finding> findings) {
        final Set<Long> known = new LinkedHashSet<>();
        for (final Project project : projects) {
            known.add(project.getId());
        }
        final Map<Long, List<Long>> pointing = new TreeMap<>();
        final List<Long> nowhere = new ArrayList<>();
        for (final Task task : tasks) {
            if (task.getParent() == null || task.getParent().getId() == null) {
                continue;
            }
            final Long parent = task.getParent().getId();
            if (known.contains(parent)) {
                pointing.computeIfAbsent(parent, id -> new ArrayList<>()).add(task.getId());
            } else {
                nowhere.add(task.getId());
            }
        }

        long collected = 0;
        for (final Project project : projects) {
            final List<Long> collection = new ArrayList<>();
            for (final Task stub : project.getTasks()) {
                if (stub != null && stub.getId() != null) {
                    collection.add(stub.getId());
                }
            }
            collected += collection.size();
            final List<Long> pointingHere = pointing.getOrDefault(project.getId(), List.of());
            final List<Long> onlyCollected = without(collection, new LinkedHashSet<>(pointingHere));
            final List<Long> onlyPointing = without(pointingHere, new LinkedHashSet<>(collection));
            if (!onlyCollected.isEmpty() || !onlyPointing.isEmpty()) {
                final List<String> sides = new ArrayList<>();
                if (!onlyCollected.isEmpty()) {
                    sides.add("in the collection only: " + named(onlyCollected));
                }
                if (!onlyPointing.isEmpty()) {
                    sides.add("pointing at the project only: " + named(onlyPointing));
                }
                findings.add(new Finding("Project.tasks [" + project.getName() + " (#" + project.getId()
                        + ")]: the collection and the tasks' parent disagree — " + String.join("; ", sides),
                        ordered("check", "Project.tasks", "project", project.getId(), "name", project.getName(),
                                "inCollectionOnly", onlyCollected, "pointingOnly", onlyPointing)));
            }
        }
        if (!nowhere.isEmpty()) {
            findings.add(new Finding(nowhere.size() + (nowhere.size() == 1 ? " task points" : " tasks point")
                    + " at a project that does not exist: " + named(nowhere),
                    ordered("check", "Task.parent", "ids", nowhere)));
        }
        long pointers = 0;
        for (final List<Long> pointingThere : pointing.values()) {
            pointers += pointingThere.size();
        }
        return ordered("records", size(projects), "inCollections", collected, "pointing", pointers);
    }

    // ---------------------------------------------------------------- the tag names

    /** The names the tasks carry against the tags that exist. */
    private static Map<String, Object> tagNames(final List<Tag> tags, final List<Task> tasks,
                                                final List<Finding> findings) {
        final Map<String, List<Long>> carriers = new TreeMap<>();
        for (final Tag tag : tags) {
            carriers.computeIfAbsent(tag.getName(), name -> new ArrayList<>()).add(tag.getId());
        }
        for (final Map.Entry<String, List<Long>> entry : carriers.entrySet()) {
            if (entry.getValue().size() > 1) {
                findings.add(new Finding("Tag: the name '" + entry.getKey() + "' is carried by "
                        + entry.getValue().size() + (entry.getValue().size() == 1 ? " tag: " : " tags: ")
                        + spelled(entry.getValue()),
                        ordered("check", "Tag.name", "name", entry.getKey(), "ids", entry.getValue())));
            }
        }

        final Map<String, List<Long>> dangling = new TreeMap<>();
        long attachments = 0;
        for (final Task task : tasks) {
            for (final String name : task.getTagNames()) {
                attachments++;
                if (!carriers.containsKey(name)) {
                    dangling.computeIfAbsent(name, key -> new ArrayList<>()).add(task.getId());
                }
            }
        }
        for (final Map.Entry<String, List<Long>> entry : dangling.entrySet()) {
            findings.add(new Finding("Task.tagNames: the name '" + entry.getKey() + "' is on "
                    + entry.getValue().size() + (entry.getValue().size() == 1 ? " task" : " tasks")
                    + " but no tag has it: " + named(entry.getValue()),
                    ordered("check", "Task.tagNames", "name", entry.getKey(), "ids", entry.getValue())));
        }
        return ordered("records", size(tags), "attachments", attachments);
    }

    // ---------------------------------------------------------------- small things

    /** {@code n task} or {@code n tasks}. */
    static String count(final long number, final String thing) {
        return number + " " + thing + (number == 1 ? "" : "s");
    }

    /** The ids in words: all of them, or the first ones and how many there are. */
    static String named(final Collection<Long> ids) {
        final List<Long> sorted = new ArrayList<>(ids);
        sorted.sort(Comparator.naturalOrder());
        if (sorted.size() <= NAMED) {
            return spelled(sorted);
        }
        return spelled(sorted.subList(0, NAMED)) + ", … (" + sorted.size() + " in all)";
    }

    private static String spelled(final Collection<Long> ids) {
        final StringBuilder text = new StringBuilder();
        for (final Long id : ids) {
            text.append(text.length() == 0 ? "" : ", ").append(id);
        }
        return text.toString();
    }

    private static List<Long> without(final Collection<Long> of, final Set<Long> in) {
        final List<Long> rest = new ArrayList<>();
        for (final Long id : of) {
            if (!in.contains(id)) {
                rest.add(id);
            }
        }
        return rest;
    }

    /** The ids of these tasks; an entry the index answered that loads no record contributes none. */
    private static Set<Long> ids(final Collection<Task> tasks) {
        final Set<Long> ids = new LinkedHashSet<>();
        for (final Task task : tasks) {
            if (task != null) {
                ids.add(task.getId());
            }
        }
        return ids;
    }

    private static List<Long> ids(final List<Task> tasks) {
        final List<Long> ids = new ArrayList<>(tasks.size());
        for (final Task task : tasks) {
            ids.add(task.getId());
        }
        return ids;
    }

    private static long size(final Collection<?> things) {
        return things.size();
    }

    private static String said(final Throwable e) {
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** A map that keeps the order it was filled in. */
    private static Map<String, Object> ordered(final Object... keysAndValues) {
        final Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }
}
