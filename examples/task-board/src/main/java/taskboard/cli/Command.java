package taskboard.cli;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Every command of the application: its options, its operands, what it prints as JSON. The help
 * and the {@code schema} contract are generated from this list, so they cannot drift from the
 * parser.
 * <p>
 * The aliases are accepted in place of a name. {@code opensStorage} tells whether the command
 * holds the data folder while it runs — the others never touch it. {@code destructive} marks the
 * commands that refuse to run without {@code --yes}.
 */
public enum Command {

    ADD("add", "[TITLE]", new String[] {"new"},
        "Create a task. Tags are attached by name — a tag that does not exist is created; the"
                + " project must exist. --input takes JSON instead (an array creates many tasks in one"
                + " transaction); what the command line says wins over the JSON.",
        "{\"created\": [task, …]}",
        new Option[] {
            Option.value("project", 'p', "ID|NAME", "the project the task belongs to"),
            Option.value("status", 's', "STATUS", "DRAFT, OPEN, WIP or DONE (a new task is OPEN)"),
            Option.value("priority", 'P', "1-5", "1 is the highest (a new task is 3)"),
            Option.value("due", 'd', "DATE", "YYYY-MM-DD, today, tomorrow or +N[d|w|m], counted from today"),
            Option.value("description", 'D', "TEXT", "the description"),
            Option.values("tag", 't', "NAME[,NAME]", "a tag to attach; the option may be repeated"),
            Option.value("input", Option.NONE, "FILE|-", "JSON with the fields of taskInput (see `schema`);"
                    + " `-` reads the standard input; an array creates every task in one transaction")},
        0, 1, true, false,
        "add \"Fix the build\" -p Engine -P 1 -d +2d -t bug,urgent -D \"Fails since the RC\"",
        "add \"Release\" --status draft --input - < tasks.json"),

    EDIT("edit", "ID", new String[] {"update"},
        "Change a task: any of its fields in one go. A project is left with --no-project, a due"
                + " date with --no-due, a description with a blank --description.",
        "task",
        new Option[] {
            Option.value("title", Option.NONE, "TEXT", "the new title"),
            Option.value("status", 's', "STATUS", "DRAFT, OPEN, WIP or DONE"),
            Option.value("priority", 'P', "1-5", "1 is the highest"),
            Option.value("due", 'd', "DATE|none", "YYYY-MM-DD, today, tomorrow or +N[d|w|m]; none clears it"),
            Option.flag("no-due", Option.NONE, "remove the due date"),
            Option.value("description", 'D', "TEXT", "the new description; blank clears it"),
            Option.value("project", 'p', "ID|NAME", "move the task to this project"),
            Option.flag("no-project", Option.NONE, "remove the task from its project"),
            Option.values("add-tag", Option.NONE, "NAME[,NAME]", "a tag to attach; may be repeated"),
            Option.values("remove-tag", Option.NONE, "NAME[,NAME]", "a tag to detach; may be repeated"),
            Option.value("input", Option.NONE, "FILE|-", "one JSON object with the fields of taskInput"
                    + " (see `schema`); `-` reads the standard input")},
        1, 1, true, false,
        "edit 7 --status wip --priority 1",
        "edit 7 --project Docs --remove-tag bug --no-due"),

    LIST("list", "", new String[] {"ls"},
        "List tasks. Every filter narrows the list; the other criteria are exact (a project, a"
                + " priority, a tag), the text is a case-insensitive substring of the title or the"
                + " description. Sorted by due date by default, the tasks without one last.",
        "[task, …]",
        new Option[] {
            Option.value("project", 'p', "ID|NAME", "the tasks of this project"),
            Option.flag("no-project", Option.NONE, "the tasks that belong to no project"),
            Option.values("status", 's', "S[,S]", "these statuses; the option may be repeated"),
            Option.flag("open", Option.NONE, "the tasks that are not done (DRAFT, OPEN, WIP)"),
            Option.value("priority", 'P', "1-5", "this priority"),
            Option.value("tag", 't', "NAME", "the tasks carrying this tag"),
            Option.value("due", 'd', "WINDOW", "overdue, today, week, none, before:D, after:D or on:D"),
            Option.value("query", 'q', "TEXT", "the query: is:open|done, status:NAME, label:NAME, project:NAME,"
                    + " priority:N, the bare words = the text search (every word must occur); '-' excludes,"
                    + " e.g. 'is:open label:P0 -draft'"),
            Option.value("sort", Option.NONE, "SORT", "due, priority, status, title, id or updated (due)"),
            Option.flag("desc", Option.NONE, "reverse the sort"),
            Option.value("limit", Option.NONE, "N", "print the first N tasks")},
        0, 0, true, false,
        "list --open --sort priority --limit 5",
        "list --project Engine --due overdue --json"),

