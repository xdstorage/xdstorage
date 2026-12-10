package taskmgr.cli;

import org.slf4j.LoggerFactory;
import taskmgr.core.AppException;
import taskmgr.core.Dashboard;
import taskmgr.core.Inspector;
import taskmgr.core.TaskChange;
import taskmgr.core.TaskFilter;
import taskmgr.core.TaskInput;
import taskmgr.core.TaskManager;
import taskmgr.core.TaskSort;
import taskmgr.gui.DatabasePicker;
import taskmgr.gui.Databases;
import taskmgr.gui.Gui;
import taskmgr.json.Json;
import taskmgr.json.JsonCodec;
import taskmgr.json.JsonFormatException;
import taskmgr.model.Project;
import taskmgr.model.Tag;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;
import taskmgr.query.TaskQuery;

import java.awt.GraphicsEnvironment;
import java.io.Closeable;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * One session of commands: a single invocation, or a whole shell. Every line goes through the
 * same parser and the same executors; the storage opens at the first command that needs it and
 * stays open until the session ends.
 * <p>
 * The output contract: with {@code --json}, stdout carries exactly one document per command — the
 * success envelope, or the failure envelope with a non-zero exit status (and one line on stderr
 * for the eye). Without it, stdout carries the text and stderr the errors. An error never prints
 * a stack trace to the user; the log keeps it.
 */
public final class Cli implements Closeable {

    // no logger in a field: a logger starts the logging, and the logging opens the log file under
    // the application's home — a command that never touches the storage (the help, the version,
    // the schema) must leave no folder there. The one logger this class needs is taken where it
    // is used, on a failure
    private static final Pattern WHOLE = Pattern.compile("[0-9]+");
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private final Reader stdin;
    private final PrintWriter out;
    private final PrintWriter err;
    private final boolean terminal;
    /** The options of the {@code shell} command itself; {@code null} for a single command. */
    private final Globals session;
    private TaskManager manager;

    /**
     * A session of one command.
     *
     * @param stdin    the standard input — what {@code --input -} and {@code shell} read
     * @param out      the standard output
     * @param err      the standard error
     * @param terminal whether the input is a terminal (a shell then prompts)
     */
    public Cli(final Reader stdin, final PrintWriter out, final PrintWriter err, final boolean terminal) {
        this(stdin, out, err, terminal, null);
    }

    private Cli(final Reader stdin, final PrintWriter out, final PrintWriter err, final boolean terminal,
                final Globals session) {
        this.stdin = stdin;
        this.out = out;
        this.err = err;
        this.terminal = terminal;
        this.session = session;
    }

    /**
     * Runs one command line.
     *
     * @param argv the arguments after the program name
     * @return the exit status: 0, or the code of the error
     */
    public int execute(final String[] argv) {
        // known before the line is parsed: a wrong line is answered in the format it asked for
        final List<String> words = Arrays.asList(argv);
        final boolean json = session != null && session.json() || words.contains("--json");
        final boolean pretty = session != null && session.pretty() || words.contains("--pretty");
        final String word = CommandLine.commandWord(argv);
        try {
            final CommandLine.Parsed parsed = CommandLine.parse(argv);
            final Globals asked = parsed.globals();
            if (session != null && asked.data() != null) {
                throw new AppException.Usage("the data folder is fixed for the whole shell — it was given as "
                        + session.data() + " on the `shell` command");
            }
            final Globals globals = session == null ? asked : session.with(asked);
            if (parsed.help()) {
                return help(parsed.topic(), globals);
            }
            if (parsed.version()) {
                return version(globals);
            }
            return run(parsed.command(), parsed.options(), globals);
        } catch (final AppException e) {
            report(e, word, json, pretty);
            return e.exitCode();
        } catch (final JsonFormatException e) {
            final AppException.Usage usage = new AppException.Usage("invalid JSON: " + e.getMessage());
            report(usage, word, json, pretty);
            return usage.exitCode();
        } catch (final RuntimeException e) {
            // nothing above should let one through — this is the net, and the log has the trace
            LoggerFactory.getLogger(Cli.class).error("a command failed unexpectedly: {}",
                    argv.length == 0 ? "<none>" : String.join(" ", argv), e);
            final AppException.Storage failure = new AppException.Storage("internal error — " + e, e);
            report(failure, word, json, pretty);
            return failure.exitCode();
        }
    }

