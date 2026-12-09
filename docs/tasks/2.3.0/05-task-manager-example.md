---
title: "[2.3.0][TMEXAMPLE] examples/task-manager — from the prototype to an application (the single-command CLI with JSON for agents, the shell, the window); the engine 2.2.0 findings the build produced — filed for the engine"
labels: [2.3.0-train, examples, engine, search, transactions]
status: done ("the application — done (2026-12-06, on feature/task-manager over main d049ffa); the engine findings — OPEN, § The findings")
---

## Summary

`examples/task-manager` was an uncommitted prototype with a wrong model of the engine's
foreign keys (8 of its 19 tests red). It is now an application a person or an agent can work
in: one command per process with text or one JSON document, a shell that reads a batch, a
Swing window; every change one transaction; built with the wrappers generated at build time.

Building it on the real engine produced eight findings about the engine 2.2.0. None of them
is fixed here — the engine was not touched. Each is stated below with its shape, so that the
owner of the engine can reproduce it; the scratch probes and their logs are handed over with
the build, outside the repository.

## What was delivered

- **The model.** `Task`, `Project`, `Tag`. One relation: `Project.tasks` (`@XdStorageAutoSave`)
  and `Task.parent` (`@XdStorageParentObject`). One search index: `Task.status` (`by_status`,
  EQUALS and IN over the enum). A task keeps its tags **by name** (`tagNames`), because of E1
  and E2 below; `getTags()` is a view the service fills in.
- **The service** (`taskmgr.core.TaskManager`): one operation — one transaction; what an
  operation returns is a complete object (the references are loaded inside the transaction);
  every refusal is decided before the first write, so no command reaches a commit veto.
- **The CLI**: 22 commands, `--json` on each, the exit status and the error code, `schema` as
  the machine-readable contract, `inspect` and `recipe` without the lock.
- **The window**: four screens, the filter row, the editor dialog; a failure is a dialog.
- **The build**: the codegen plugin generates the wrappers into `target/classes`; the shaded
  jar runs from any folder; no `gencode/` at run time.
- **The tests**: 185, on the real engine — among them a soak of 16 seeds × 250 random commands
  over a folder reopened after every command, compared with a mirror after each; the flows the
  engine tripped on; the application as a real process; the screens without a display.

## The findings

All on the engine 2.2.0 from `~/.m2`, YAML format, fragment size 128. E1–E4 were met with a
search index on the tags (`tag` on `name`) and on the projects (`proj` on `name`); E1 says
exactly which index did what.

