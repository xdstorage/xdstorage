# XdStorage Task Manager

A task tracker built on [XdStorage](../../README.md), the embedded object store for Java —
and the engine's worked example: the same application shows a data model on disk, a foreign-key
relation, a search index, one transaction per command, the folder lock and the read-only
inspection for agents.

One application, three ways in:

- **the CLI** — one command per process, text for people or one JSON document for programs;
- **the shell** — the same commands typed in a terminal, or piped as a batch;
- **the window** — Swing: four screens and an editor dialog.

## Contents

- [Build and run](#build-and-run)
- [The data folder and the home](#the-data-folder-and-the-home)
- [Commands](#commands)
- [For programs and agents](#for-programs-and-agents)
- [The window](#the-window)
- [How it uses the engine](#how-it-uses-the-engine)
- [The sources](#the-sources)
- [Tests](#tests)

## Build and run

```bash
# once: the engine and its codegen plugin in the local repository (or take both from Maven Central)
mvn install -DskipTests                                      # the engine, in the repository root
mvn -f tools/xdstorage-codegen-maven-plugin/pom.xml install  # the plugin

mvn -f examples/task-manager/pom.xml package     # runs the tests, then builds target/task-manager.jar
./examples/task-manager/task-manager.sh help     # runs the jar; builds it first when it is missing
java -jar examples/task-manager/target/task-manager.jar dashboard
```

The same folder is operable through the **xdstorage tools CLI** (the operation panel for
agents and shells): `java -jar xdstorage-tools-2.2.0.jar inspect <folder>` surveys it,
`describe <folder>` says WHAT the data is (the model metadata — the engine writes
MODEL.yaml into the folder at the open: the classes, the fields, the enum values, the
relations), `export-data <folder> <out>` reads the records as JSON, `verify`/`backup`
keep it healthy. The task's own CLI stays the data owner — the tools read.»

Needs JDK 17+. The jar is self-contained (the engine is shaded in), so it runs from any folder
and may be copied anywhere. The wrapper classes of the entities are generated **at build time**
by the engine's codegen plugin: nothing is compiled at run time, and no `gencode/` folder appears
in the working directory — which is what a CLI called by a script or an agent from anywhere
depends on.

## The data folder and the home

| What | Where |
|---|---|
| the data folder | `--data DIR`, else `$TASK_MANAGER_DATA`, else `storage/` under the application's home |
| the application's home | `$TASK_MANAGER_HOME`, else `~/.task-manager` |
| the log | `logs/task-manager.log` under the home: what the engine and the application log (WARN and above also go to stderr) |

The log file appears with the first line written: `help`, `version` and `schema` never open the
storage and leave no folder behind.

What a data folder holds:

```
storage/
├── .xdstorage.lock          held while a process has the folder open
├── .xdstorage.meta
├── data/                    the records in YAML, readable with any editor — by default 128
│                            records to a file: Task-1.yaml is the class's first file, not task #1
│   ├── Project/Project-1.yaml
│   ├── Tag/Tag-1.yaml
│   └── Task/Task-1.yaml
├── indexes/                 the id indexes, the search index, the relation's trees
├── structure/               the id counters, the structure journal
└── tx-commit.yaml           the commit journal
```

Three rules of the folder:

- **One user at a time.** The engine locks the folder while a process has it open. While the
  window is open, every command that opens the storage answers `IN_USE` (exit status 3) — `list`
  and `show` too. `inspect` and `recipe` answer regardless: their file-level report needs no lock,
  and the comparison with the records — which does open the storage for a moment — is skipped with
  its reason while the folder is held.
- **Read the files freely, write through the application.** The records are plain YAML and stay
  readable while the application runs; a write of your own bypasses the lock's protection and the
  journals. `inspect` is the supported way to look from outside.
- **Ids are not consecutive.** The engine allocates ids in blocks per process, so the first task
  of a new process is `1`, the next process continues from `101`, and so on. An id is stable and
  unique; nothing else should be read into it.
- **The records are the truth; the index is checked against them.** A status filter goes through
  the `by_status` index, and the answer is compared with the records before it is served. When
  the two disagree, the answer comes from the records and a warning says so — on stderr in text
  mode, as `"warning"` next to `data` in JSON. `inspect` names the gap record by record.

A copy of a closed folder is a complete backup: copy the folder, nothing is held open in between.

## Commands

`task-manager help` lists them, `task-manager help COMMAND` explains one, `task-manager schema`
prints the same as JSON. Global options go before or after the command: `--data DIR`, `--json`,
`--pretty`, `-h`, `-V`.

| Command | What it does |
|---|---|
| `add [TITLE] -p PROJECT -s STATUS -P 1-5 -d DATE -D TEXT -t TAG[,TAG]` | Create a task. A tag that does not exist is created; the project must exist. `--input FILE|-` takes JSON instead — an array creates many tasks in one transaction |
| `edit ID… [--title T] [-s S] [-P N] [-d DATE\|none] [-D TEXT] [-p PROJECT \| --no-project] [--add-tag T] [--remove-tag T] [--input FILE\|-]` | Change one task or many, in one transaction. Every id on the command line takes the same fields (`edit 7 12 -P 2`); `--input` takes an array, `[{id, …fields}, …]`, when the tasks change each its own way |
| `list [-p PROJECT] [--no-project] [-s S[,S]] [--open] [-P N] [-t TAG] [-d WINDOW] [-q TEXT] [--sort S] [--desc] [--limit N]` | List tasks. Sorted by due date by default. A page cut by `--limit` says so: `Showing 20 of 147 — use --limit to see more.` The columns keep their width from one call to the next, so two answers line up |
| `show ID…` | Print tasks in full |
| `done ID…` | Mark tasks done — all of them in one transaction |
| `reopen ID…` | Mark tasks open again — all of them in one transaction; what `done` undoes |
| `rm ID… --yes` | Delete tasks in one transaction |
| `project add NAME [-D TEXT]` · `project list` · `project rename ID\|NAME NEW-NAME [-D TEXT]` · `project rm ID\|NAME [--delete-tasks] --yes` | Projects. A project that still holds tasks is refused unless `--delete-tasks` deletes them with it |
| `tag add NAME [--color #RRGGBB]` · `tag list` · `tag rename OLD-NAME NEW-NAME [--color #RRGGBB \| --merge]` · `tag rm NAME --yes` | Tags. A deleted tag is detached from every task that carries it; a renamed one stays on them. Onto a name that exists already the rename is refused, and the message names the way out: `--merge` moves every task of the old tag onto the other one and deletes the old one — one transaction |
| `dashboard` | The counts by status, and the work with dates: overdue, due today, due in the week ahead |
| `inspect` · `recipe` | Look at the data folder: the engine's file-level report (the classes and their counts, the findings — no lock needed), and on top of it the parity of the records with the structures built from them — the status index, the project relation, the tag names. A record the search by status does not return is a finding and the verdict is `CORRUPT`; `recipe` lists the recovery steps, an index rebuild among them. On a folder built before the engine's enum-index fix the writes to those records are refused too — `INDEX_GAP` names them one write at a time |
| `schema` | The machine-readable contract: every command with its options and JSON shape, the entities, the codes |
| `shell` | Read commands from the terminal, one per line, until `quit`; without a terminal, read the whole standard input |
| `gui` | Open the window |
| `help [COMMAND]` · `version` | `version` names the engine too, and whether the engine shaded into the application jar is still the build of the local repository |

Statuses are `DRAFT`, `OPEN`, `WIP`, `DONE` — in any case (`wip`); the aliases `new`, `todo`,
`doing`, `in-progress`, `progress`, `closed`, `complete` and `completed` are accepted too. A due
date is `YYYY-MM-DD`, `today`, `tomorrow` or `+N[d|w|m]`; a due window is `overdue`, `today`,
`week`, `none`, `before:D`, `after:D` or `on:D`. A project is named by its id or its exact name;
a task by its id; a tag by its exact name.

Every command that changes something is one transaction: `add --input` with ten tasks, `done`
with five ids, `edit 7 12 13 -P 2`, an `edit --input` array, a `project rm --delete-tasks`, a
`tag rename … --merge` — when one item is refused, nothing changes.

`version` reads the engine's class entries (name, size, CRC) from the jar it runs and from
`xdstorage-<version>.jar` in the local Maven repository, and compares them:

```
task-manager 0.1.0
engine:      xdstorage 2.2.0, shaded into /…/examples/task-manager/target/task-manager.jar
             the same build as /home/me/.m2/repository/io/github/xdstorage/xdstorage/2.2.0/xdstorage-2.2.0.jar
```

Both say `2.2.0` whatever build they hold, so a stale jar cannot be told by the version number:
an engine rebuilt and installed under the same number — the usual way during development —
leaves the application jar as it was. Then the third line says `STALE SHADE` and names the
rebuild. The wrappers the application's build generates into the engine's package are not the
engine's classes and do not count.

## For programs and agents

### One document per command

With `--json`, stdout carries exactly one JSON document and nothing else:

```json
{"ok":true,"command":"list","data":[{"id":1,"title":"Fix the build","description":"Fails since the RC",
"status":"OPEN","priority":1,"dueDate":"2030-01-15","createdAt":"2026-12-06T10:00:00",
"updatedAt":"2026-12-06T10:00:00","project":{"id":1,"name":"Engine"},
"tags":[{"id":1,"name":"bug","color":null},{"id":2,"name":"urgent","color":null}]}],
"page":{"total":1,"shown":1,"limit":null}}
```

```json
{"ok":false,"command":"edit","error":{"code":"NOT_FOUND","message":"no task #99"}}
```

On a failure the same document is printed on stdout and one line for the eye on stderr; never a
stack trace (the log under the home has it; in text mode a usage error adds a pointer to
`help`). Dates are ISO. `--pretty` indents.

### The exit status is the code

| Exit | `error.code` | When |
|---:|---|---|
| 0 | — | the command succeeded |
| 1 | `USAGE` | a command, an option or a JSON field was used wrongly |
| 1 | `VALIDATION` | a value is missing, blank or out of range |
| 2 | `NOT_FOUND` | no task, project or tag has this id or name |
| 3 | `CONFLICT` | a rule refuses the change: a name is in use, a project still holds tasks |
| 3 | `IN_USE` | the data folder is open in another process — the window, most likely |
| 4 | `STORAGE` | the storage failed |
| 4 | `INDEX_GAP` | a record is unreachable through the search index — the index is incomplete; `recipe` lists the rebuild. The envelope's `error` also names the `index`, the `unreachable` ids, and whether the write was `retried` |

### Start here

```bash
task-manager schema                          # the contract: commands, options, JSON shapes, codes
task-manager project add Engine --json
task-manager add "Fix the build" -p Engine -t bug,urgent -d +2d --json
task-manager list --json                     # every task; filter and sort in your own code as you like
task-manager edit 1 --status wip --add-tag urgent --json
task-manager inspect --json                  # the folder from outside — also while the window is open
```

What an agent should know:

- **Ask for the contract, do not guess it.** `schema` is generated from the same definitions as
  the parser: the options, the JSON shapes, the codes.
- **A typo in a tag becomes a tag.** `--tag` attaches by name and creates what does not exist.
  `tag list` shows what exists; `tag rename` and `tag rm` correct it. A typo that gathered
  tasks before anyone saw it goes by `tag rename engin engine --merge`: one transaction, the
  tasks keep a tag, the answer is `{"merged": 3, "into": {…}, "moved": 12}`.
- **Bulk means all or nothing.** `add --input -` with an array, `done 1 2 3`, `reopen 1 2 3`,
  `edit 1 2 3 -P 2`, an `edit --input` array, `rm 1 2 --yes`: one transaction. Check the result,
  not the half of it.
- **Many commands, one open storage: the shell as a batch.**

  ```bash
  task-manager shell --json <<END
  project add Engine
  add "Fix the build" -p Engine
  list --tag bug
  END
  ```

  One document per command on stdout; the exit status is that of the last failing command.
- **`IN_USE` is not an error to retry blindly.** The window holds the folder. Read with `inspect`
  meanwhile, or close the window.
- **A `warning` in the envelope means: the answer is right, the folder is not.** A status filter
  (`list --status`, `list --open`) and the `dashboard` are served through the engine's search
  index, and that answer is compared with the records every time. If the index answers only part
  of the records, the answer still holds them all — and the envelope says so:

  ```json
  {"ok":true,"command":"list","data":[…],"page":{…},
   "warning":"the status index by_status and the records disagree on OPEN: the index answers 4 where
  the records hold 6 — this answer comes from the records. `inspect` names the gap, `recipe` lists
  the remedy."}
  ```

  Run `inspect` then: it names every record the search does not return, and `recipe` says what
  to do. Do not strip the warning from what you report.
- **`INDEX_GAP` is a zombie, not a crash.** A record the search index does not reach cannot be
  changed. The application tries the write once more on a reopened storage, then answers
  `INDEX_GAP` (exit status 4) with the `index`, the `unreachable` ids and whether it `retried`;
  nothing was changed — a bulk edit of five tasks with one zombie changes none. Run `recipe`, do
  not loop on the write, and do not recreate a task to get around it unless you mean to.
- **Lists are small and whole.** `list --json` reads every task anyway, so fetching all and
  filtering client-side costs nothing extra.
- **`--query` is a search, not a phrase.** Every word of the text must occur — in any case, in the
  title or the description of the same task; the order of the words does not matter.
  `-q stormfix`, `-q=stormfix`, `-qstormfix`, `--query=stormfix` are the same option. A zero here
  means no task has *all* the words: try fewer.
- **A page knows its size.** With `--limit N` the answer holds the first N tasks and the envelope
  says what is missing: `"page":{"total":147,"shown":20,"limit":20}` — `total` counts what the
  filters select. The text ends with `Showing 20 of 147 — use --limit to see more.` Never read a
  limited list as the whole.
- **Before you report an engine bug, run `version`.** The jar carries the engine shaded in, and a
  `sameAsBuild: false` in its JSON means the application runs an engine built at another time
  than the one installed — rebuild the jar, then look again.

### The JSON input

`add --input` and `edit --input` take one object with the fields of `taskInput` (`schema` prints
it); `add` also takes an array:

```json
[{"title":"Write the notes","project":"Engine","tags":["docs"],"status":"draft"},
 {"title":"Release","priority":1,"dueDate":"+2w"}]
```

`project` is an id or a name; `tags` creates a task with those tags; `addTags` and `removeTags`
are for a change. An unknown field is `USAGE` — a misspelled key never passes silently.

`edit --input` takes one object — for the id on the command line, completed by the options — or
an array that names every task itself:

```json
[{"id": 1, "title": "Write the notes", "status": "wip"},
 {"id": "12", "priority": 1, "addTags": ["urgent"]}]
```

The options complete every item, and what they say wins (`edit --input changes.json -P 2`). One
id answers the task; several ids, or an array, answer `{"updated": [task, …]}`.

## The window

```bash
task-manager gui [--data DIR]
```

Four screens — **Tasks**, **Dashboard**, **Projects**, **Tags** — over one open storage. The task
list has the filters of `list` (a project, a status, a tag, a due window, a search), a sort by
clicking a column header, and *New*, *Edit*, *Done*, *Delete*. The editor dialog holds every field
of a task, the project and the tags. A failure is shown in a dialog; the window stays (after a
failure of the storage itself the dialog says when to start the application again). Storage
calls run on the event thread, which is enough for a personal task list.

The window holds the folder while it is open — see *One user at a time* above.

## How it uses the engine

The model, and what building it taught about the engine 2.2.0 (the full record, with the
reproducers, is [docs/tasks/2.3.0/05](../../docs/tasks/2.3.0/05-task-manager-example.md)):

- **Entities.** `Task`, `Project` and `Tag` are stored as class objects in YAML; the id field
  carries `@XdStorageObjectId`.
- **One relation.** `Project.tasks` (`@XdStorageAutoSave`) and `Task.parent`
  (`@XdStorageParentObject`) are the two sides of a foreign key. The application keeps them in
  step the way [GUIDE § Foreign keys](../../docs/GUIDE.md#foreign-keys-and-the-secondary-keys)
  says: a task enters a project through the project's collection — set the parent, add the task,
  update the project; a move updates the task, the new project, then the old one.
- **One indexed field.** `Task.status` has the search index `by_status`: it serves `--status`
  (EQUALS and IN over the enum) and the dashboard counts. Everything else is filtered in memory.
- **Tags are names.** A task stores `tagNames: List<String>`; `Task.getTags()` is a view the
  service fills in when it reads the task, never stored. A tag that does not exist is saved by
  the application in the transaction of the tasks that carry it.
- **Why so little** — one relation, one index, tags by name: with the engine 2.2.0 a task–tag
  relation made ordinary commands fail at the commit (`Index: -1`), and so did a search index on
  the tags or on the projects (each one by itself). With this model every flow the tests,
  the command matrices and the soak exercise commits. When the engine is fixed, the indexes can
  come back — `Tag` and `Project` say where.
- **A deletion updates every project.** The engine keeps a foreign-key pair between a task and
  every project that ever held it, and refuses to delete the task while one of them gets no
  update in the same transaction. The application does not keep a history of moves, so it updates
  every project when tasks are deleted.
- **Ready snapshots.** What the storage loads carries ids in its references. The service loads
  what a command needs inside its transaction and hands out complete objects; nothing returned
  depends on a transaction still being open.
- **After a failure, a reopen.** A rolled-back update or delete does not restore its search-index
  entry in the open instance; after a failed transaction the service closes and reopens the
  storage.
- **The index is verified against the records.** An index can have whole files and wrong answers:
  a folder whose enum index was built before the engine's fix keeps a layout the fixed engine
  misreads ([07](../../docs/tasks/2.3.0/07-tme-open-index-gap.md), the old-folder caveat). So
  every answer that goes through `by_status` is compared with the records (`TaskManager.agreeing`),
  and `inspect` runs the engine's own search-coverage parity — `count == find == brute force` —
  on the real folder (`Parity`): per status and over their union, the project collections against
  the tasks' `parent`, the tag names against the tag records. The file-level report of the engine
  cannot see this; only a lookup through the open storage can.
- **A refused write is tried once more, then named.** The engine refuses a write to a record its
  index does not reach — in two different sentences, by the site the failure comes from. The
  application recognizes the family (`IndexRefusal`), reopens the storage and tries once more: a
  shape left in memory heals that way, one on disk does not. Then it answers `INDEX_GAP` with the
  records, the index and the pointer to `recipe`. The golden folder `tme9-golden` in the test
  resources — an enum index written before the engine's fix — pins this against the engine's real
  sentences (`tme9-golden-README.md`).
- **An old folder does not heal by the fix.** The fix is forward-consistent: a folder whose enum
  index the engine built before it keeps its layout, and the records it holds keep being refused.
  On a copy of a 150-task folder of that age, 145 records were unwritable — all 143 old `DONE`
  ones and two `OPEN` ones — while every record written afterwards went through. Reads stay right
  (`list`, the dashboard, `-s`) and say so with a warning; the way out is to rebuild the folder
  from its records, which `recipe` describes: projects with their descriptions, tags with their
  colors, then the tasks from `list --json`. Done on that copy, it lost nothing but the
  timestamps, and every one of the 150 records was writable after.

## The sources

```
taskmgr/
├── Main.java              the entry point: the exit status, the writers, System.exit
├── cli/                   the parser, the commands, the text tables, the shell, the schema,
│                          what `version` says about the engine
├── core/                  TaskManager (one operation — one transaction), the filter and the sort,
│                          the dashboard, the inspection and the parity, the exceptions
├── json/                  a small JSON module: the writer and a strict parser
├── gui/                   the window: the screens, the tables, the editor dialog
└── model/                 Task, Project, Tag, TaskStatus — the entities
```

The application code depends on the engine alone and logs through SLF4J; logback is a runtime
dependency configured by `logback.xml`.

## Tests

```bash
mvn -f examples/task-manager/pom.xml test
```

234 tests, on the real engine, in temporary folders. Beyond the unit tests of the parser, the
JSON module and the forms:

- `TaskManagerSoakTest` — 16 seeds × 250 random commands over a folder reopened after every
  command, each command followed by a comparison of the storage with a mirror: the records, the
  project collections, the status index, the filters, the dashboard.
- `CliFlowsTest` — the command flows the engine tripped on, one process-like open per command.
- `CliProcessTest` — the application as a real process: the environment variables, the help
  through a pipe, the home folder that read-only commands do not create, and that a warning and
  a refused write are one line each on the error stream — the log keeps their trace.
- `CliListTest`, `CliBulkEditTest`, `CliReopenMergeTest` — a page that knows its size, the
  search over the title and the description, an edit of many tasks in one transaction, the merge
  of two tags.
- `CliInspectParityTest`, `CliZombieTest`, `TaskManagerIndexGapTest` — a folder damaged by hand
  (a record edited behind the index, a tree deleted) against `inspect`; a write to a record the
  index does not reach: refused, retried on a reopened storage, then named `INDEX_GAP`.
  `CliZombieTest` runs on a golden folder written before the engine's enum-index fix
  (`src/test/resources/tme9-golden`, see the README next to it).
- `VersionTest` — the engine of a shaded jar compared with a build: the same classes, another
  build, a class missing.
- `ScreensTest` — the screens built without a display, over a real storage.

## License

Apache-2.0 — the project's [LICENSE](../../LICENSE).