    private void report(final AppException error, final String word, final boolean json, final boolean pretty) {
        if (json) {
            out.println(Json.write(JsonCodec.failure(word, error), pretty));
        }
        err.println("task-manager: " + error.getMessage());
        if (!json && error.code() == AppException.Code.USAGE) {
            err.println("  `task-manager help` explains the commands.");
        }
    }

    /** Closes the storage if the session opened it. */
    @Override
    public void close() {
        if (manager != null) {
            manager.close();
            manager = null;
        }
    }

    // ---------------------------------------------------------------- the commands

    private int run(final Command command, final Options options, final Globals globals) {
        return switch (command) {
            case HELP -> help(options.operands().isEmpty() ? null : String.join(" ", options.operands()), globals);
            case VERSION -> version(globals);
            case SCHEMA -> schema(globals);
            case INSPECT -> inspect(globals);
            case RECIPE -> recipe(globals);
            case SHELL -> shell(globals);
            case GUI -> gui(globals);
            case ADD -> add(options, globals);
            case EDIT -> edit(options, globals);
            case LIST -> list(options, globals);
            case SHOW -> show(options, globals);
            case DONE -> done(options, globals);
            case REOPEN -> reopen(options, globals);
            case RM -> rm(options, globals);
            case PROJECT_ADD -> projectAdd(options, globals);
            case PROJECT_LIST -> projectList(globals);
            case PROJECT_RENAME -> projectRename(options, globals);
            case PROJECT_RM -> projectRm(options, globals);
            case TAG_ADD -> tagAdd(options, globals);
            case TAG_LIST -> tagList(globals);
            case TAG_RENAME -> tagRename(options, globals);
            case TAG_RM -> tagRm(options, globals);
            case DASHBOARD -> dashboard(globals);
        };
    }

    private int help(final String topic, final Globals globals) {
        final String text = Help.about(topic);
        if (globals.json()) {
            envelope(Command.HELP, JsonCodec.object("topic", topic, "text", text), globals);
        } else {
            out.print(text);
        }
        return 0;
    }

    private int version(final Globals globals) {
        final EngineVersion.Engine engine = EngineVersion.current();
        if (globals.json()) {
            envelope(Command.VERSION, JsonCodec.object("name", "task-manager", "version", Version.current(),
                    "java", Runtime.version().feature(), "engine", engine.json()), globals);
        } else {
            out.println(Version.line());
            for (final String line : EngineVersion.lines(engine)) {
                out.println(line);
            }
        }
        return 0;
    }

    private int schema(final Globals globals) {
        if (globals.json()) {
            envelope(Command.SCHEMA, Schema.contract(), globals);
        } else {
            out.println(Json.write(Schema.contract(), true));
        }
        return 0;
    }

    private int inspect(final Globals globals) {
        final Map<String, Object> inspection = Inspector.inspect(folder(globals), manager);
        emit(Command.INSPECT, inspection, globals, out -> TextOutput.inspection(out, inspection));
        return 0;
    }

    private int recipe(final Globals globals) {
        final List<String> steps = Inspector.recipe(folder(globals), manager);
        emit(Command.RECIPE, steps, globals, out -> TextOutput.recipe(out, steps));
        return 0;
    }

    private int shell(final Globals globals) {
        try (Cli inner = new Cli(stdin, out, err, terminal, globals)) {
            return new Shell(inner, stdin, out, err, globals.json()).run(terminal);
        }
    }