    SHOW("show", "ID…", new String[0],
        "Print tasks in full: every field and the description.",
        "[task, …] — one element per id",
        new Option[0],
        1, Integer.MAX_VALUE, true, false,
        "show 7",
        "show 7 12 --json"),

    DONE("done", "ID…", new String[0],
        "Mark tasks done — all of them in one transaction.",
        "{\"updated\": [task, …]}",
        new Option[0],
        1, Integer.MAX_VALUE, true, false,
        "done 7 12"),

    RM("rm", "ID…", new String[] {"del", "delete"},
        "Delete tasks in one transaction. Needs --yes.",
        "{\"deleted\": [id, …]}",
        new Option[] {
            Option.flag("yes", 'y', "confirm the deletion")},
        1, Integer.MAX_VALUE, true, true,
        "rm 7 --yes"),

    LINK("link", "FROM TO", new String[] {"dep"},
        "Link two tasks: FROM blocks TO by default, or relates to it. The link is stored on FROM"
                + " and read on both; a circle of blocking is refused.",
        "task — FROM, with its links",
        new Option[] {
            Option.value("kind", 'k', "KIND", "blocks (the default) or relates; in any case, or one of:"
                    + " block, before, relate, related, ref, reference")},
        2, 2, true, false,
        "link 7 12",
        "link 7 12 --kind relates"),

    UNLINK("unlink", "FROM TO", new String[0],
        "Remove the link FROM holds to TO, whatever it means.",
        "{\"unlinked\": {\"from\": id, \"to\": id, \"kind\": …}}",
        new Option[0],
        2, 2, true, false,
        "unlink 7 12"),

    LINKS("links", "[ID…]", new String[0],
        "List the links between tasks — every one, or only the ones that touch the given tasks:"
                + " the links they hold and the links that point at them.",
        "[{from, to, kind}, …]",
        new Option[0],
        0, Integer.MAX_VALUE, true, false,
        "links",
        "links 7"),

    BOARD("board", "", new String[0],
        "The board: the tasks lined up and the links between them. One line per priority by"
                + " default — P1 on top, by due date inside a line; --by lines them up by project"
                + " or by status. Takes the filters of `list`; a link is listed only between two"
                + " tasks that are both on the board.",
        "board",
        new Option[] {
            Option.value("project", 'p', "ID|NAME", "the tasks of this project"),
            Option.flag("no-project", Option.NONE, "the tasks that belong to no project"),
            Option.values("status", 's', "S[,S]", "these statuses; the option may be repeated"),
            Option.flag("open", Option.NONE, "the tasks that are not done (DRAFT, OPEN, WIP)"),
            Option.value("priority", 'P', "1-5", "this priority"),
            Option.value("tag", 't', "NAME", "the tasks carrying this tag"),
            Option.value("due", 'd', "WINDOW", "overdue, today, week, none, before:D, after:D or on:D"),
            Option.value("query", 'q', "TEXT", "the query: is:open|done, status:NAME, label:NAME, project:NAME,"
                    + " priority:N, the bare words = the text search (every word must occur); '-' excludes,"
                    + " e.g. 'is:open label:P0 -draft'"),
            Option.value("by", Option.NONE, "BY", "what makes a line: priority (the default), project or status"),
            Option.value("image", Option.NONE, "FILE", "draw the board into a PNG file instead of listing it"
                    + " — needs no display")},
        0, 0, true, false,
        "board",
        "board --open --json",
        "board --by project --image board.png"),

    PROJECT_ADD("project add", "NAME", new String[0],
        "Create a project. Names are unique.",
        "project",
        new Option[] {
            Option.value("description", 'D', "TEXT", "the description")},
        1, 1, true, false,
        "project add Engine -D \"The storage engine\""),

    PROJECT_LIST("project list", "", new String[0],
        "List projects with how many tasks each holds.",
        "[project, …]",
        new Option[0],
        0, 0, true, false,
        "project list"),

