package taskmgr.cli;

import taskmgr.core.AppException;
import taskmgr.core.TaskManager;
import taskmgr.core.TaskSort;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The machine-readable contract behind {@code schema}: what a program needs to drive the
 * application without reading its help — the envelope, the codes, the entity shapes, every
 * command with its options and its JSON data. The commands and the options come from the
 * {@linkplain Command list the parser reads}.
 */
final class Schema {

    private Schema() {
    }

    /** The whole contract. */
    static Map<String, Object> contract() {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("application", "task-manager");
        root.put("version", Version.current());
        root.put("synopsis", "task-manager [--data DIR] [--json] [--pretty] COMMAND [options] [operands]");
        root.put("optionSyntax", ordered(
                "long", "--name VALUE, or --name=VALUE",
                "short", "-n VALUE, -nVALUE, or -n=VALUE",
                "endOfOptions", "-- : what follows is an operand, so a title may start with a dash",
                "order", "a command's options stand after its command word; the global ones anywhere;"
                        + " operands and options may alternate"));
        root.put("home", ordered(
                "environment", TaskManager.HOME_ENV,
                "default", "~/.task-manager",
                "holds", "storage/ — the data folder unless `dataFolder` names another one;"
                        + " logs/task-manager.log — what the engine and the application log"));
        root.put("dataFolder", ordered(
                "option", "--data DIR",
                "environment", TaskManager.DATA_FOLDER_ENV,
                "default", TaskManager.STORAGE_FOLDER + "/ under the application's home — see `home`",
                "rule", "one user at a time: while the GUI (or another process) holds the folder,"
                        + " every command that opens the storage answers IN_USE — list and show too;"
                        + " inspect and recipe answer regardless: their file-level report needs no lock,"
                        + " and the parity check is skipped with its reason"));
        root.put("envelope", ordered(
                "success", ordered("ok", true, "command", "<commands[].name>", "data", "<commands[].json>",
                        "page", "for `list` only — see page; no other key stands here",
                        "warning", "a string when the answer was served from the records because the status"
                                + " index disagreed with them (`list --status`, `dashboard`): run inspect —"
                                + " absent otherwise"),
                "failure", ordered("ok", false, "command", "<name, or null>",
                        "error", ordered("code", "<errorCodes[].code>", "message", "<what is wrong>",
                                "index", "INDEX_GAP only: the search index that does not reach the record, by its"
                                        + " tree id",
                                "unreachable", "INDEX_GAP only: [id, …] — the records of the write the index does"
                                        + " not reach",
                                "retried", "INDEX_GAP only: the write was tried once more on a reopened storage")),
                "rules", List.of(
                        "with --json, stdout carries exactly one document per command and nothing else;"
                                + " diagnostics go to stderr",
                        "a failure is printed as the failure envelope on stdout and as one line on stderr",
                        "the exit status is the code's exitStatus")));
        root.put("page", ordered(
                "where", "the envelope of `list`, next to data",
                "total", "how many tasks the filters select",
                "shown", "how many the answer holds — fewer than total when --limit cut the page",
                "limit", "the --limit that was given, or null"));
        root.put("query", ordered(
                "where", "the --query of `list`",
                "words", "the text splits on blanks; every word, in any case, must occur in the task",
                "scope", "the title and the description of the task, as one text — each word anywhere in it",
                "answer", "a task that matches is listed once; a word that occurs nowhere makes the list empty"));
        root.put("inspection", ordered(
                "folder", "the data folder",
                "verdict", "OK, WARNINGS or CORRUPT — the engine's; CORRUPT when the parity disagrees",
                "formatVersion", "the engine's on-disk format",
                "classes", "[{class, records, indexEntries, journalRecords, estimatedRecords}] — counted from the"
                        + " files, without the storage",
                "findings", "[string] — the engine's, then one line per parity finding",
                "parity", ordered(
                        "checked", "false when the records were not compared — read reason",
                        "reason", "why not: the folder is not there, the engine reports it damaged, or it is"
                                + " open elsewhere",
                        "tasks", "{records, byStatus: {STATUS: {records, index}}} — the records with a status,"
                                + " and how many the by_status index answers for it",
                        "projects", "{records, inCollections, pointing} — the tasks in the projects' collections,"
                                + " and the tasks whose parent points at one",
                        "tags", "{records, attachments} — the tag records, and the names the tasks carry",
                        "findings", "[{check, …, message}] — check is Task.by_status, Task.status, Task.parent,"
                                + " Project.tasks, Task.tagNames or Tag.name; the rest names the ids")));
        root.put("exitStatuses", exitStatuses());
        root.put("errorCodes", errorCodes());
        root.put("statuses", names());
        root.put("statusInput", "the constant name in any case, or one of statusAliases");
        root.put("statusAliases", aliased());
        root.put("priority", ordered("min", Task.MIN_PRIORITY, "max", Task.MAX_PRIORITY,
                "default", Task.DEFAULT_PRIORITY, "order", "1 is the highest"));
        root.put("dueDate", ordered(
                "forms", List.of("YYYY-MM-DD", "today", "tomorrow", "+N", "+Nd (days)", "+Nw (weeks)",
                        "+Nm (months)", "none"),
                "relativeTo", "the day of the call",
                "default", "none"));
        root.put("dueWindows", List.of("any", "overdue", "today", "week", "none",
                "before:YYYY-MM-DD", "after:YYYY-MM-DD", "on:YYYY-MM-DD"));
        root.put("sorts", sorts());
        root.put("sortDefault", ordered("sort", "due", "direction", "ascending; --desc reverses;"
                + " a missing due date is last in both directions"));
        root.put("task", ordered(
                "id", "integer",
                "title", "string",
                "description", "string or null",
                "status", "status",
                "priority", "1..5",
                "dueDate", "YYYY-MM-DD or null",
                "createdAt", "YYYY-MM-DDThh:mm:ss.ffffff",
                "updatedAt", "YYYY-MM-DDThh:mm:ss.ffffff",
                "project", "{id, name} or null",
                "tags", "[{id, name, color}]"));
        root.put("project", ordered(
                "id", "integer",
                "name", "string, unique — compared exactly, so `Docs` and `docs` are two names",
                "description", "string or null",
                "createdAt", "YYYY-MM-DDThh:mm:ss.ffffff",
                "tasks", "[task id]"));
        root.put("tag", ordered(
                "id", "integer",
                "name", "string, unique — compared exactly",
                "color", "#RRGGBB or null",
                "tasks", "how many tasks carry it — in `tag list` only"));
        root.put("taskInput", ordered(
                "title", "string; required to create a task",
                "description", "string; null or \"\" clears",
                "status", "status; a new task is OPEN",
                "priority", "1..5; a new task is 3",
                "dueDate", "a dueDate form; null clears",
                "project", "an integer id or a string name; null removes the task from its project;"
                        + " the project must exist",
                "tags", "[name]; only to create — a tag that does not exist is created",
                "addTags", "[name]; attaches, creating a missing tag",
                "removeTags", "[name]; detaches",
                "unknownField", "USAGE"));
        root.put("editItem", ordered(
                "form", "the array `edit --input` takes: [{id, fields…}, …] — every item names its task,"
                        + " so no id stands on the command line",
                "id", "the task: an integer, or a string of digits",
                "fields", "what taskInput lists, except tags (the creation form)",
                "options", "the command line completes every item, and what it says wins over the JSON",
                "answer", "{\"updated\": [task, …]} — each task once, in the order of its first mention"));
        root.put("globalOptions", options(Globals.OPTIONS));
        root.put("wordAliases", ordered("projects", "project list", "tags", "tag list"));
        root.put("holdsDataFolder", "true for a command that holds the data folder while it runs — it answers"
                + " IN_USE when the folder is held elsewhere; false for one that never touches it; inspect and"
                + " recipe hold it only for the parity check and answer regardless");
        root.put("commands", commands());
        return root;
    }