    private int gui(final Globals globals) {
        if (GraphicsEnvironment.isHeadless()) {
            throw new AppException.Usage("no display — `gui` needs a screen; every other command works without one");
        }
        // An explicit --data/environment folder opens directly — the scripts and the agents
        // never see the picker. The default-resolution path asks first.
        final boolean explicit = globals.data() != null;
        final Path folder = explicit
                ? folder(globals)
                : DatabasePicker.pick(Databases.home(), taskmgr.core.TaskManager.defaultFolder());
        if (folder == null) {
            return 0; // cancelled at the picker — nothing to open
        }
        Databases.remember(Databases.home(), folder);
        return Gui.launch(folder);
    }

    private int add(final Options options, final Globals globals) {
        final TaskInputs values = new TaskInputs(LocalDate.now());
        final TaskInput fromOptions = values.fromOptions(options);
        final String input = options.value("input");
        if (options.operands().isEmpty() && input == null) {
            throw new AppException.Usage("`add` takes TITLE — got 0. For example: " + Command.ADD.examples()[0]);
        }
        if (!options.operands().isEmpty()) {
            fromOptions.setTitle(options.operands().get(0));
        }
        final List<TaskInput> inputs = new ArrayList<>();
        if (input == null) {
            inputs.add(fromOptions);
        } else {
            for (final TaskInput fromJson : JsonCodec.inputs(parseInput(input), true, values.today())) {
                inputs.add(TaskInputs.completed(fromJson, fromOptions));
            }
        }
        final List<Task> created = manager(globals).createTasks(inputs);
        emit(Command.ADD, JsonCodec.object("created", JsonCodec.tasks(created)), globals, out -> {
            for (final Task task : created) {
                out.println("Created task " + TextOutput.taskLine(task));
            }
        });
        return 0;
    }

    /**
     * {@code edit}: one task or many. The ids on the command line take the same fields; an array
     * on {@code --input} names a change per task. Either way it is one transaction.
     */
    private int edit(final Options options, final Globals globals) {
        final TaskInputs values = new TaskInputs(LocalDate.now());
        final TaskInput fromOptions = values.fromOptions(options);
        final String input = options.value("input");
        final List<String> ids = options.operands();
        final List<TaskChange> changes = new ArrayList<>();
        // several tasks answer {"updated": [...]}; one id without an array answers the task itself
        boolean several = false;
        if (input == null) {
            for (final Long id : TaskInputs.ids(options)) {
                changes.add(new TaskChange(id, fromOptions));
            }
            several = ids.size() > 1;
        } else {
            final Object parsed = parseInput(input);
            if (parsed instanceof List) {
                if (!ids.isEmpty()) {
                    throw new AppException.Usage("an edit array names its tasks by `id` in every item — no id on"
                            + " the command line");
                }
                for (final TaskChange change : JsonCodec.changes(parsed, values.today())) {
                    changes.add(new TaskChange(change.id(), TaskInputs.completed(change.changes(), fromOptions)));
                }
                several = true;
            } else {
                if (ids.isEmpty()) {
                    throw new AppException.Usage("the JSON object says what to change — the command line names the"
                            + " task: edit ID --input … (an array names every task itself)");
                }
                // the JSON names what to change; every id on the command line takes it
                final TaskInput fields = TaskInputs.completed(
                        JsonCodec.inputs(parsed, false, values.today()).get(0), fromOptions);
                for (final Long id : TaskInputs.ids(options)) {
                    changes.add(new TaskChange(id, fields));
                }
                several = ids.size() > 1;
            }
        }
        final List<Task> tasks = manager(globals).updateTasks(changes);
        if (!several) {
            final Task task = tasks.get(0);
            emit(Command.EDIT, JsonCodec.task(task), globals,
                    out -> out.println("Updated task " + TextOutput.taskLine(task)));
            return 0;
        }
        emit(Command.EDIT, JsonCodec.object("updated", JsonCodec.tasks(tasks)), globals, out -> {
            for (final Task task : tasks) {
                out.println("Updated task " + TextOutput.taskLine(task));
            }
        });
        return 0;
    }