    PROJECT_RENAME("project rename", "ID|NAME NEW-NAME", new String[0],
        "Rename a project and/or change its description.",
        "project",
        new Option[] {
            Option.value("description", 'D', "TEXT", "the new description; blank clears it")},
        2, 2, true, false,
        "project rename Engine \"XdStorage engine\" -D \"The engine and its tools\""),

    PROJECT_RM("project rm", "ID|NAME", new String[0],
        "Delete a project. A project that still holds tasks is refused unless --delete-tasks"
                + " deletes them with it. Needs --yes.",
        "{\"deleted\": id, \"deletedTasks\": [id, …]}",
        new Option[] {
            Option.flag("delete-tasks", Option.NONE, "delete the tasks it holds too"),
            Option.flag("yes", 'y', "confirm the deletion")},
        1, 1, true, true,
        "project rm Engine --yes",
        "project rm 3 --delete-tasks --yes"),

    TAG_ADD("tag add", "NAME", new String[0],
        "Create a tag. Names are unique.",
        "tag",
        new Option[] {
            Option.value("color", Option.NONE, "#RRGGBB", "the display color, like #FF0000")},
        1, 1, true, false,
        "tag add urgent --color #FF0000"),

    TAG_LIST("tag list", "", new String[0],
        "List tags with how many tasks carry each.",
        "[tag, …]",
        new Option[0],
        0, 0, true, false,
        "tag list"),

    TAG_RENAME("tag rename", "OLD-NAME NEW-NAME", new String[0],
        "Rename a tag and/or change its color. The tasks keep it.",
        "tag",
        new Option[] {
            Option.value("color", Option.NONE, "#RRGGBB", "the new color; blank clears it")},
        2, 2, true, false,
        "tag rename bug defect --color #EE0000"),

    TAG_RM("tag rm", "NAME", new String[0],
        "Delete a tag; it is detached from every task that carries it. Needs --yes.",
        "{\"deleted\": id, \"detachedFrom\": count}",
        new Option[] {
            Option.flag("yes", 'y', "confirm the deletion")},
        1, 1, true, true,
        "tag rm urgent --yes"),

    DASHBOARD("dashboard", "", new String[0],
        "The counts by status and the work with dates: overdue, due today, due in the week ahead.",
        "dashboard",
        new Option[0],
        0, 0, true, false,
        "dashboard"),

    INSPECT("inspect", "", new String[0],
        "Look at the data folder without opening it — no lock, so it works while the GUI is open."
                + " Reports the verdict, the record counts and the findings, never the tasks"
                + " themselves. The exit status says whether the command ran; read the verdict.",
        "inspection",
        new Option[0],
        0, 0, false, false,
        "inspect --data ~/.task-board/storage"),

    RECIPE("recipe", "", new String[0],
        "The recovery steps for the data folder's findings, in order — also without opening it."
                + " Empty when the folder needs nothing.",
        "[step, …]",
        new Option[0],
        0, 0, false, false,
        "recipe"),

    SCHEMA("schema", "", new String[0],
        "Print the machine-readable contract: every command with its options and JSON shape, the"
                + " entity fields, the statuses, the codes. Always JSON.",
        "contract",
        new Option[0],
        0, 0, false, false,
        "schema"),

    SHELL("shell", "", new String[0],
        "Read commands from the terminal, one per line, until `quit`. Without a terminal, read the"
                + " whole standard input — a way to run many commands on one open storage.",
        "one document per command in --json mode",
        new Option[0],
        0, 0, false, false,
        "task-board shell --json <<END\n"
                + "project add Engine\n"
                + "add \"Fix the build\" -p Engine\n"
                + "END"),

    GUI("gui", "", new String[0],
        "Open the window. While it is open, every command that opens the storage answers IN_USE"
                + " (exit status 3) — list and show too; inspect and recipe work.",
        "—",
        new Option[0],
        0, 0, true, false,
        "gui"),

    HELP("help", "[COMMAND]", new String[0],
        "The list of the commands, or one command in detail.",
        "the help text",
        new Option[0],
        0, 2, false, false,
        "help add"),

    VERSION("version", "", new String[0],
        "The version of the application.",
        "version",
        new Option[0],
        0, 0, false, false,
        "version");

    /** The groups whose second word selects the command. */
    private static final List<String> GROUPS = List.of("project", "tag");

    /** What a group's second word may be instead of its canonical form. */
    private static final Map<String, String> SUB_ALIASES = Map.of(
            "ls", "list", "new", "add", "create", "add", "edit", "rename", "update", "rename",
            "del", "rm", "delete", "rm", "remove", "rm");