    private static Map<String, Object> exitStatuses() {
        final Map<String, Object> statuses = new LinkedHashMap<>();
        statuses.put("0", "ok");
        for (final AppException.Code code : AppException.Code.values()) {
            statuses.putIfAbsent(String.valueOf(code.exitStatus()), code.meaning());
        }
        return statuses;
    }

    private static List<Object> errorCodes() {
        final List<Object> codes = new ArrayList<>();
        for (final AppException.Code code : AppException.Code.values()) {
            codes.add(ordered("code", code.name(), "exitStatus", code.exitStatus(), "meaning", code.meaning()));
        }
        return codes;
    }

    private static List<String> sorts() {
        final List<String> sorts = new ArrayList<>();
        for (final TaskSort sort : TaskSort.values()) {
            sorts.add(sort.option());
        }
        return sorts;
    }

    private static List<String> names() {
        final List<String> names = new ArrayList<>();
        for (final TaskStatus status : TaskStatus.values()) {
            names.add(status.name());
        }
        return names;
    }

    private static Map<String, Object> aliased() {
        final Map<String, Object> aliases = new LinkedHashMap<>();
        for (final Map.Entry<String, TaskStatus> alias : TaskStatus.aliases().entrySet()) {
            aliases.put(alias.getKey(), alias.getValue().name());
        }
        return aliases;
    }

    private static List<Object> commands() {
        final List<Object> commands = new ArrayList<>();
        for (final Command command : Command.all()) {
            final List<String> aliases = new ArrayList<>(List.of(command.aliases()));
            if (command == Command.PROJECT_LIST) {
                aliases.add("projects");
            }
            if (command == Command.TAG_LIST) {
                aliases.add("tags");
            }
            commands.add(ordered(
                    "name", command.word(),
                    "aliases", aliases,
                    "usage", "task-manager " + command.usage(),
                    "holdsDataFolder", command.opensStorage(),
                    "needsYes", command.destructive(),
                    "json", command.data(),
                    "summary", command.summary(),
                    "options", options(command.options())));
        }
        return commands;
    }

    private static List<Object> options(final Option[] specs) {
        final List<Object> options = new ArrayList<>();
        for (final Option option : specs) {
            options.add(ordered(
                    "name", "--" + option.longName(),
                    "short", option.shortName() == Option.NONE ? null : "-" + option.shortName(),
                    "argument", option.argument(),
                    "repeatable", option.repeatable(),
                    "help", option.help()));
        }
        return options;
    }

    /** A map that keeps the order it was filled in — the contract reads the way it is written. */
    private static Map<String, Object> ordered(final Object... keysAndValues) {
        final Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }
}