    private int list(final Options options, final Globals globals) {
        final TaskInputs values = new TaskInputs(LocalDate.now());
        final TaskSort sort = options.value("sort") == null ? TaskSort.DUE : TaskInputs.sort(options.value("sort"));
        final int limit = options.value("limit") == null ? Integer.MAX_VALUE : TaskInputs.limit(options.value("limit"));
        final TaskManager manager = manager(globals);
        final List<String> warnings = hear(manager);
        final Long project = options.isSet("no-project") ? Long.valueOf(TaskFilter.UNASSIGNED)
                : options.value("project") == null ? null : projectRef(manager, options.value("project")).getId();
        final Long tag = options.value("tag") == null ? null : manager.tag(options.value("tag")).getId();
        // a query that parses owns the words: the storage filter runs without the text,
        // the grammar narrows the sorted answer (the same language as the GUI search bar)
        final TaskQuery query = options.value("query") == null ? null : query(options.value("query"));
        final List<Task> found = manager.tasks(
                values.filter(options, project, tag, query == null ? options.value("query") : null),
                sort, options.isSet("desc"));
        final List<Task> filtered = query == null ? found : query.filter(found);
        final List<Task> tasks = filtered.size() > limit ? List.copyOf(filtered.subList(0, limit)) : filtered;
        // a page says how much of the whole it is — in the text, and in the envelope next to the data
        final Map<String, Object> page = JsonCodec.object("page", JsonCodec.object(
                "total", (long) filtered.size(), "shown", (long) tasks.size(),
                "limit", options.value("limit") == null ? null : Integer.valueOf(limit)));
        emit(Command.LIST, JsonCodec.tasks(tasks), beside(page, warnings), globals,
                out -> TextOutput.taskList(out, tasks, filtered.size()));
        say(warnings);
        return 0;
    }

    /** The search query for {@code list --query}; a token the grammar does not know is a usage error. */
    private static TaskQuery query(final String text) {
        try {
            return TaskQuery.parse(text);
        } catch (final IllegalArgumentException e) {
            throw new AppException.Usage("--query: " + e.getMessage());
        }
    }

    private int show(final Options options, final Globals globals) {
        final TaskManager manager = manager(globals);
        final List<Task> tasks = new ArrayList<>();
        for (final Long id : TaskInputs.ids(options)) {
            tasks.add(manager.task(id));
        }
        final LocalDate today = LocalDate.now();
        emit(Command.SHOW, JsonCodec.tasks(tasks), globals, out -> {
            for (int i = 0; i < tasks.size(); i++) {
                if (i > 0) {
                    out.println();
                }
                TextOutput.taskDetails(out, tasks.get(i), today);
            }
        });
        return 0;
    }

    private int done(final Options options, final Globals globals) {
        final List<Task> tasks = manager(globals).setTasksStatus(TaskInputs.ids(options), TaskStatus.DONE);
        emit(Command.DONE, JsonCodec.object("updated", JsonCodec.tasks(tasks)), globals, out -> {
            for (final Task task : tasks) {
                out.println("Done " + TextOutput.taskLine(task));
            }
        });
        return 0;
    }

    private int reopen(final Options options, final Globals globals) {
        final List<Task> tasks = manager(globals).setTasksStatus(TaskInputs.ids(options), TaskStatus.OPEN);
        emit(Command.REOPEN, JsonCodec.object("updated", JsonCodec.tasks(tasks)), globals, out -> {
            for (final Task task : tasks) {
                out.println("Reopened task " + TextOutput.taskLine(task));
            }
        });
        return 0;
    }

    private int rm(final Options options, final Globals globals) {
        final List<Long> ids = TaskInputs.ids(options);
        manager(globals).deleteTasks(ids);
        emit(Command.RM, JsonCodec.object("deleted", ids), globals, out -> {
            for (final Long id : ids) {
                out.println("Deleted task #" + id);
            }
        });
        return 0;
    }

    private int projectAdd(final Options options, final Globals globals) {
        final Project project = manager(globals).createProject(options.operands().get(0), options.value("description"));
        emit(Command.PROJECT_ADD, JsonCodec.project(project), globals,
                out -> out.println("Created project " + TextOutput.projectLine(project)));
        return 0;
    }

