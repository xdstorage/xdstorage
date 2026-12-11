---
title: "[2.3.0][DBSHELL] The interactive shell over one open storage — open/status/classes/find/get/count/export/verify/backup plus the gated edit, the sqlite3-cli analog"
labels: [2.3.0-train, tools, feature]
status: done (2026-12-11, main): XdShell LANDED as `xdstorage shell [<folder>] [--write]` in
tools/xdstorage-tools (the owner's placement: a tools verb, the engine untouched, zero new
artifacts). The commands: open/close/status, classes/schema (off MODEL.yaml, no classpath),
find/get/count/export (the entity classes on the classpath, the seek through the DECLARED
index whose first field matches — the loud refusal naming the declared ones otherwise),
verify/backup in-session, edit behind --write (the scalar fields through the engine — the
indexes/FK trees/journal stay maintained). The read-only default = the boundary honesty.
The craft lessons inside: the runtime wrappers SHADOW the model fields (read via the
getters, write via the setters — the model Field objects read the never-set parent slots),
the lazy references print <unreadable> honestly (the hydration = the application's
contract), one unreadable field never aborts the record. The up-arrow history + the tab
completion = the follow-up (v1 = the line REPL + `history`; JLine = the explicit decision
the owner makes). Gates: the tools suite 33/0f/0e (4 shell pins: the read commands, the
--write gate + the fragment truth, the guards, the session survival); the live session on
the copy of the board base: find status=DONE = 151 via by_status, count OPEN = 13, get
Task 146, backup = the self-contained copy, verify clean.
---

gap: the tools are scriptable but not interactive —
docs/EXPERIENCE-DIRECT.md, docs/EXPERIENCE-TOOLS.md)

## Summary

The sqlite3 CLI is a third of SQLite's adoption story: open a file, poke it,
query it, edit it — in one session. The tools today are one-shot commands
(one JVM per action). Ask: `xdstorage shell <folder>` — the interactive
session (the JLine-style REPL over ONE open storage):

- `open <folder>` / `close` / `status` (the path, the lock holder, the version);
- `classes` / `schema <Class>` (the MODEL.yaml-driven inventory);
- `find <Class> <field>=<value>` / `get <Class> <id>` — the indexed lookups
  printed as the readable records;
- `count <Class> [where]` — the counts;
- `export <Class>` / `verify` / `backup <path>` — the operations in-session;
- `edit <Class> <id> <field>=<value>` — the ONE sanctioned write path (through
  the engine — the indexes/the FK trees/the journal stay maintained);
- the up-arrow history, the tab completion on the class/index names.

The read commands in a read-only mode by default (`--write` unlocks `edit`) —
the direct-experience boundary honesty (the hands read, the engine writes)
encoded into the tool itself.

## Placement (the owner's word, 2026-12-11): a tools command, the engine untouched

`shell` = a NEW VERB in the EXISTING `tools/xdstorage-tools` module — wired into
`XdToolsCli` beside `inspect`/`describe`/`export-data`/`migrate`/`compact`/
`index-ops`. ZERO new artifacts: no new module, no new jar, no pom. The engine
(library) stays untouched — the today's direct-driver probe proved the whole
command set is reachable through the PUBLIC API (the open, the indexed count/
search, the explain, the lazy walk, the write+commit); if an implementation
discovers an API hole (e.g. the reference-hydration convenience), each engine
change is argued SEPARATELY in this task, never "along the way". The sqlite3
analogy holds for the packaging too: the sqlite3 client is NOT inside libsqlite —
the REPL belongs to the ops jar, not to the library every consumer depends on.
The sibling commands become in-session verbs for free (verify/backup/compact
inside the one open session — no new JVM starts).

## Why

The direct experience (EXPERIENCE-DIRECT) showed the raw folder work is
grep-driven and read-only-by-discipline; the shell turns that discipline into
the tooling: the one session = the one open storage = the fast poke around
without the 1.5-s JVM starts and without the hand-edits temptation.

## Effort

1–2 sessions: the commands = the existing tools' internals wired into the
REPL loop; the completion off the MODEL.yaml metadata.

## References

- docs/EXPERIENCE-DIRECT.md — the direct experience (the gap's origin);
- docs/EXPERIENCE-TOOLS.md — the command internals to reuse.
