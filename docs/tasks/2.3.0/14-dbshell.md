---
title: "[2.3.0][DBSHELL] The interactive shell over one open storage — open/status/classes/find/get/count/export/verify/backup plus the gated edit, the sqlite3-cli analog"
labels: [2.3.0-train, tools, feature]
status: open (filed 2026-12-09 from the direct-experience gap: the tools are scriptable but not interactive — EXPERIENCE-DIRECT/EXPERIENCE-TOOLS)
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