    private int projectList(final Globals globals) {
        final List<Project> projects = manager(globals).projects();
        emit(Command.PROJECT_LIST, JsonCodec.projects(projects), globals, out -> TextOutput.projects(out, projects));
        return 0;
    }

    private int projectRename(final Options options, final Globals globals) {
        final Project project = projectRef(manager(globals), options.operands().get(0));
        final Project renamed = manager(globals).updateProject(project.getId(), options.operands().get(1),
                options.value("description"));
        emit(Command.PROJECT_RENAME, JsonCodec.project(renamed), globals, out -> out.println(
                "Renamed project to " + TextOutput.projectLine(renamed)));
        return 0;
    }

    private int projectRm(final Options options, final Globals globals) {
        final Project project = projectRef(manager(globals), options.operands().get(0));
        final List<Object> taskIds = new ArrayList<>();
        for (final Task task : project.getTasks()) {
            taskIds.add(task.getId());
        }
        manager(globals).deleteProject(project.getId(), options.isSet("delete-tasks"));
        emit(Command.PROJECT_RM, JsonCodec.object("deleted", project.getId(), "deletedTasks", taskIds), globals,
                out -> out.println("Deleted project " + TextOutput.projectLine(project)
                        + (taskIds.isEmpty() ? "" : " and " + taskIds.size() + " task(s)")));
        return 0;
    }

    private int tagAdd(final Options options, final Globals globals) {
        final Tag tag = manager(globals).createTag(options.operands().get(0), options.value("color"));
        emit(Command.TAG_ADD, JsonCodec.tag(tag, 0L), globals,
                out -> out.println("Created tag " + TextOutput.tagLine(tag)));
        return 0;
    }

    private int tagList(final Globals globals) {
        final TaskManager manager = manager(globals);
        final List<Tag> tags = manager.tags();
        final Map<Long, Long> usage = manager.tagUsage();
        emit(Command.TAG_LIST, JsonCodec.tags(tags, usage), globals, out -> TextOutput.tags(out, tags, usage));
        return 0;
    }

    private int tagRename(final Options options, final Globals globals) {
        final TaskManager manager = manager(globals);
        final Tag tag = manager.tag(options.operands().get(0));
        if (options.isSet("merge")) {
            final long moved = manager.tagUsage().getOrDefault(tag.getId(), 0L);
            final Tag into = manager.mergeTag(tag.getId(), options.operands().get(1));
            emit(Command.TAG_RENAME, JsonCodec.object("merged", tag.getId(), "into",
                    JsonCodec.tag(into, manager.tagUsage().getOrDefault(into.getId(), 0L)), "moved", moved), globals,
                    out -> out.println("Merged tag #" + tag.getId() + " \"" + tag.getName() + "\" into #" + into.getId()
                            + " \"" + into.getName() + "\" — moved " + moved + " task(s)"));
            return 0;
        }
        final Tag renamed = manager(globals).updateTag(tag.getId(), options.operands().get(1), options.value("color"));
        emit(Command.TAG_RENAME, JsonCodec.tag(renamed, manager(globals).tagUsage().getOrDefault(tag.getId(), 0L)),
                globals, out -> out.println(
                "Renamed tag to " + TextOutput.tagLine(renamed)));
        return 0;
    }

    private int tagRm(final Options options, final Globals globals) {
        final TaskManager manager = manager(globals);
        final Tag tag = manager.tag(options.operands().get(0));
        final long attachedTo = manager.tagUsage().getOrDefault(tag.getId(), 0L);
        manager.deleteTag(tag.getId());
        emit(Command.TAG_RM, JsonCodec.object("deleted", tag.getId(), "detachedFrom", attachedTo), globals,
                out -> out.println("Deleted tag " + TextOutput.tagLine(tag) + " — detached from " + attachedTo
                        + " task(s)"));
        return 0;
    }