**THE DISPOSITIONS (2026-12/06, the TMEFIX round — see 06-tme-findings-fix.md for the full
evidence)**: E1 and E2 = ONE root defect (the canonical-registry tree-stub poisoning; the
`Index: -1` signature — FIXED); E3 = FIXED (the rollback's index-state compensation); E4 =
FIXED (the veto aftermath's delete compensation); E5 = FIXED (the same-JVM verify names its
holder); E6 = FIXED (the scanner's loud signal reserved for data-shaped fields); E7 = FIXED
(the FK pair follows the parent move + the phantom waiter + the declaration-follow + the
stale-declaration self-heal the soak caught); E8 = EXCLUDED (the documented correct behavior).
**E9 (2026-12/07, [2.3.0/07](07-tme-open-index-gap.md) — the release blocker, FIXED on
fix/2.3.0-tme9)**: the `by_status` enum index lost the first-inserted entries after the
growth+reopen (the single-key EQUALS answered 3 of 5 — the union saw all 5, breaking the
71 parity; the dashboard undercounted 145/3). THE ROOT: the enum-key double order across
the reload — the ladders' natural-order fast path built the tree in the declaration
order and the reloaded tree navigated alphabetically; one tree, two orders. THE FIX: the
enum keys take the name-string order unconditionally in all four comparison ladders;
the 71 matrix gained the enum growth+reopen coverage cell it lacked. THE CLOSING PROOF:
the fresh re-population answers 147/142/5 [209,220,301,302,304]/5/147-5 — all the filed
numbers green; the old-folder caveat (the pre-fix-built folders keep the misordered
layout — re-populate or rebuild) recorded in 07 for the RC decision.

THE CLOSING PROOF EXECUTED: the example suite 185/0f/0e **with the `tag` and `proj` indexes
back** — CliFlowsTest 13/13 (the four red cells green) and the soak 16 × 250 green
(feature/task-manager 2d034c4, on the TMEFIX engine).

### E1 — a search index makes ordinary transactions fail, by the state the storage is in

The shape that isolates it (the delivered model plus one index put back):

| Index present | The commands, one process each | The result |
|---|---|---|
| `tag` | `tag add t` · `add A -t t` · `add B -t t,u` | the third fails: `java.lang.IndexOutOfBoundsException: Index: -1, Size: 1` |
| `tag` | `add A -t x` · `project add P` · `add B -p P -t y` | the third fails the same way |
| `tag` | `add A -t x` · `project add P` · `edit A --project P --add-tag new` | the third fails |
| `tag` | `project add P` · `add A -p P -t x,y` · `add B -p P -t y,z` | **all three commit** |
| `proj` | `project add P` · `add A -p P` | the second fails: `object with id 1 does not exists in index keys` |
| both | the thirteen flow pins | ten red |
| neither | the same thirteen, the soak, the command matrices | all green |

What the failing rows differ in — observations, not a rule that was isolated: the two first
ones create the trees of the project relation and insert a tag in the same transaction; the
third creates the tag index's trees
with a tag alone (`tag add t`) and dies at the first insert that comes with a task; the passing
row creates the relation's trees and the index's trees in one transaction, together with tasks.
The `by_status` index of the delivered model does not fail in any of these shapes.

The exception's place: `XdStorageBTreeNode.splitAndCreateNewRoot(XdStorageBTreeNode.java:1053)`,
`this.getKeys().get(t - 1)` with `getTree().getT() == 0` — the overflow check `keys.size() >= 2*t`
is always true on a tree without `t`. The engine's log (at DEBUG) names the road to it: for a
tree that has its root on disk,

```
infra instance XdStorageBTree#<tree> adopted from the canonical registry; parsed copy discarded
B+Tree <tree> created root (first key stored)
```

— the insert runs on an instance without the parsed state. It reproduces across processes
(one command per process), so it is not a same-JVM leftover alone.

*Reproduce*: put the index back (`@XdStorageObjectSearchIndex(indexName = "tag", indexFieldNames
= {"name"})` on `Tag`, the lookup by name through the index) and run `CliFlowsTest`: four of its
thirteen go red with the messages above; with the `proj` index instead, another six; with both,
ten; with neither, none.

*The application's answer*: no search index on the tags and the projects (a tracker has few;
the lookup by name reads them all). The price is a scan for each lookup by name.

### E2 — a second relation: a tag saved by the application cannot be attached through the cascade

The prototype's model: `Task.tags` an `@XdStorageAutoSave` collection of `Tag`, the back
reference on `@XdStorageParentObject`. With E1's indexes present (they were part of the model
then), a new tag saved by the application and then attached to a new task through the
collection fails the commit — `Index: -1`, or `object with id 1 does not exists in index keys`
— in most of the states a tracker goes through; and a transaction that creates the
foreign-key trees of one relation while it writes into another's (`add A -t x`, then
`project add P`, then `add B -p P -t y`) fails too. A tag saved **after** the tasks in the same
transaction committed in every state of that model that was measured.

Whether E2 is E1 wearing another coat was not isolated: the relation model was never built
without the indexes.

*Reproduce*: the reference jar and the raw matrix (`F11RawMatrixTest` on the reference classes)
are in the handover; the first command matrix against that jar fails ten of its sixteen cases.

*The application's answer*: tags by name, one relation.

### E3 — a rolled-back update or delete leaves the open instance without the index entry

Rename an object's indexed field and roll the transaction back: the object is back by id, with
its old value — and the old value is not found through the index any more. A delete and a
rollback: the same. Transactions that only read and end with a rollback do no harm. The files
are right: `verify()` answers OK, and a reopen serves the entry again.

```
S1 before            | all=1 byId=true idx('doc')=1
S1 after the rollback | all=1 byId=true idx('doc')=0
S1 after a reopen    | all=1 byId=true idx('doc')=1
```

*Reproduce*: `RollbackSearchProbeTest` (a class with one indexed string field).

*The application's answer*: after a failed transaction the service closes and reopens the
storage (`TaskManager.recover`).

### E4 — the aftermath of a commit veto lives in the process, not in the files

Delete an object another one's relation still refers to: the commit throws `Not all foreign
keys are deleted for relation class …#tags -> class …` (the designed veto), `rollback()`
returns normally. In the same process, from then on:

