---
title: "[2.3.0][SHELLQL] The shell ergonomics round — the `use <Class>` session context, the command short forms (f/g/c), the generic where-language (= != < > <= >= ~ AND) with the honest seek/filter plan, and the full SHELL-GUIDE"
labels: [2.3.0-train, tools, feature, docs]
status: done (2026-12-11, main): the round LANDED — `use <Class>`/`use`/`use off` (the bare f/g/c/edit work against the …)
---

> done (2026-12-11, main): the round LANDED — `use <Class>`/`use`/`use off` (the bare f/g/c/edit
> work against the context; the explicit class overrides without changing it), the short forms
> f/g/c, the where-language: `= != < > <= >= ~` (the case-insensitive contains) joined by AND, the
> first indexed `=` = the B-tree seek, the rest = the client-side filters, the no-seekable case =
> the FULL SCAN said out loud (`plan: seek … + N filter(s)` / `plan: FULL SCAN …` — the honesty
> contract). `count <Class>` bare = the match-all count. docs/SHELL-GUIDE.md written (the owner +
> the agent audiences: the commands, the operators, the plan honesty, the edit gate, the classpath
> contract, the pipe-scripting recipes, the limitations); the docs swept (the README router row, the
> AGENTS-GUIDE catalog, the EXPERIENCE-TOOLS note, the CHANGELOG). The layering held: the where =
> base-agnostic; the is:/label: grammar stays at the application level. Pins: XdShellWhereTest ×4
> (the context, the AND seek+filter, the operators, the honest scan) + the updated XdShellTest.
> Gates: the tools suite 37/0f/0e; the live session on the task-manager demo base (the seek+filter,
> the full scan, the ~, the honest refusals). — «нам нужны алиасы и свой язык запросов»; the
> simple-name class aliases already existed, the round adds the context, the composition and the
> doc)


## Summary

The shell works, but every command names the class in full and the search answers one
equality. The round:

1. **`use <Class>`** — the session context: the class resolved once (the simple name or
   the FQCN), then `f status=DONE`, `g 1`, `c status=OPEN` work bare. `use` alone prints
   the context; `use off` clears it.
2. **The command short forms**: `f` = find, `g` = get, `c` = count.
3. **The where-language**: `field=value`, `field!=value`, `field<value`, `field>value`,
   `field<=value`, `field>=value`, `field~text` (the case-insensitive contains), joined
   by AND (the whitespace-separated predicates). **The honest plan**: the first `=`
   predicate whose field is the FIRST field of a declared index = the B-tree seek; every
   other predicate = the client-side filter; no seekable predicate = the full scan, said
   out loud in the reply.
4. **docs/SHELL-GUIDE.md** — the full guide: for the owner (how to work with a base) and
   for the agents (the contract, the exit semantics, the recipes). The layering is
   explicit: the shell's where-language = base-agnostic (any base); the GitHub-style
   grammar (`is:`/`label:`) stays at the application level (the board, the task manager).

## Acceptance

- [ ] `use Task` + the bare `f/g/c` work; `use` prints the context; the explicit class
      on one command overrides the context without changing it.
- [ ] The AND composition: the seek predicate + the client-side filters answer the same
      rows as the engine-equivalent check (the pin).
- [ ] Every operator works and is pinned; a non-comparable `<` refuses loudly.
- [ ] The plan line names the seek vs the full scan honestly.
- [ ] SHELL-GUIDE covers: the philosophy, the start, every command, the operators, the
      plan honesty, the edit gate, the classpath contract, the owner/agent recipes, the
      limitations.

Estimate: ~1 session.

## References

- docs/tasks/2.3.0/14-dbshell.md — the shell itself (done);
- docs/tasks/2.3.0/12-app-developer-asks.md — the application-level grammar (the
  deliberate layering: is:/label: stays in the apps);
- tools/xdstorage-tools/src/main/java/io/github/xdstorage/tools/XdShell.java — the surface.