    private int dashboard(final Globals globals) {
        final TaskManager manager = manager(globals);
        final List<String> warnings = hear(manager);
        final Dashboard dashboard = manager.dashboard();
        emit(Command.DASHBOARD, JsonCodec.dashboard(dashboard), beside(Map.of(), warnings), globals,
                out -> TextOutput.dashboard(out, dashboard));
        say(warnings);
        return 0;
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Makes this command's own warnings heard: an answer the status index could not give whole is
     * served from the records, and says so.
     */
    private static List<String> hear(final TaskManager manager) {
        final List<String> warnings = new ArrayList<>();
        manager.warnings(warnings::add);
        return warnings;
    }

    /** What stands next to {@code data} in the envelope — and the warnings, when there are any. */
    private static Map<String, Object> beside(final Map<String, Object> beside, final List<String> warnings) {
        if (warnings.isEmpty()) {
            return beside;
        }
        final Map<String, Object> document = new LinkedHashMap<>(beside);
        document.put("warning", String.join(" ", warnings));
        return document;
    }

    /** The warnings for the eye; in {@code --json} mode the document carries them too. */
    private void say(final List<String> warnings) {
        for (final String warning : warnings) {
            err.println("task-manager: warning: " + warning);
        }
    }

    /** Prints the success envelope — for the commands whose text mode prints something of its own. */
    private void envelope(final Command command, final Object data, final Globals globals) {
        out.println(Json.write(JsonCodec.success(command.word(), data), globals.pretty()));
    }

    /** Prints the answer of a command: the JSON envelope, or the text. */
    private void emit(final Command command, final Object data, final Globals globals,
                      final Consumer<PrintWriter> text) {
        emit(command, data, Map.of(), globals, text);
    }

    /**
     * Prints the answer of a command with what stands next to {@code data} in the envelope —
     * {@code list} and its page.
     */
    private void emit(final Command command, final Object data, final Map<String, Object> beside,
                      final Globals globals, final Consumer<PrintWriter> text) {
        if (globals.json()) {
            final Map<String, Object> document = JsonCodec.success(command.word(), data);
            document.putAll(beside);
            out.println(Json.write(document, globals.pretty()));
        } else {
            text.accept(out);
        }
    }

    /** The storage of the session, opened on first use. */
    private TaskManager manager(final Globals globals) {
        if (manager == null) {
            manager = TaskManager.open(folder(globals));
        }
        return manager;
    }

    /** The data folder: {@code --data}, else the default one. */
    private static Path folder(final Globals globals) {
        if (globals.data() == null) {
            return TaskManager.defaultFolder();
        }
        try {
            return Path.of(globals.data());
        } catch (final InvalidPathException e) {
            throw new AppException.Usage("--data '" + globals.data() + "' is not a path: " + e.getReason());
        }
    }

    /** A project as the user named it: digits are an id, anything else an exact name. */
    private static Project projectRef(final TaskManager manager, final String reference) {
        if (WHOLE.matcher(reference).matches()) {
            return manager.project(TaskInputs.id(reference, "project"));
        }
        final Project project = manager.projectNamed(reference);
        if (project == null) {
            throw new AppException.NotFound("no project '" + reference + "' — `project list` shows them");
        }
        return project;
    }

    /** The JSON of an {@code --input}: a file, or the rest of the standard input for {@code -}. */
    private Object parseInput(final String where) {
        final String text;
        try {
            text = "-".equals(where) ? readAll(stdin) : Files.readString(Path.of(where), StandardCharsets.UTF_8);
        } catch (final NoSuchFileException e) {
            throw new AppException.Usage("cannot read the input '" + where + "': no such file");
        } catch (final IOException e) {
            throw new AppException.Usage("cannot read the input '" + where + "': " + e.getMessage());
        }
        final String body = text.startsWith(String.valueOf(BYTE_ORDER_MARK))
                ? text.substring(1)
                : text;
        try {
            return Json.parse(body);
        } catch (final JsonFormatException e) {
            throw new AppException.Usage("the input '" + where + "' is not JSON: " + e.getMessage());
        }
    }

    private static String readAll(final Reader reader) throws IOException {
        final StringBuilder text = new StringBuilder();
        final char[] buffer = new char[8192];
        int read;
        while ((read = reader.read(buffer)) >= 0) {
            text.append(buffer, 0, read);
        }
        return text.toString();
    }
}
