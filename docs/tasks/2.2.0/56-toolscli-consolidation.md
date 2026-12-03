---
title: "[2.2.0][TOOLSCLI] One CLI entry point: every console tool becomes an XdToolsCli subcommand — the uniform contract, the main-jar slim-down"
labels: [2.2.0-train, P2, platform, chore]
status: done (2026-12/03: the contract table → the moves → the slim-down → the shaded jar; GenerateWrappers stays in the main jar (the JRE flow scope amendment); the gates 1876/0f/0e/7sk ×3)
---

## Summary

The console-tool surface is organized chaos: **six main-classes across three
locations** — XdToolsCli (the agent-designed subcommand router in
`tools/xdstorage-tools`: verify/inspect/export-json/backup/recipe, --json, exits
0/1/2) versus FOUR single-purpose mains in the MAIN jar (XdStorageSchemaDiff,
XdStorageMigrate, GenerateWrappers, Compact), plus the dev-only FixtureGenerator and
the codegen maven-plugin module. Each piece is internally fine; the composition is
not: **no discovery** (XdToolsCli's help knows nothing of the other four), **divergent
exit semantics** (`exit 1` = «wrong call» in GenerateWrappers/Compact but «actionable
findings» in XdToolsCli/SchemaDiff/Migrate), **three classpath recipes** (the tools
module needs its own jar + the engine; the main-jar tools need `<jar + deps>`, and
SchemaDiff sometimes also the application's classes), **half-parseable output** (--json
in half the surface).

## Why

- The AI-agent direction (the maintainer, 2026-12-03): agents thrive on ONE entry
  point with subcommands, a uniform machine-readable contract and predictable exit
  codes — the git/docker shape. Today an agent must memorize 5 class names, 3
  classpath recipes and 3 exit-semantics dialects.
- The main jar currently SHIPS the four console tools (Compact prints to System.err
  under a suppression) — console I/O in the library jar is exactly what the
  System.out/err ban keeps out; the tools belong in the standalone tools module (the
  task-16/agent-line precedent).

## Scope

1. **The contract spec first** (a table in this task, then the pins): the uniform
   exit codes — 0 = success/no-work; 1 = actionable findings/differences/dry-run
   work; 2 = usage error; 3 = storage/generation failure; --json for every
   subcommand with structured output. Per-subcommand mapping recorded (compact and
   generate-wrappers get REMAPPED: their «1 = usage» becomes 2; disclosed).
2. **The moves**: `migrate`, `schema-diff`, `compact`, `generate-wrappers` become
   XdToolsCli subcommands in `tools/xdstorage-tools`; the four classes LEAVE the main
   jar (disclosed §Changed — the dev-facing entry points change; the engine code they
   call stays). SchemaDiff/Migrate keep their testable `run(args, out, err)` shape.
   Verify the codegen maven-plugin calls the GENERATOR internals, not the
   GenerateWrappers main-class.
3. **The main-jar slim-down**: EMBEDDING/GUIDE/BENCHMARKS invocations updated
   (GenerateWrappers ×2, SchemaDiff ×3, Migrate ×1 — the docs pass); the
   suppressions.xml Compact entry cleaned (the file left the jar).
4. **The shaded jar** (the recorded agent-line follow-up, closes here): the shade
   plugin in `tools/xdstorage-tools`, Main-Class = XdToolsCli — `java -jar
   xdstorage-tools.jar <cmd>` works end-to-end (the agent's one command; the
   dependency set respects the enforcer bans — no log4j bindings shaded in).
5. **The pins**: per-subcommand exit-code + --json shape tests; the `--help` catalog
   lists every subcommand; the EMBEDDING § Tooling rewritten to the one-entry story.
6. FixtureGenerator (dev-only) and the maven plugin stay as they are.

## Out of scope

The recover `--execute` (the recorded follow-up); the module extraction into a
separate repository; any new tool functionality (this task reorganizes, adds nothing);
the plugin's publishing.

## Acceptance criteria

- [ ] `XdToolsCli --help` = the full catalog (9 subcommands).
- [ ] The uniform exit contract pinned per subcommand (the test matrix).
- [ ] --json green on every structured subcommand (the golden shapes).
- [ ] The main jar carries zero console tools (grep-proof; the suppressions cleaned).
- [ ] `java -jar xdstorage-tools.jar verify <folder>` works end-to-end.
- [ ] The docs pass (EMBEDDING § Tooling rewritten; GUIDE/BENCHMARKS invocations).
- [ ] The full suite ×3 (the Maven lines) + doc-contract green.

Estimate: ~1–2 sessions.

## References

- The tools review (2026-12-03, the maintainer's «хаотически разбросано» concern):
  the inventory table and the exit-semantics divergence are recorded in the session
  report.
- Task 16 tools-cli (done — this task COMPLETES it: one entry point was 16's own
  acceptance), task 18 (the agent surface — the --json contract's origin), task 08
  (GenerateWrappers' origin).
- The shaded jar = the recorded agent-line follow-up.

## THE CONTRACT TABLE (ШАГ 1, 2026-12-03 — pinned BEFORE any code; the 9 subcommands of XdToolsCli)

The uniform exit contract: **0 = success/no work; 1 = actionable findings/differences/
dry-run work; 2 = usage error; 3 = storage/generation failure.** `--json` on every
subcommand with structured output. The storage name conventions: `tools-<cmd>-<nano>`
(the unique-per-run rule).

| # | subcommand | args | exit 0 | exit 1 | exit 2 | exit 3 | --json |
|---|---|---|---|---|---|---|---|
| 1 | `verify <folder>` | the folder | clean | findings (the list printed) | — | — | yes (the report) |
| 2 | `inspect <folder>` | the folder | clean | findings | — | — | yes (the survey) |
| 3 | `export-json <folder> <out>` | the folder, the out file | written | — | usage | — | — (the file IS json) |
| 4 | `backup <src> <dest>` | the src, the dest | copied | — | usage | the copy failure | no (the line output) |
| 5 | `recipe <folder>` | the folder | clean (no steps) | the steps exist | — | — | yes (the steps) |
| 6 | `migrate <folder> [--dry-run] …` | the folder, the flags | done (no work) | dry-run found work | usage | the storage failure | — (the plan: --json the follow-up) |
| 7 | `schema-diff <a> <b> [--json]` | two folders | no differences | differences | usage | the comparison failure | yes (the diff, existing) |
| 8 | `compact <folder> [name]` | the folder, the name | checkpointed | — | usage (REMAP from 1) | the storage failure (REMAP from 2) | — |
| 9 | `generate-wrappers <outdir> …` | the out dir, the sources | generated | — | usage (REMAP from 1) | the generation failure (REMAP from 2) | — |

**THE REMAPS (disclosed §Changed):** compact 1→2 (the usage), 2→3 (the failure);
generate-wrappers 1→2 (the usage), 2→3 (the failure). The legacy standalone main-classes
are REMOVED from the main jar — the documented invocation becomes `XdToolsCli <cmd>`.


## STATUS (2026-12-03, closed on feature/2.2.0-toolscli)

The contract table (above) landed FIRST, then the moves in order: schema-diff and
migrate (the native contracts, `run(args, out, err)` delegated), compact and
generate-wrappers (the uniform remap; `usage()` stopped exiting — the caller maps).
The maven-plugin confirmed calling the GENERATOR internals, not the GenerateWrappers
main-class. The main jar: grep-proof `public static void main` = 0; the suppressions
cleaned (Compact/Migrate/SchemaDiff/GenerateWrappers gone). The shaded jar: Main-Class
= XdToolsCli, the log4j/SLF4J bindings excluded (the enforcer bans respected), verified
end-to-end on a real filled folder (verify = 1 findings, inspect --json parseable,
recipe = the steps, --help = the 9-command catalog, noargs = 2).

**Gates:** the main suite (the slimmed jar) + the tools module tests (the contract pins
+ the migrated migrate test) — the counts in the final gate log.


## THE CLOSING GATES (2026-12/03)

**The main suite: 1876/0f/0e/7sk ×3 BUILD SUCCESS** (the count dropped 22: the tools
classes + their tests moved to the tools module; the stresses/doc-contract/properties
inside). **The tools module: 29/0f/0e** (the migrated migrate test + the contract
pins + the durability pins' entity copies). **The shaded jar end-to-end**: the --help
catalog lists all 9 subcommands; `java -jar xdstorage-tools-2.2.0.jar verify
<folder>` exit=1 on the genuinely damaged fill (the torn commit journal), --json
parseable, noargs = 2. The generate-wrappers subcommand on the real folder = exit 0.
