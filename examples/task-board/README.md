# XdStorage Task Board

A task board built on [XdStorage](../../README.md), the embedded object store for Java: the tasks
lined up by priority, and the links between them drawn as arrows.

![The board: five lines by priority, the tasks as cards, the links as arrows](docs/board.png)

It is the [task manager](../task-manager/README.md) grown a board. The application started as a
copy of that example, and every command of it is here with the same contract — the same options,
the same JSON, the same exit statuses, the same test suite (grown with the board's own tests) — plus four commands:

| Command | What it does |
|---|---|
| `link FROM TO [-k KIND]` | Link two tasks: FROM blocks TO (the default) or relates to it. A circle of blocking is refused |
| `unlink FROM TO` | Remove the link FROM holds to TO |
| `links [ID…]` | The links between tasks — every one, or the ones that touch the given tasks |
| `board [--by priority\|project\|status] [filters of `list`] [--image FILE]` | The board: the tasks lined up and the links between the lined-up tasks — as text, as JSON, or drawn into a PNG |

One application, three ways in:

- **the CLI** — one command per process, text for people or one JSON document for programs;
- **the shell** — the same commands typed in a terminal, or piped as a batch;
- **the window** — Swing: the board and four more screens.

## Contents

- [Build and run](#build-and-run)
- [The board](#the-board)
- [Links between tasks](#links-between-tasks)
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

mvn -f examples/task-board/pom.xml package     # runs the tests, then builds target/task-board.jar
./examples/task-board/task-board.sh help       # runs the jar; builds it first when it is missing
./examples/task-board/task-board.sh gui        # the window, the board first
java -jar examples/task-board/target/task-board.jar board --image board.png   # no display needed
```

Needs JDK 17+. The jar is self-contained (the engine is shaded in), so it runs from any folder.
The wrapper classes of the entities are generated **at build time** by the engine's codegen
plugin: nothing is compiled at run time.

| What | Where |
|---|---|
| the data folder | `--data DIR`, else `$TASK_BOARD_DATA`, else `storage/` under the application's home |
| the application's home | `$TASK_BOARD_HOME`, else `~/.task-board` |
| the log | `logs/task-board.log` under the home |

A data folder of the task manager does **not** open here: its records name that application's
classes (`taskmgr.model.Task`), and the engine refuses a class the opening application does not
declare. Create the tasks here; `add --input -` takes a JSON array for a whole backlog.

The rules of the folder are those of the [task manager](../task-manager/README.md#the-data-folder-and-the-home):
one writer at a time (the window holds the folder), ids come in blocks per process, and `inspect`
looks from outside without opening the storage.

## The board

One line per priority — `P1` on top — and every task stands as a card on the line of its priority,
by due date inside the line: the overdue first, the tasks without a due date last.

![The same board lined up by project](docs/board-by-project.png)

On a card: the id and the title, the status, the due date (`4d overdue` in red), the priority, the
project and the tags, and how many links the task holds (`→ 2`) and how many point at it (`← 1`).
A task that waits for a task that is not done carries a red strip and the word `blocked`.

`--by` changes what makes a line:

| `--by` | The lines |
|---|---|
| `priority` (the default) | `P1` … `P5`, the empty ones too |
| `project` | one per project by name, a last one for the tasks of no project |
| `status` | draft, open, in progress, done |

The filters are those of `list` (`--project`, `--status`, `--open`, `--tag`, `--due`, `--query`, …).
A link is listed and drawn only between two tasks that are **both** on the board — an arrow to a
hidden task would point at nothing; the tasks keep their `links` in JSON, so what a link points at
outside the board can still be read.

```bash
task-board board                                  # the board as text
task-board board --open --json                    # what a program reads
task-board board --by project --image board.png   # the picture, without a display
```

## Links between tasks

A link is stored on the task it starts from and names the task it points to:

- **`blocks`** — the task holding the link must be done before the task it points to can start.
  A task is `blocked` while a task that is not done blocks it. A link that would make a circle of
  blocking is refused (`CONFLICT`, exit status 3).
- **`relates`** — related work: a reference, neither task blocks the other.

```bash
task-board link 7 12                    # 7 blocks 12
task-board link 7 15 --kind relates     # 7 relates to 15
task-board links 7                      # the links that touch 7, in both directions
task-board unlink 7 12
```

Two tasks are linked at most once: linking them again changes what the link means. A task cannot
be linked to itself. Deleting a task removes every link to it in the same transaction.

## Commands

The commands of the task manager are all here — `add`, `edit`, `list`, `show`, `done`, `rm`,
`project add|list|rename|rm`, `tag add|list|rename|rm`, `dashboard`, `inspect`, `recipe`, `schema`,
`shell`, `gui`, `help`, `version` — with the same options and the same JSON
([what each does](../task-manager/README.md#commands)), spelled `task-board` here. The four
commands of the board and the links are above; `task-board schema` prints the whole contract.

## For programs and agents

Everything the [task manager promises](../task-manager/README.md#for-programs-and-agents) holds:
one JSON document per command, the exit status is the code, `schema` is the contract. What is
added:

**A task carries its links** — the last field of every task in every answer:

```json
{"id":7,"title":"Fix the build","status":"OPEN","priority":1,"dueDate":"2026-12-09",
 "project":{"id":1,"name":"Engine"},"tags":[{"id":1,"name":"bug","color":null}],
 "links":[{"to":12,"kind":"blocks"},{"to":15,"kind":"relates"}]}
```

**`links`** answers an array of `{from, to, kind}`; **`unlink`** answers
`{"unlinked": {"from": 7, "to": 12, "kind": "blocks"}}`.

**`board`** answers the board:

```json
{"ok":true,"command":"board","data":{
  "by":"priority","today":"2026-12-07",
  "lines":[{"key":"P1","title":"Priority 1 — the highest","tasks":[task, …]},
           {"key":"P2","title":"Priority 2","tasks":[task, …]}, …],
  "links":[{"from":7,"to":12,"kind":"blocks"}, …],
  "blocked":[12]}}
```

`blocked` names the tasks on the board that wait for a task that is not done — counted over every
task, the hidden ones too. With `--image FILE` the answer is
`{"image":"/abs/board.png","by":"priority","tasks":9,"links":7}` instead.

The exit statuses are the task manager's; two meanings grew:

| Exit | `error.code` | When |
|---:|---|---|
| 2 | `NOT_FOUND` | … or no such link (`unlink` of a link that is not there) |
| 3 | `CONFLICT` | … or a `blocks` link would make a circle |

Start here:

```bash
task-board schema
task-board project add Engine --json
task-board add --input - --json <<END
[{"title":"Fix the enum index order","project":"Engine","priority":1,"dueDate":"+2d"},
 {"title":"Release 2.3.0","project":"Engine","priority":1,"dueDate":"+9d"}]
END
task-board link 1 101 --json
task-board board --json
```

## The window

```bash
task-board gui [--data DIR]
```

Five screens — **Board**, Tasks, Dashboard, Projects, Tags — over one open storage; the window
opens on the board.

The window is as wide as half of the screen — from 1280 to 1920 pixels, four to six cards in a
row — and as high as the five lines of one row of cards each need, so that such a board is seen
whole; a second row on a line scrolls. A small screen gives what it has.

- A click on a card selects the task: its links are drawn thick — over a card they pass behind as
  a light band, so the card stays readable — and named where the name covers no card; the line
  under the board says what it links to and what links to it.
- A double-click opens the editor.
- A card dragged onto another line moves its task to that line — while the lines are priorities.
  With `Lines by: project` or `status` a drag changes nothing: the line follows the task, not the
  other way round.
- **New**, **Edit**, **Done**, **Delete** work on the selected task. **Link…** asks for a kind and
  task ids; **Unlink…** for a task id. A wrong answer reopens the dialog with what is wrong.
- The filters and the search narrow the board as they narrow the list.

The window holds the folder while it is open; every command that opens the storage — `board` and
`board --image` too — answers `IN_USE` then. `inspect` works regardless.

## How it uses the engine

The model of the [task manager](../task-manager/README.md#how-it-uses-the-engine), and one thing
of its own:

- **Links are ids inside the task.** `Task.links` is a list of `{taskId, kind}` stored in the
  task's own record — the same choice the tags made by name. There is no second foreign-key
  relation in the storage: the project relation stays the only one, and `Task.status` the only
  indexed field. The price is that the application keeps the links in step itself: `delete`
  removes the links to the deleted tasks from every other task in the same transaction, and a
  board is built by reading the tasks (an application of this size reads them all anyway).
- **One change — one transaction.** `link` of several tasks is one transaction, `rm` of tasks that
  others link to is one, and every refusal — a missing task, a circle of blocking — is decided
  before the first write.
- **Ready snapshots.** What the storage loads carries ids in its references; the service loads
  what a command needs inside its transaction and hands out complete objects.

## The sources

```
taskboard/
├── Main.java              the entry point: the exit status, the writers, System.exit
├── cli/                   the parser, the commands, the text tables, the shell, the schema
├── core/                  TaskManager (one operation — one transaction), the links, the board
│                          model, the filter and the sort, the dashboard, the inspection
├── json/                  a small JSON module: the writer and a strict parser
├── gui/                   BoardPanel, BoardCanvas, BoardLayout and BoardPainter (the board),
│                          BoardImage (the picture file), the four screens of the task manager
└── model/                 Task, TaskLink, TaskLinkKind, Project, Tag, TaskStatus
```

The board is drawn in three layers: `BoardLayout` says where the lines and the cards stand (pure
geometry, tested without a display), `BoardPainter` draws a layout into any `Graphics2D`, and
`BoardCanvas` is the Swing component that handles the mouse. `BoardImage` paints the same picture
into a file, so `board --image` shows what the window shows.

## Tests

```bash
mvn -f examples/task-board/pom.xml test
```

219 tests, on the real engine, in temporary folders: the 185 of the task manager and 34 of the
board, the links and the window.

- `TaskManagerLinkTest` — the links on the real engine: what survives a reopen, what is refused,
  that a refused link writes nothing, that deleting a task removes the links to it; the lines of
  the board and what is blocked.
- `CliBoardTest` — `link`, `unlink`, `links`, `board`: the JSON, the text, the exit statuses, the
  image file, the help and the schema, the shell as a batch.
- `BoardPanelTest` — the board without a display: where the cards stand, what is painted, what a
  click and a drag do, the panel's filters.
- `MainWindowTest` — the window without a display: the rule for its size, and that the five lines
  of one row of cards fit what it gives the board.

The board was checked by its headless renderings (`board --image`), and the content of the window
by `MainWindowTest`, which builds and lays it out without a display. Neither was looked at on a
live display: how it feels to drag a card is the maintainer's to judge.

## License

Apache-2.0 — the project's [LICENSE](../../LICENSE).