    private final String name;
    private final String operands;
    private final String[] aliases;
    private final String summary;
    private final String data;
    private final Option[] options;
    private final int minOperands;
    private final int maxOperands;
    private final boolean opensStorage;
    private final boolean destructive;
    private final String[] examples;

    Command(final String name, final String operands, final String[] aliases, final String summary,
            final String data, final Option[] options, final int minOperands, final int maxOperands,
            final boolean opensStorage, final boolean destructive, final String... examples) {
        this.name = name;
        this.operands = operands;
        this.aliases = aliases.clone();
        this.summary = summary;
        this.data = data;
        this.options = options.clone();
        this.minOperands = minOperands;
        this.maxOperands = maxOperands;
        this.opensStorage = opensStorage;
        this.destructive = destructive;
        this.examples = examples.clone();
    }

    /** The canonical name — what the JSON envelope's {@code command} spells it. */
    public String word() {
        return name;
    }

    /** {@code name + " " + operands}, without a trailing blank. */
    String usage() {
        return operands.isEmpty() ? name : name + " " + operands;
    }

    /** How the help writes the operands, for example {@code ID…}; empty for none. */
    String operands() {
        return operands;
    }

    int minOperands() {
        return minOperands;
    }

    int maxOperands() {
        return maxOperands;
    }

    String[] aliases() {
        return aliases.clone();
    }

    String summary() {
        return summary;
    }

    /** What the command prints as JSON data, in words. */
    String data() {
        return data;
    }

    Option[] options() {
        return options.clone();
    }

    boolean opensStorage() {
        return opensStorage;
    }

    boolean destructive() {
        return destructive;
    }

    String[] examples() {
        return examples.clone();
    }

    /** The first sentence of the summary — the line of the command list. */
    String headline() {
        final int end = summary.indexOf(". ");
        return end < 0 ? summary : summary.substring(0, end + 1);
    }

    /** The option of this command with this long name, or {@code null}. */
    Option option(final String longName) {
        for (final Option option : options) {
            if (option.longName().equals(longName)) {
                return option;
            }
        }
        return null;
    }

    /** The option of this command with this short form, or {@code null}. */
    Option option(final char shortName) {
        for (final Option option : options) {
            if (option.shortName() == shortName) {
                return option;
            }
        }
        return null;
    }

    boolean isTopLevel() {
        return name.indexOf(' ') < 0;
    }

    /** Every command in declaration order. */
    static List<Command> all() {
        return List.of(values());
    }

    /** The top-level commands in declaration order — the ones written with one word. */
    static List<Command> topLevel() {
        final List<Command> plain = new ArrayList<>();
        for (final Command command : values()) {
            if (command.isTopLevel()) {
                plain.add(command);
            }
        }
        return plain;
    }

    /** Whether the first word opens a group: {@code project} or {@code tag}. */
    static boolean isGroup(final String word) {
        return GROUPS.contains(word);
    }

    /** The groups. */
    static List<String> groups() {
        return GROUPS;
    }

    /** The commands of a group, in declaration order. */
    static List<Command> group(final String group) {
        final List<Command> commands = new ArrayList<>();
        for (final Command command : values()) {
            if (command.name.startsWith(group + " ")) {
                commands.add(command);
            }
        }
        return commands;
    }

    /** A top-level command: by name, by alias, or by the plural of a group's list. */
    static Command topLevel(final String word) {
        if (word.equals("projects")) {
            return PROJECT_LIST;
        }
        if (word.equals("tags")) {
            return TAG_LIST;
        }
        for (final Command command : values()) {
            if (command.isTopLevel() && (command.name.equals(word) || Arrays.asList(command.aliases).contains(word))) {
                return command;
            }
        }
        return null;
    }

    /** A group's command: {@code project} + {@code add}, {@code tag} + {@code del}, … */
    static Command grouped(final String group, final String word) {
        final String sub = SUB_ALIASES.getOrDefault(word, word);
        for (final Command command : values()) {
            if (command.name.equals(group + " " + sub)) {
                return command;
            }
        }
        return null;
    }

    /** By canonical name — the reverse of {@link #word()}. */
    static Command byName(final String name) {
        for (final Command command : values()) {
            if (command.name.equals(name)) {
                return command;
            }
        }
        return null;
    }
}