- the object is back by id, not through the index;
- `update` of that object throws `object with id 1 does not exists in index keys` — and so does
  `update` of an object of **another class that has the same id** (the project, id 1);
- fifteen seconds later, the same;
- a shutdown and a reopen **in the same JVM** do not repair it; after a second veto and another
  reopen the object is not found by id at all — while `verify()` after each shutdown answers
  OK.

```
A2 after the veto   | tag byId=true byIndex=0 | update(the tag)=THREW … does not exists in index keys
                    | update(the project)=THREW … does not exists in index keys
A5 after a reopen   | the same
B3 after a reopen   | tag byId=false | update(the project)=OK
```

A new process reads the folder right.

*Reproduce*: `VetoAftermathProbeTest`, sections A and B.

*The application's answer*: no command reaches a veto (every refusal is decided before the
first write — pinned in `TaskManagerTest`); the window's error dialog of a storage failure says
to start the application again when an error repeats.

### E5 — `verify()` answers WARNINGS on a folder a process has open

`XdStorageProvider.verify(folder)` on the folder of a storage open in the same JVM answers
WARNINGS; the same folder answers OK once the storage is shut down. From another process the
folder answers IN USE, as designed.

*The application's answer*: no verification on the open path; `inspect` prints what the engine
answers, with the verdict as it came.

### E6 — the scanner warns about a field of the engine itself

Once per process, on the standard error by default:

```
Field 'prewarmChinkGate' of class io.github.xdstorage.btree.XdStorageBTree has a getter
'getPrewarmChinkGate' but no matching setter 'setPrewarmChinkGate' — the field is DROPPED from
persistence (data loss on reload)!
```

*The application's answer*: the scanner's logger writes to the application's log file alone
(`logback.xml`) — a tool that warns on every run teaches its users to ignore the error stream.

### E7 — a foreign-key pair outlives the move

A task moved from project P to project Q keeps its pair with P; deleting the task is refused
(`Not all foreign keys are deleted for relation class …Project#tasks -> class …Task`) while P
gets no update in the same transaction. GUIDE § Foreign keys promises the opposite: "a
secondary-key entry is removed with the child's deletion, in the same transaction".

*The application's answer*: when tasks are deleted, every project is updated in the same
transaction (`updateEveryProject`).

### E8 — to know: the ids come in blocks per process

The first task of a process gets 1, the next process continues from 101, and so on: the engine
allocates a block of ids per class per storage open. Not a defect — a reader of the files who
expects consecutive numbers should know it.

## What was not done, and why

- ~~**The indexes on the tags and the projects are gone, not fixed.**~~ DONE (2026-12/06): the
  TMEFIX round fixed the root defect (E1 = E2 = the canonical-registry tree-stub poisoning),
  and `Tag`/`Project` took their `@XdStorageObjectSearchIndex` back (feature/task-manager
  2d034c4) — the suite is 185/0f/0e with the indexes on, CliFlowsTest 13/13, the soak green.
- **The window was checked on a real display, not by eye.** The start-up check on the delivered
  build: the window appears, the folder is locked while it is open, the close path exits 0. A
  scripted tour (a task typed in the dialog and saved by *Save*) ran on the build before the
  last three changes — the width of the editor's project list, the text of an error dialog, when
  the CLI starts its logging — and could not be repeated: the desktop session locked. Without a
  display, `WidgetsTest` covers what *Save* does on the delivered build. How the window looks is
  the maintainer's to judge.
- **The prototype's `data/` folder stays where it is** (unstaged): its records follow the model
  of E2 and do not read with the delivered one.

## Acceptance criteria

- [x] `mvn -f examples/task-manager/pom.xml test` — 185, green ×3.
- [x] The jar end to end, every check a separate process: the commands, the JSON, the exit
      codes, the environment variables, the lock, the shell as a batch, the read-only commands.
- [x] The command matrices on the jar (the flows of E1/E2): 16 + 29 cases, green.
- [x] The soak: 16 seeds × 250 commands, a mirror comparison after every one.
- [x] The window on a real display: the start-up check; the tour on the build before the last
      three changes (see above).
- [x] What is staged builds by itself: the index exported to a folder of its own — the suite
      and the end-to-end run, green.
- [x] The README of the example: the commands, the JSON contract, the exit codes, the section
      for agents, the build — every example run against the jar.
- [ ] The engine: E1–E7 — the owner's decision where each goes.
- [x] The commit, on the maintainer's word: the application, then the record.
