package taskmgr.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.foreignkey.XdStorageForeignKeyViolationException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageFolderLock.XdStorageInUseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * The application's storage layer: every operation of the task manager, each one transaction.
 * <p>
 * What an operation hands out is a ready snapshot — the project and the tags of a task are
 * hydrated inside the transaction that read it, so nothing returned depends on a transaction
 * being open later. Changes go in as {@link TaskInput}, applied to freshly loaded objects.
 * <p>
 * The write sequences follow the engine's foreign-key rules (docs/GUIDE.md, "Foreign keys and the
 * secondary keys"): a task enters a project through the project's collection, leaves it the same
 * way, and is deleted only after nothing refers to it any more — a task from its project, a
 * project from its tasks. The application never reaches a commit veto: every refusal is decided
 * before the first write.
 * <p>
 * Tags are names on the task (see {@link taskmgr.model.Task}), so the project relation is the
 * only one in the storage and {@code Task.status} the only indexed field: with the engine 2.2.0 a
 * second relation and search indexes on the tags and the projects made ordinary commands fail at
 * the commit (docs/tasks/2.3.0/05-task-manager-example.md, the findings). A tag that does not exist yet is saved by the
 * application in the transaction of the tasks that carry it ({@link #saveMissingTags}); a rename
 * or a delete updates the tasks carrying the name; and a task is deleted with every project
 * updated, because the engine keeps the foreign-key pair of a project the task once left.
 * <p>
 * The class is not thread-safe — use it from one thread (the CLI thread, or the Swing event
 * thread).
 */
public final class TaskManager implements AutoCloseable {

    /** The index on {@link Task#getStatus()}. */
    static final String STATUS_INDEX = "by_status";

    /** How the engine names that index's tree — in its refusals, for one. */
    static final String STATUS_TREE = "Task-" + STATUS_INDEX;

    /** The environment variable that overrides the data folder. */
    public static final String DATA_FOLDER_ENV = "TASK_MANAGER_DATA";

    /**
     * The environment variable that moves the application's home folder: the data folder is
     * {@code storage/} under it, and the logs are kept there too ({@code logback.xml} reads the
     * same variable).
     */
    public static final String HOME_ENV = "TASK_MANAGER_HOME";

    /** The data folder under the application's home, when nothing else names one. */
    public static final String STORAGE_FOLDER = "storage";

    private static final Logger LOG = LoggerFactory.getLogger(TaskManager.class);

    private static final int FRAGMENT_SIZE = 128;
    private static final Pattern NUMERIC = Pattern.compile("\\d+");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Comparator<Project> BY_NAME = Comparator
            .comparing(Project::getName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Project::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** The folders open in this JVM: the provider registers a storage by name, not by folder. */
    private static final Set<Path> OPEN_FOLDERS = ConcurrentHashMap.newKeySet();

    /** One unit of work inside a transaction. */
    private interface Work<T> {
        T run(IXdFileStorage storage, IXdStorageTransaction tx) throws XdStorageException;
    }

    private final Path folder;
    private IXdFileStorage storage;

    private TaskManager(final Path folder, final IXdFileStorage storage) {
        this.folder = folder;
        this.storage = storage;
    }

    /**
     * The folder the application stores in when {@code --data} is not given: the
     * {@code TASK_MANAGER_DATA} environment variable, else {@code storage/} under the application's
     * home folder — {@code TASK_MANAGER_HOME}, else {@code ~/.task-manager}.
     *
     * @return the default folder
     */
    public static Path defaultFolder() {
        return defaultFolder(System.getenv(DATA_FOLDER_ENV), System.getenv(HOME_ENV),
                System.getProperty("user.home"));
    }

    /** {@link #defaultFolder()} over given variables and user home: the rule itself, to test. */
    static Path defaultFolder(final String dataVariable, final String homeVariable, final String userHome) {
        final String data = blankToNull(dataVariable);
        if (data != null) {
            return Path.of(data.trim());
        }
        final String home = blankToNull(homeVariable);
        return (home == null ? Path.of(userHome, ".task-manager") : Path.of(home.trim()))
                .resolve(STORAGE_FOLDER);
    }

    /**
     * Opens the data folder, creating it when it does not exist.
     *
     * @param folder the folder; relative paths resolve against the working directory
     * @return the open task manager
     * @throws AppException.InUse   when another process (or instance) holds the folder — one
     *                              writer at a time
     * @throws AppException.Storage when the folder is not a folder, cannot be created, or the
     *                              storage cannot open
     */
    public static TaskManager open(final Path folder) {
        return open(folder, storage -> storage);
    }

    /**
     * Opens the data folder over a storage a test dresses up — one that fails a call the way the
     * engine does, for example. Only the first open goes through {@code decorated}; a storage
     * reopened after a failure is the plain one.
     *
     * @param folder    the folder
     * @param decorated what to wrap the storage in
     * @return the open task manager
     * @see #open(Path)
     */
    static TaskManager open(final Path folder, final UnaryOperator<IXdFileStorage> decorated) {
        final Path absolute = folder.toAbsolutePath().normalize();
        if (!OPEN_FOLDERS.add(absolute)) {
            throw new AppException.InUse("the data folder " + absolute + " is already open in this process");
        }
        try {
            // said here, not by createDirectories: the path may be a file, and every platform
            // has to hear the same thing
            if (Files.exists(absolute) && !Files.isDirectory(absolute)) {
                throw new AppException.Storage("cannot open the data folder " + absolute
                        + ": it is not a folder");
            }
            Files.createDirectories(absolute);
            return new TaskManager(absolute, decorated.apply(openStorage(absolute)));
        } catch (final AppException e) {
            OPEN_FOLDERS.remove(absolute);
            throw e;
        } catch (final IOException | RuntimeException e) {
            OPEN_FOLDERS.remove(absolute);
            throw translate(e, "cannot open the data folder " + absolute, says(e, absolute));
        }
    }

    /**
     * What went wrong with the folder, in words. The exceptions of {@link Files} often carry
     * nothing but the path — "cannot open the data folder /x: /x" says nothing twice.
     */
    private static String says(final Throwable e, final Path folder) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof AccessDeniedException) {
                return "permission denied";
            }
        }
        final String message = e.getMessage();
        if (message == null || message.isBlank() || message.equals(folder.toString())) {
            return "the file system refused it (" + e.getClass().getSimpleName() + ")";
        }
        return message;
    }

    private static IXdFileStorage openStorage(final Path folder) {
        return XdStorageProvider.newOrGetFileStorage(storageName(folder), folder.toString(), FRAGMENT_SIZE,
                FilesFormat.YAML,
                // the application closes the storage itself (try-with-resources, the window's
                // close); daemon workers are the net that keeps a CLI process from hanging when a
                // shutdown is skipped by an abnormal exit
                XdStorageConfig.builder().daemonWorkerThreads(true).build());
    }

    /** A name derived from the folder path: the same folder keeps its name across reopens. */
    private static String storageName(final Path folder) {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(folder.toString().getBytes(StandardCharsets.UTF_8));
            final StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return "task-manager-" + hex;
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** The data folder, absolute and normalized. */
    public Path folder() {
        return folder;
    }

    /** Tells whether the storage is open. */
    public synchronized boolean isClosed() {
        return storage == null;
    }

    /**
     * How many times a failed write reopened the storage — the witness of a retry: one reopening
     * per failed attempt, so a write refused by an index gap and tried again counts two.
     */
    synchronized int reopenings() {
        return reopenings;
    }

    /**
     * Closes the storage and releases the folder. Idempotent.
     */
    @Override
    public synchronized void close() {
        final IXdFileStorage open = storage;
        storage = null;
        OPEN_FOLDERS.remove(folder);
        if (open != null) {
            open.shutdown();
        }
    }

    // ---------------------------------------------------------------- transactions

    private synchronized IXdFileStorage storage() {
        if (storage == null) {
            throw new AppException.Storage("the storage is closed — start the application again");
        }
        return storage;
    }

    /**
     * Runs a read-only unit of work. The application-level refusals are decided here as well —
     * nothing was written, so a rollback is all it takes.
     */
    private <T> T read(final Work<T> work) {
        IXdStorageTransaction tx = null;
        try {
            final IXdFileStorage s = storage();
            tx = s.beginTransaction();
            final T result = work.run(s, tx);
            tx.commit();
            return result;
        } catch (final AppException e) {
            rollback(tx);
            throw e;
        } catch (final XdStorageException | RuntimeException e) {
            rollback(tx);
            throw translate(e, null);
        }
    }

    /**
     * Runs a unit of work that writes. An application-level refusal is raised BEFORE the first
     * write (every operation below resolves and validates first), so it only rolls back. A
     * storage failure reopens the storage afterwards: the engine does not restore a search-index
     * entry that a rolled-back update or delete removed, and only a reopen makes the open instance
     * consistent again.
     */
    private <T> T write(final Work<T> work) {
        return write(work, null);
    }

    /**
     * Runs a unit of work that writes, knowing the records it touches. When the storage refuses
     * because an index does not reach one of them ({@link IndexRefusal}), the refusal may be a
     * shape the reopen heals — an entry a rolled-back write took out of the open instance — so the
     * work is tried ONCE more on the reopened storage. Failing again, the gap is on disk: the
     * refusal becomes {@link AppException.IndexGap}, naming the records and the index, with the
     * pointer to {@code recipe} — a record nobody can change must never fail silently.
     *
     * @param ids the records the work changes, or {@code null} when they are not known
     */
    private <T> T write(final Work<T> work, final Collection<Long> ids) {
        for (int attempt = 1; ; attempt++) {
            IXdStorageTransaction tx = null;
            try {
                final IXdFileStorage s = storage();
                tx = s.beginTransaction();
                final T result = work.run(s, tx);
                tx.commit();
                return result;
            } catch (final AppException e) {
                rollback(tx);
                throw e;
            } catch (final XdStorageException | RuntimeException e) {
                rollback(tx);
                recover();
                if (!IndexRefusal.is(e)) {
                    throw translate(e, null);
                }
                if (attempt == 1) {
                    // for the log: the refusal line the command answers in the end says of the retry
                    LOG.info("the storage refused a write — an index does not reach a record;"
                            + " trying once more on the reopened storage: {}", e.toString());
                    continue;
                }
                throw indexGap(e, ids);
            }
        }
    }

    /** The loud refusal: which records, which index, that nothing changed, and the way out. */
    private AppException.IndexGap indexGap(final Throwable refusal, final Collection<Long> ids) {
        String index = IndexRefusal.tree(refusal);
        List<Long> unreachable = new ArrayList<>();
        boolean byTheStatusIndex = false;
        if (ids != null && storage != null) {
            // the search of the reopened storage says which of these records it misses: the zombies
            // among the ids of the write — the refusal itself names only the first one it met
            IXdStorageTransaction tx = null;
            try {
                tx = storage.beginTransaction();
                final Set<Long> gap = Parity.missedByTheStatusIndex(storage, tx);
                final Set<Long> hit = new LinkedHashSet<>();
                for (final Long id : ids) {
                    if (gap.contains(id)) {
                        hit.add(id);
                    }
                }
                unreachable = new ArrayList<>(hit);
                byTheStatusIndex = !hit.isEmpty();
            } catch (final XdStorageException | RuntimeException e) {
                LOG.warn("the parity after a refused write could not be read: {}", e.toString());
            } finally {
                rollback(tx);
            }
        }
        if (unreachable.isEmpty() && ids != null) {
            unreachable = new ArrayList<>(new LinkedHashSet<>(ids));
        }
        if ((index == null || index.isEmpty()) && byTheStatusIndex) {
            index = STATUS_TREE;   // the refusal named no tree; the parity did
        }
        final int count = unreachable.size();
        final String who = count == 1 ? "task #" + unreachable.get(0)
                : count == 0 ? "the tasks" : count + " tasks (" + Parity.named(unreachable) + ")";
        final String said = refusal.getMessage() == null ? refusal.toString() : refusal.getMessage();
        return new AppException.IndexGap(who + " cannot be written: "
                + (index == null || index.isEmpty() ? "a search index" : "the search index " + index)
                + " does not reach " + (count == 1 ? "it" : "them") + " — the index is incomplete. Nothing was"
                + " changed; the write was tried once more on a reopened storage. Run `task-manager recipe`:"
                + " it lists the index rebuild. (" + said + ")", refusal, index, unreachable, true);
    }

    private static void rollback(final IXdStorageTransaction tx) {
        if (tx == null) {
            return;
        }
        try {
            tx.rollback();
        } catch (final RuntimeException e) {
            LOG.warn("the rollback of a failed transaction did not complete: {}", e.toString());
        }
    }

    /** How many times a failed write reopened the storage — one per failed attempt. */
    private int reopenings;

    /** Reopens the storage after a failed write; leaves it closed when the reopen fails too. */
    private synchronized void recover() {
        reopenings++;
        final IXdFileStorage broken = storage;
        storage = null;
        if (broken != null) {
            try {
                broken.shutdown();
            } catch (final RuntimeException e) {
                LOG.warn("the shutdown before the reopen did not complete: {}", e.toString());
            }
        }
        try {
            storage = openStorage(folder);
        } catch (final RuntimeException e) {
            LOG.error("the storage could not be reopened after a failed transaction", e);
        }
    }

    private static AppException translate(final Throwable e, final String action) {
        return translate(e, action, e.getMessage() == null ? e.toString() : e.getMessage());
    }

    /** The application's exception for a failure of the engine: {@code action: detail}. */
    private static AppException translate(final Throwable e, final String action, final String detail) {
        final String message = (action == null ? "" : action + ": ") + detail;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof XdStorageInUseException) {
                return new AppException.InUse("the data folder is open in another process — one writer at a time."
                        + " Close the other application (the GUI?), or use `inspect`, which needs no lock. ("
                        + cause.getMessage() + ")", cause);
            }
            if (cause instanceof XdStorageForeignKeyViolationException
                    || (cause.getMessage() != null && cause.getMessage().contains("foreign key"))) {
                return new AppException.Conflict("the storage refused the change at commit: " + message, cause);
            }
        }
        return new AppException.Storage(message, e);
    }

    // ---------------------------------------------------------------- projects

    /**
     * Creates a project.
     *
     * @param name        the name; unique (compared exactly)
     * @param description the description; {@code null} or blank for none
     * @return the created project
     * @throws AppException.Validation when the name is blank
     * @throws AppException.Conflict   when a project has this name already
     */
    public Project createProject(final String name, final String description) {
        final String projectName = requireName(name, "a project needs a name");
        return write((s, tx) -> {
            final Project existing = projectByName(s, tx, projectName);
            if (existing != null) {
                throw new AppException.Conflict("a project named '" + projectName + "' exists already (#"
                        + existing.getId() + ")");
            }
            final Project project = new Project(projectName);
            project.setDescription(blankToNull(description));
            project.setCreatedAt(LocalDateTime.now());
            s.save(project, tx);
            return project;
        });
    }

    /**
     * Renames a project and/or changes its description.
     *
     * @param id          the project
     * @param name        the new name, or {@code null} to keep it
     * @param description the new description ({@code null} keeps it, blank clears it)
     * @return the updated project
     * @throws AppException.NotFound  when there is no such project
     * @throws AppException.Conflict  when another project has the new name
     */
    public Project updateProject(final long id, final String name, final String description) {
        final String projectName = name == null ? null : requireName(name, "a project needs a name");
        return write((s, tx) -> {
            final Project project = loadProject(s, tx, id);
            if (projectName != null && !projectName.equals(project.getName())) {
                final Project existing = projectByName(s, tx, projectName);
                if (existing != null && !Objects.equals(existing.getId(), project.getId())) {
                    throw new AppException.Conflict("a project named '" + projectName + "' exists already (#"
                            + existing.getId() + ")");
                }
                project.setName(projectName);
            }
            if (description != null) {
                project.setDescription(blankToNull(description));
            }
            s.update(project, tx);
            return hydrateProject(s, tx, project, tagsByName(s, tx, Map.of()));
        });
    }

    /**
     * Deletes a project. A project that still holds tasks is refused unless {@code deleteTasks}
     * is set — then its tasks go first, then the project, in one transaction.
     *
     * @param id          the project
     * @param deleteTasks whether to delete the tasks it holds
     * @throws AppException.NotFound when there is no such project
     * @throws AppException.Conflict when it holds tasks and {@code deleteTasks} is not set
     */
    public void deleteProject(final long id, final boolean deleteTasks) {
        write((s, tx) -> {
            final Project project = loadProject(s, tx, id);
            final List<Task> held = new ArrayList<>();
            for (final Task stub : project.getTasks()) {
                held.add(s.load(Task.class, stub.getId(), tx));
            }
            if (!held.isEmpty() && !deleteTasks) {
                throw new AppException.Conflict("project '" + project.getName() + "' still holds "
                        + held.size() + " task(s) — move them first, or pass --delete-tasks");
            }
            for (final Task task : held) {
                detachTags(task);
                s.update(task, tx);
            }
            // a task that moved in still pairs with the project it came from
            updateEveryProject(s, tx, held, project.getId());
            for (final Task task : held) {
                s.delete(task, tx);
            }
            s.delete(project, tx);
            return null;
        });
    }

    /** Every project, by name; its tasks are hydrated. */
    public List<Project> projects() {
        return read((s, tx) -> {
            final List<Project> result = new ArrayList<>(s.load(Project.class, tx));
            final Map<String, Tag> tags = tagsByName(s, tx, Map.of());
            for (final Project project : result) {
                hydrateProject(s, tx, project, tags);
            }
            result.sort(BY_NAME);
            return result;
        });
    }

    /**
     * The project with this id.
     *
     * @throws AppException.NotFound when there is no such project
     */
    public Project project(final long id) {
        return read((s, tx) -> hydrateProject(s, tx, loadProject(s, tx, id), tagsByName(s, tx, Map.of())));
    }

    /**
     * The project with exactly this name, its tasks hydrated.
     *
     * @param name the name, compared as it is spelled
     * @return the project, or {@code null} when no project has the name
     */
    public Project projectNamed(final String name) {
        return read((s, tx) -> {
            final Project project = projectByName(s, tx, name);
            return project == null ? null : hydrateProject(s, tx, project, tagsByName(s, tx, Map.of()));
        });
    }

    // ---------------------------------------------------------------- tasks

    /**
     * Creates a task — see {@link #createTasks(List)}.
     *
     * @param input what to create
     * @return the created task
     */
    public Task createTask(final TaskInput input) {
        return createTasks(List.of(input)).get(0);
    }

    /**
     * Creates tasks in one transaction: when one is refused, none is created. A task with a
     * project joins it through the project's collection; the project must exist (an id or a
     * name). A tag that does not exist yet is created. The ids follow the order given: every
     * task is saved where it stands, and joins its project right after.
     *
     * @param inputs what to create
     * @return the created tasks, in the order given
     * @throws AppException.Validation when an input is not a whole task (the message says which)
     * @throws AppException.NotFound  when a named project does not exist
     */
    public List<Task> createTasks(final List<TaskInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            throw new AppException.Usage("nothing to create");
        }
        for (final TaskInput input : inputs) {
            TaskInput.validateForNewTask(input);
        }
        return write((s, tx) -> {
            final LocalDateTime now = LocalDateTime.now();
            final List<Task> created = new ArrayList<>(inputs.size());
            final Map<Long, Project> holders = new LinkedHashMap<>();
            final Set<String> tagNames = new LinkedHashSet<>();
            for (final TaskInput input : inputs) {
                final Project target = input.getProject() == null
                        ? null
                        : resolveProject(s, tx, input.getProject());
                final Task task = new Task(input.getTitle().trim());
                applyFields(task, input, true);
                task.setCreatedAt(now);
                task.setUpdatedAt(now);
                for (final String tagName : input.getAddTags()) {
                    task.addTagName(tagName);
                    tagNames.add(tagName);
                }
                s.save(task, tx);
                if (target != null) {
                    Project holder = holders.get(target.getId());
                    if (holder == null) {
                        holder = s.load(Project.class, target.getId(), tx);
                        holders.put(target.getId(), holder);
                    }
                    task.setParent(holder);
                    holder.addTask(task);
                }
                created.add(task);
            }
            for (final Project holder : holders.values()) {
                s.update(holder, tx);
            }
            final Map<String, Tag> fresh = new HashMap<>();
            saveMissingTags(s, tx, tagNames, fresh);
            final Map<String, Tag> tags = tagsByName(s, tx, fresh);
            for (final Task task : created) {
                hydrateTask(s, tx, task, tags);
            }
            return created;
        });
    }

    /**
     * Changes a task: any subset of its fields, its project, its tags — see
     * {@link #updateTasks(List)}.
     *
     * @param id      the task
     * @param changes what to change — see {@link TaskInput}
     * @return the updated task
     * @throws AppException.Usage      when nothing is to change
     * @throws AppException.Validation when a value is out of range
     * @throws AppException.NotFound   when there is no such task, or the named project does not exist
     * @throws AppException.IndexGap   when the status index does not reach one of the records — nothing is
     *                                 changed then; `recipe` says what to do
     */
    public Task updateTask(final long id, final TaskInput changes) {
        return updateTasks(List.of(new TaskChange(id, changes))).get(0);
    }

    /**
     * Changes tasks in one transaction — what {@code edit} does for several ids or for an array.
     * Nothing is written until every id is a task and every named project resolves; a change that
     * the storage refuses later rolls the whole transaction back, so none of the tasks changes.
     * A task named twice is changed twice, in the order given.
     *
     * @param changes the changes, in the order given
     * @return the changed tasks, each once, in the order of their first mention
     * @throws AppException.Usage      when a change changes nothing
     * @throws AppException.Validation when a value is out of range
     * @throws AppException.NotFound   when there is no such task, or a named project does not exist
     * @throws AppException.IndexGap   when the status index does not reach one of the records — nothing is
     *                                 changed then; `recipe` says what to do
     */
    public List<Task> updateTasks(final List<TaskChange> changes) {
        if (changes == null || changes.isEmpty()) {
            throw new AppException.Usage("nothing to change — give at least one field");
        }
        // the ids of one command line share one input: the refusal names no task then — an array,
        // where every item is its own change, hears which task it is
        final boolean oneInput = changes.size() == 1 || changes.stream().skip(1)
                .allMatch(change -> change.changes() == changes.get(0).changes());
        for (final TaskChange change : changes) {
            if (change.changes() == null || !change.changes().hasAnyChange()) {
                throw new AppException.Usage(oneInput
                        ? "nothing to change — give at least one field"
                        : "nothing to change for task #" + change.id() + " — give at least one field");
            }
            TaskInput.validateForChange(change.changes());
        }
        final List<Long> ids = new ArrayList<>(changes.size());
        for (final TaskChange change : changes) {
            ids.add(change.id());
        }
        return write((s, tx) -> {
            final Map<Long, Task> tasks = new LinkedHashMap<>();
            for (final Task task : loadTasks(s, tx, ids)) {
                tasks.put(task.getId(), task);
            }

            // resolve first — nothing is written until every reference is known
            final List<Project> targets = new ArrayList<>(changes.size());
            for (final TaskChange change : changes) {
                targets.add(change.changes().isProjectSet() && change.changes().getProject() != null
                        ? resolveProject(s, tx, change.changes().getProject())
                        : null);
            }
            final LocalDateTime now = LocalDateTime.now();
            final Map<String, Tag> fresh = new HashMap<>();
            for (int i = 0; i < changes.size(); i++) {
                changeTask(s, tx, tasks.get(changes.get(i).id()), changes.get(i).changes(), targets.get(i), now,
                        fresh);
            }
            final Map<String, Tag> tags = tagsByName(s, tx, fresh);
            final List<Task> result = new ArrayList<>(tasks.size());
            for (final Task task : tasks.values()) {
                result.add(hydrateTask(s, tx, task, tags));
            }
            return result;
        }, ids);
    }

    /**
     * Applies one change to a loaded task inside its transaction: the fields, the tags, the move
     * to another project.
     *
     * @param task   the task, loaded in this transaction
     * @param target the project the change names, resolved in this transaction — {@code null} to
     *               detach, or when the change does not touch the project
     * @param now    the time of the change
     * @param fresh  the tags this transaction saved, by name — see {@link #saveMissingTags}
     */
    private static void changeTask(final IXdFileStorage s, final IXdStorageTransaction tx, final Task task,
                                   final TaskInput changes, final Project target, final LocalDateTime now,
                                   final Map<String, Tag> fresh) throws XdStorageException {
        boolean moving = false;
        if (changes.isProjectSet()) {
            final Long currentId = task.getParent() == null ? null : task.getParent().getId();
            moving = !Objects.equals(currentId, target == null ? null : target.getId());
        }
        final List<String> names = new ArrayList<>(task.getTagNames());
        for (final String tagName : changes.getAddTags()) {
            if (!names.contains(tagName)) {
                names.add(tagName);
            }
        }
        names.removeAll(changes.getRemoveTags());

        if (changes.getTitle() != null) {
            task.setTitle(changes.getTitle().trim());
        }
        applyFields(task, changes, false);
        task.setTagNames(names);
        task.setUpdatedAt(now);

        if (moving) {
            // the engine's move: the child, the new parent, then the old one
            final Long previousId = task.getParent() == null ? null : task.getParent().getId();
            task.setParent(target);
            s.update(task, tx);
            if (target != null) {
                target.addTask(task);
                s.update(target, tx);
            }
            if (previousId != null) {
                final Project previous = s.load(Project.class, previousId, tx);
                previous.removeTask(task);
                s.update(previous, tx);
            }
        } else {
            s.update(task, tx);
        }
        // by what the task ends up carrying, not by what was added: a name added and
        // removed in one edit leaves no tag behind
        saveMissingTags(s, tx, names, fresh);
    }

    /**
     * Moves tasks to a status in one transaction (what {@code done} uses).
     *
     * @param ids    the tasks
     * @param status the status
     * @return the updated tasks, in the order given
     * @throws AppException.NotFound when one of the ids is not a task — nothing is changed then
     * @throws AppException.IndexGap when the status index does not reach one of the records — nothing is
     *                               changed then; `recipe` says what to do
     */
    public List<Task> setTasksStatus(final Collection<Long> ids, final TaskStatus status) {
        if (status == null) {
            throw new AppException.Validation("a status is required");
        }
        return write((s, tx) -> {
            final List<Task> tasks = loadTasks(s, tx, ids);
            final LocalDateTime now = LocalDateTime.now();
            for (final Task task : tasks) {
                task.setStatus(status);
                task.setUpdatedAt(now);
                s.update(task, tx);
            }
            final Map<String, Tag> tags = tagsByName(s, tx, Map.of());
            for (final Task task : tasks) {
                hydrateTask(s, tx, task, tags);
            }
            return tasks;
        }, new ArrayList<>(ids));
    }

    /**
     * Deletes tasks in one transaction. Each task is detached from its tags and from its project
     * before it is deleted — the engine refuses to delete an object something still refers to.
     *
     * @param ids the tasks
     * @throws AppException.NotFound when one of the ids is not a task — nothing is deleted then
     * @throws AppException.IndexGap when the status index does not reach one of the records — nothing is
     *                               changed then; `recipe` says what to do
     */
    public void deleteTasks(final Collection<Long> ids) {
        write((s, tx) -> {
            final List<Task> tasks = loadTasks(s, tx, ids);
            for (final Task task : tasks) {
                detachTags(task);
            }
            updateEveryProject(s, tx, tasks, null);
            for (final Task task : tasks) {
                s.update(task, tx);
                s.delete(task, tx);
            }
            return null;
        }, new ArrayList<>(ids));
    }

    /**
     * The tasks matching a filter, in the given order.
     * <p>
     * A status filter goes through the {@code by_status} index, and the index's answer is compared
     * with the records before it is served: when the two disagree, the answer comes from the
     * records and a {@linkplain #warnings(Consumer) warning} says so — never a list that silently
     * leaves tasks out.
     *
     * @param filter     the filter; {@link TaskFilter#ALL} for every task
     * @param sort       the sort
     * @param descending whether to reverse the sort
     * @return the matching tasks, hydrated
     */
    public List<Task> tasks(final TaskFilter filter, final TaskSort sort, final boolean descending) {
        final TaskFilter criteria = filter == null ? TaskFilter.ALL : filter;
        final TaskSort order = sort == null ? TaskSort.DUE : sort;
        return read((s, tx) -> {
            final Collection<Task> candidates;
            if (criteria.hasStatuses()) {
                final List<Task> every = new ArrayList<>(s.load(Task.class, tx));
                candidates = agreeing(every, tasksByStatus(s, tx, criteria.statuses()), criteria.statuses(), true);
            } else {
                candidates = s.load(Task.class, tx);
            }
            final LocalDate today = LocalDate.now();
            final List<Task> result = new ArrayList<>();
            final Map<String, Tag> tags = tagsByName(s, tx, Map.of());
            for (final Task task : candidates) {
                hydrateTask(s, tx, task, tags);
                if (criteria.matches(task, today)) {
                    result.add(task);
                }
            }
            result.sort(order.comparator(descending));
            return result;
        });
    }

    /**
     * What a status filter answers: the index's own tasks when they are exactly the records with
     * these statuses, the records' own when they are not — with a warning then. The records are
     * the truth an index is built from; the index of a folder written before the engine's fix
     * still answers only part of them (docs/tasks/2.3.0/07, the old-folder caveat).
     *
     * @param every    every task record, loaded in this transaction
     * @param served   what the index answered
     * @param statuses the statuses asked for
     * @param mayWarn  whether a disagreement is warned about here — {@code false} when the caller
     *                  said it already
     * @return the tasks to answer with
     */
    private List<Task> agreeing(final List<Task> every, final Collection<Task> served,
                                final Collection<TaskStatus> statuses, final boolean mayWarn) {
        final List<Task> expected = new ArrayList<>();
        for (final Task task : every) {
            if (task.getStatus() != null && statuses.contains(task.getStatus())) {
                expected.add(task);
            }
        }
        final Set<Long> expectedIds = new LinkedHashSet<>();
        for (final Task task : expected) {
            expectedIds.add(task.getId());
        }
        final Set<Long> servedIds = new LinkedHashSet<>();
        for (final Task task : served) {
            servedIds.add(task.getId());
        }
        if (expectedIds.equals(servedIds)) {
            return new ArrayList<>(served);
        }
        if (mayWarn) {
            warned("the status index " + STATUS_INDEX + " and the records disagree on " + names(statuses)
                    + ": the index answers " + servedIds.size() + " where the records hold " + expected.size()
                    + " — this answer comes from the records. `inspect` names the gap, `recipe` lists the remedy.");
        }
        return expected;
    }

    private static String names(final Collection<TaskStatus> statuses) {
        final List<String> names = new ArrayList<>(statuses.size());
        for (final TaskStatus status : statuses) {
            names.add(status.name());
        }
        return String.join(", ", names);
    }

    // ---------------------------------------------------------------- the parity, the warnings

    /** Where a warning goes besides the log: set by whoever shows it to the user. */
    private volatile Consumer<String> warnings = warning -> {
    };

    /**
     * Where an answer that came from the records — because the status index disagreed with them —
     * says so, besides the log. A command that reads through the status index sets its own sink
     * first, so a warning never lands on an earlier answer.
     *
     * @param sink the sink, or {@code null} for the log alone
     */
    public void warnings(final Consumer<String> sink) {
        warnings = sink == null ? warning -> {
        } : sink;
    }

    /** Says it to the application — and to the log for the file alone: the error stream is said to once. */
    private void warned(final String message) {
        LOG.info(message);
        warnings.accept(message);
    }

    /**
     * Compares the records with what the status index, the project collections and the tag records
     * serve — see {@link Parity}. The check writes nothing: its transaction is rolled back
     * whatever it found.
     *
     * @return the report
     * @throws AppException.Storage when the records themselves cannot be read
     */
    Parity.Report parity() {
        final IXdFileStorage s = storage();
        IXdStorageTransaction tx = null;
        try {
            tx = s.beginTransaction();
            return Parity.check(s, tx);
        } catch (final XdStorageException | RuntimeException e) {
            throw translate(e, "the parity check failed");
        } finally {
            rollback(tx);
        }
    }

    /**
     * The task with this id.
     *
     * @throws AppException.NotFound when there is no such task
     */
    public Task task(final long id) {
        return read((s, tx) -> hydrateTask(s, tx, loadTask(s, tx, id), tagsByName(s, tx, Map.of())));
    }

    /**
     * The dashboard: the counts by status and the dated work. The status index has its say and the
     * records are counted next to it — a disagreement is warned about, and the records answer
     * (see {@link #tasks}).
     */
    public Dashboard dashboard() {
        return read((s, tx) -> {
            final LocalDate today = LocalDate.now();
            final List<Task> every = new ArrayList<>(s.load(Task.class, tx));

            final Map<TaskStatus, Long> counts = new EnumMap<>(TaskStatus.class);
            final List<String> gaps = new ArrayList<>();
            for (final TaskStatus status : TaskStatus.values()) {
                long found = 0;
                for (final Task task : every) {
                    if (task.getStatus() == status) {
                        found++;
                    }
                }
                counts.put(status, found);
                final long indexed = countByStatus(s, tx, status);
                if (indexed != found) {
                    gaps.add(status + " " + indexed + " of " + found);
                }
            }
            if (!gaps.isEmpty()) {
                warned("the status index " + STATUS_INDEX + " and the records disagree on the counts: "
                        + String.join(", ", gaps) + " — this answer comes from the records. `inspect` names the"
                        + " gap, `recipe` lists the remedy.");
            }

            final List<Task> overdue = new ArrayList<>();
            final List<Task> dueToday = new ArrayList<>();
            final List<Task> upcoming = new ArrayList<>();
            final Map<String, Tag> tags = tagsByName(s, tx, Map.of());
            for (final Task task : agreeing(every, tasksByStatus(s, tx, TaskStatus.active()),
                    TaskStatus.active(), gaps.isEmpty())) {
                hydrateTask(s, tx, task, tags);
                final LocalDate due = task.getDueDate();
                if (due == null) {
                    continue;
                }
                if (due.isBefore(today)) {
                    overdue.add(task);
                } else if (due.isEqual(today)) {
                    dueToday.add(task);
                } else if (due.isBefore(today.plusDays(7))) {
                    upcoming.add(task);
                }
            }
            final Comparator<Task> order = TaskSort.DUE.comparator(false);
            overdue.sort(order);
            dueToday.sort(order);
            upcoming.sort(order);
            return new Dashboard(today, counts.get(TaskStatus.DRAFT), counts.get(TaskStatus.OPEN),
                    counts.get(TaskStatus.WIP), counts.get(TaskStatus.DONE), overdue, dueToday, upcoming);
        });
    }

    // ---------------------------------------------------------------- tags

    /**
     * Creates a tag.
     *
     * @param name  the name; unique (compared exactly)
     * @param color the display color, {@code #RRGGBB}; {@code null} or blank for none
     * @return the created tag
     * @throws AppException.Validation when the name is blank or the color is not {@code #RRGGBB}
     * @throws AppException.Conflict   when a tag has this name already
     */
    public Tag createTag(final String name, final String color) {
        final String tagName = requireName(name, "a tag needs a name");
        final String tagColor = requireColor(color);
        return write((s, tx) -> {
            ensureNoTag(s, tx, tagName, null);
            final Tag tag = new Tag(tagName);
            tag.setColor(tagColor);
            s.save(tag, tx);
            return tag;
        });
    }

    /**
     * Renames a tag and/or changes its color. The tasks keep the tag under its new name.
     *
     * @param id    the tag
     * @param name  the new name, or {@code null} to keep it
     * @param color the new color ({@code null} keeps it, blank clears it)
     * @return the updated tag
     * @throws AppException.NotFound  when there is no such tag
     * @throws AppException.Conflict  when another tag has the new name
     */
    public Tag updateTag(final long id, final String name, final String color) {
        final String tagName = name == null ? null : requireName(name, "a tag needs a name");
        final String tagColor = color == null ? null : requireColor(color);
        return write((s, tx) -> {
            final Tag tag = loadTag(s, tx, id);
            if (tagName != null && !tagName.equals(tag.getName())) {
                final Tag existing = tagByName(s, tx, tagName);
                if (existing != null && !Objects.equals(existing.getId(), tag.getId())) {
                    // not only the rule: the way to do what was probably meant
                    throw new AppException.Conflict("a tag named '" + tagName + "' exists already (#"
                            + existing.getId() + ") — to move the tasks onto it: `tag rename " + tag.getName()
                            + " " + tagName + " --merge`");
                }
                renameOnTasks(s, tx, tag.getName(), tagName);
                tag.setName(tagName);
            }
            if (tagColor != null) {
                tag.setColor(blankToNull(tagColor));
            }
            s.update(tag, tx);
            return tag;
        });
    }

    /**
     * Merges a tag into another one: every task carrying the first carries the second instead —
     * once, whether it carried it already or not — and the first tag is deleted. One transaction,
     * so the tasks never lose the tag between the two.
     *
     * @param id         the tag that goes
     * @param targetName the name of the tag that stays
     * @return the tag that stays
     * @throws AppException.NotFound when there is no such tag to merge into — itself is not another one
     */
    public Tag mergeTag(final long id, final String targetName) {
        final String name = requireName(targetName, "a tag needs a name");
        return write((s, tx) -> {
            final Tag from = loadTag(s, tx, id);
            final Tag into = tagByName(s, tx, name);
            if (into == null || Objects.equals(into.getId(), from.getId())) {
                throw new AppException.NotFound("no tag named '" + name + "' to merge into — `tag rename OLD NEW`"
                        + " without --merge renames");
            }
            for (final Task task : s.load(Task.class, tx)) {
                if (!task.getTagNames().contains(from.getName())) {
                    continue;
                }
                final List<String> names = new ArrayList<>(task.getTagNames());
                names.replaceAll(carried -> carried.equals(from.getName()) ? into.getName() : carried);
                task.setTagNames(new ArrayList<>(new LinkedHashSet<>(names)));
                s.update(task, tx);
            }
            s.delete(from, tx);
            return into;
        });
    }

    /**
     * Deletes a tag after taking its name off every task that carries it — in one transaction.
     *
     * @param id the tag
     * @throws AppException.NotFound when there is no such tag
     */
    public void deleteTag(final long id) {
        write((s, tx) -> {
            final Tag tag = loadTag(s, tx, id);
            for (final Task task : s.load(Task.class, tx)) {
                if (task.getTagNames().contains(tag.getName())) {
                    task.removeTagName(tag.getName());
                    s.update(task, tx);
                }
            }
            s.delete(tag, tx);
            return null;
        });
    }

    /**
     * The tag with exactly this name.
     *
     * @param name the name, compared as it is spelled
     * @return the tag
     * @throws AppException.NotFound when no tag has the name
     */
    public Tag tag(final String name) {
        return read((s, tx) -> {
            final Tag tag = tagByName(s, tx, name);
            if (tag == null) {
                throw new AppException.NotFound("no tag '" + name + "' — `tag list` shows them");
            }
            return tag;
        });
    }

    /** Every tag, by name. */
    public List<Tag> tags() {
        return read((s, tx) -> {
            final List<Tag> result = new ArrayList<>(s.load(Tag.class, tx));
            result.sort(Comparator.comparing(Tag::getName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(Tag::getId, Comparator.nullsLast(Comparator.naturalOrder())));
            return result;
        });
    }

    /** For every tag: how many tasks carry it (tags carried by nobody included, with 0). */
    public Map<Long, Long> tagUsage() {
        return read((s, tx) -> {
            final Map<Long, Long> usage = new TreeMap<>();
            final Map<String, Long> ids = new HashMap<>();
            for (final Tag tag : s.load(Tag.class, tx)) {
                usage.put(tag.getId(), 0L);
                ids.put(tag.getName(), tag.getId());
            }
            for (final Task task : s.load(Task.class, tx)) {
                for (final String name : task.getTagNames()) {
                    final Long tagId = ids.get(name);
                    if (tagId != null) {
                        usage.merge(tagId, 1L, Long::sum);
                    }
                }
            }
            return usage;
        });
    }

    // ---------------------------------------------------------------- lookups

    /** The tasks the status index answers for these statuses — one {@code EQUALS}, or one {@code IN}. */
    static Collection<Task> tasksByStatus(final IXdFileStorage s, final IXdStorageTransaction tx,
                                          final Collection<TaskStatus> statuses) throws XdStorageException {
        if (statuses.isEmpty()) {
            return s.load(Task.class, tx);
        }
        final XdStoragePrimaryCriterion criterion = statuses.size() == 1
                ? new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, statuses.iterator().next())
                : new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.IN, new ArrayList<>(statuses));
        return s.load(Task.class, STATUS_INDEX, new XdStorageSearchQuery(criterion, null), tx);
    }

    /** What the status index counts for one status. */
    static long countByStatus(final IXdFileStorage s, final IXdStorageTransaction tx,
                              final TaskStatus status) throws XdStorageException {
        return s.count(Task.class, STATUS_INDEX,
                new XdStorageSearchQuery(new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, status),
                        null), tx);
    }

    /** A project by id (digits) or by exact name; refuses when there is none. */
    private static Project resolveProject(final IXdFileStorage s, final IXdStorageTransaction tx,
                                           final String reference) throws XdStorageException {
        final String value = reference.trim();
        final Project project = NUMERIC.matcher(value).matches()
                ? s.load(Project.class, Long.valueOf(value), tx)
                : projectByName(s, tx, value);
        if (project == null) {
            throw new AppException.NotFound("no project '" + value + "' — `project list` shows them,"
                    + " `project add <name>` creates one");
        }
        return project;
    }

    // by name, a scan: the classes carry no search index — see taskmgr.model.Tag
    private static Project projectByName(final IXdFileStorage s, final IXdStorageTransaction tx,
                                          final String name) throws XdStorageException {
        for (final Project project : s.load(Project.class, tx)) {
            if (name.equals(project.getName())) {
                return project;
            }
        }
        return null;
    }

    private static Tag tagByName(final IXdFileStorage s, final IXdStorageTransaction tx,
                                 final String name) throws XdStorageException {
        for (final Tag tag : s.load(Tag.class, tx)) {
            if (name.equals(tag.getName())) {
                return tag;
            }
        }
        return null;
    }

    /**
     * Saves the tags that do not exist yet, in the transaction that writes the tasks carrying
     * them.
     *
     * @param names the tag names those tasks carry
     * @param fresh the tags this transaction saved, by name — filled in here, and where
     *              {@link #tagsByName} starts from: nothing relies on what a load of the class
     *              answers for a tag saved in the same transaction
     */
    private static void saveMissingTags(final IXdFileStorage s, final IXdStorageTransaction tx,
                                        final Collection<String> names, final Map<String, Tag> fresh)
            throws XdStorageException {
        for (final String name : names) {
            if (!fresh.containsKey(name) && tagByName(s, tx, name) == null) {
                final Tag tag = new Tag(name);
                s.save(tag, tx);
                fresh.put(name, tag);
            }
        }
    }

    /** A renamed tag keeps its tasks: every task carrying the old name now carries the new one. */
    private static void renameOnTasks(final IXdFileStorage s, final IXdStorageTransaction tx,
                                      final String from, final String to) throws XdStorageException {
        for (final Task task : s.load(Task.class, tx)) {
            if (!task.getTagNames().contains(from)) {
                continue;
            }
            final List<String> names = new ArrayList<>(task.getTagNames());
            names.replaceAll(name -> name.equals(from) ? to : name);
            task.setTagNames(names);
            s.update(task, tx);
        }
    }

    private static void ensureNoTag(final IXdFileStorage s, final IXdStorageTransaction tx,
                                    final String name, final Long ownId) throws XdStorageException {
        final Tag existing = tagByName(s, tx, name);
        if (existing != null && !Objects.equals(existing.getId(), ownId)) {
            throw new AppException.Conflict("a tag named '" + name + "' exists already (#" + existing.getId() + ")");
        }
    }

    private static Project loadProject(final IXdFileStorage s, final IXdStorageTransaction tx,
                                       final long id) throws XdStorageException {
        final Project project = s.load(Project.class, id, tx);
        if (project == null) {
            throw new AppException.NotFound("no project #" + id);
        }
        return project;
    }

    private static Tag loadTag(final IXdFileStorage s, final IXdStorageTransaction tx,
                               final long id) throws XdStorageException {
        final Tag tag = s.load(Tag.class, id, tx);
        if (tag == null) {
            throw new AppException.NotFound("no tag #" + id);
        }
        return tag;
    }

    private static Task loadTask(final IXdFileStorage s, final IXdStorageTransaction tx,
                                 final long id) throws XdStorageException {
        final Task task = s.load(Task.class, id, tx);
        if (task == null) {
            throw new AppException.NotFound("no task #" + id);
        }
        return task;
    }

    /** Loads every task — or refuses naming the first missing id, before anything is written. */
    private static List<Task> loadTasks(final IXdFileStorage s, final IXdStorageTransaction tx,
                                        final Collection<Long> ids) throws XdStorageException {
        if (ids == null || ids.isEmpty()) {
            throw new AppException.Usage("no task id given");
        }
        final List<Task> tasks = new ArrayList<>();
        for (final Long id : new LinkedHashSet<>(ids)) {
            tasks.add(loadTask(s, tx, id));
        }
        return tasks;
    }

    // ---------------------------------------------------------------- mapping

    /** Copies the set fields of the input onto the task; a new task gets the defaults. */
    private static void applyFields(final Task task, final TaskInput input, final boolean creating) {
        if (input.getDescription() != null) {
            task.setDescription(blankToNull(input.getDescription()));
        }
        if (input.getStatus() != null) {
            task.setStatus(input.getStatus());
        } else if (creating) {
            task.setStatus(TaskStatus.OPEN);
        }
        if (input.getPriority() != null) {
            task.setPriority(input.getPriority());
        } else if (creating) {
            task.setPriority(Task.DEFAULT_PRIORITY);
        }
        if (input.isDueDateSet()) {
            task.setDueDate(input.getDueDate());
        }
    }

    /**
     * Every tag a name could stand for: those this transaction saved, then those of the storage.
     *
     * @param fresh the tags this transaction saved, by name
     */
    private static Map<String, Tag> tagsByName(final IXdFileStorage s, final IXdStorageTransaction tx,
                                                final Map<String, Tag> fresh) throws XdStorageException {
        final Map<String, Tag> byName = new HashMap<>(fresh);
        for (final Tag tag : s.load(Tag.class, tx)) {
            byName.putIfAbsent(tag.getName(), tag);
        }
        return byName;
    }

    /**
     * An object the storage loaded carries only ids in its references: fill them in place — the
     * project, and the tags behind the names. A name without a record, which no write of this
     * application leaves behind, still answers a tag of that name, without an id.
     */
    private static Task hydrateTask(final IXdFileStorage s, final IXdStorageTransaction tx, final Task task,
                                    final Map<String, Tag> tags) throws XdStorageException {
        final Project parent = task.getParent();
        if (parent != null && parent.getId() != null) {
            s.load(parent, tx);
        }
        if (!task.getTagNames().isEmpty() && task.getTags().isEmpty()) {
            final List<Tag> resolved = new ArrayList<>();
            for (final String name : task.getTagNames()) {
                resolved.add(tags.getOrDefault(name, new Tag(name)));
            }
            task.carryTags(resolved);
        }
        return task;
    }

    private static Project hydrateProject(final IXdFileStorage s, final IXdStorageTransaction tx,
                                          final Project project, final Map<String, Tag> tags)
            throws XdStorageException {
        final List<Task> tasks = project.getTasks();
        if (!tasks.isEmpty()) {
            s.load(tasks, tx);
            for (final Task task : tasks) {
                hydrateTask(s, tx, task, tags);
            }
        }
        return project;
    }

    /**
     * Updates every project but {@code except}, with the tasks gone from its collection.
     * <p>
     * The engine keeps a foreign-key pair between a task and every project that ever held it —
     * a move or a detach does not dissolve the old pair — and it refuses to delete a task while
     * one of its projects gets no update in the same transaction ("Not all foreign keys are
     * deleted"). The application does not record where a task has been, so every project is
     * updated; at the scale of a personal task list that costs less than a history would.
     *
     * @param leaving the tasks about to be deleted
     * @param except  the id of a project that is deleted itself in this transaction, or
     *                {@code null} for none
     */
    private static void updateEveryProject(final IXdFileStorage s, final IXdStorageTransaction tx,
                                           final Collection<Task> leaving, final Long except) throws XdStorageException {
        final List<Project> holders = new ArrayList<>(s.load(Project.class, tx));
        for (final Project holder : holders) {
            for (final Task task : leaving) {
                holder.removeTask(task);
            }
        }
        for (final Project holder : holders) {
            if (!Objects.equals(holder.getId(), except)) {
                s.update(holder, tx);
            }
        }
    }

    private static void detachTags(final Task task) {
        task.setTagNames(null);
        task.carryTags(null);
    }

    private static String requireName(final String name, final String message) {
        if (name == null || name.isBlank()) {
            throw new AppException.Validation(message);
        }
        return name.trim();
    }

    private static String requireColor(final String color) {
        final String value = blankToNull(color);
        if (value != null && !COLOR.matcher(value).matches()) {
            throw new AppException.Validation("color '" + color + "' — expected #RRGGBB, like #FF0000");
        }
        return value;
    }

    private static String blankToNull(final String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
