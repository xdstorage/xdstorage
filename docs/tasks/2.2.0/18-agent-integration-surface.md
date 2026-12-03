---
title: "[2.2.0][AGENT] Agent-integration surface: the agent memory store positioning, JSON output, read-only inspection"
labels: [2.2.0-train, P2, engine, docs, feature]
status: done (2026-12-03, the agent line: the layout (a) per the design round 1262232 — the facade package io.github.xdstorage.agent + the tools CLI module; the surface landed 475ae82 + ba7534e-era gates; the pins 6/6; the docs landed)
---

## Summary

Codify the strongest new positioning direction from the PRODUCT_REVIEW: **XdStorage as
the embedded memory/state store for AI agents** (PRODUCT_REVIEW §3.3: *"the agent's
native world — a file is the universal interface"*). Ship the small API surface the
review names and write the positioning down: (a) a JSON query-output helper (the search
engine returns POJOs — agents want JSON), (b) the read-only folder-inspection entry point
shared with the tools CLI, (c) the "agent memory store" use-case documented as a first-class
story (GUIDE + landing mention + the decision guide's good-fits list).

## Why

The review's §3 alignment table is the strongest product-market fit statement the project
has: files are the agent's universal interface, YAML is agent-parseable, ACID + triggers
+ FK are the constraints an agent needs, `cp -r` is the backup, `verify` is the checksum
— and no alternative in the class combines them. The gap table (§3.2) is small and
shippable: a JSON serialization of query results, a folder-inspection entry point that
does not require the engine's lifecycle, and the documented story.

## Scope

1. **JSON output helper**: `XdStorageJson.toJson(Collection<T>)` / `fromJson(...)` over
   the search/load results (a thin, dependency-free JSON writer/reader over the existing
   simple-type model — no new dependencies; the entity fields are simple types +
   nested POJOs the model already serializes). The agent's tool reads the JSON, writes
   YAML-backed state, and the engine's ACID/MVCC guarantees hold underneath.
2. **Read-only inspection**: the static folder-reader entry point (shared with task 16's
   `inspect` core): counts, format marker, per-class entry lists — WITHOUT opening the
   engine (no locks taken, no writes) — so an agent can survey a folder from another
   process or a snapshot.
3. **The documented story**: GUIDE § "XdStorage as an agent memory store" (the use case:
   agent working memory / tool history / conversation state — all ACID, all queryable,
   `cp -r`-backupable); DECISION-GUIDE § good-fits gains the agent-workspace row; the
   landing page's capability list gains the line.
4. The `explain()` + `verify()` surfaces documented from the agent's perspective (the
   review §3.1 rows — the agent chooses plans and checks integrity).

## Out of scope

An MCP server, a network protocol, a vector store, embeddings — the review's §3.3 is
explicit: NOT a replacement for relational stores or vector DBs; the SQL layer stays out
of scope (MASTER-PLAN §4 — the criteria engine is the query surface).

## Acceptance criteria

- [ ] JSON round-trip: search/load results → JSON → parse → equals; the simple-type +
      nested-POJO model covered (pinned tests).
- [ ] The inspection entry point answers without opening the engine (pinned test on a
      snapshot copy).
- [ ] GUIDE + landing + DECISION-GUIDE carry the agent-memory-store story with the
      honest boundaries (§3.3's "not a vector store" line included).
- [ ] Full suite green ×2; zero new dependencies.

Estimate: ~1–2 sessions (the helper is thin; the docs are the point).

## References

- PRODUCT_REVIEW.md §3 (the alignment table + the agent gaps), §5.1 (the good-fits rows)
- MASTER-PLAN Step 4 (where this positioning item lands), task 26 (verify — the shared core)

## THE DESIGN ROUND: THE AGENT-LINE LAYOUT (2026-12-03 — the STOP-POINT note; the implementation gated on the maintainer's word)

This note decides the layout for the WHOLE agent line (18 + 16 + 37 + 19) and answers
the positioning questions. THE HARD RULE (the maintainer's word, 2026-12-03): the core
interfaces (IXdStorage / IXdFileStorage / XdStorageProvider) DO NOT GROW — the agent
surface is a SEPARATE unit. The inventory confirms the rule is cheap: IXdStorage carries
the tx/query surface, IXdFileStorage the CRUD/search/backup surface, XdStorageProvider
the static verify/newOrGet/version trio — everything the agent line needs (verify(),
the folder walk, the simple-type model, StoragePaths, XdStorageVerifyReport) already
exists as PUBLIC entry points; the line COMPOSES them, it does not extend them.

### 1. The layout verdict: (a) a facade package in the main jar + a main-class CLI; (b) the module = the documented extraction path

| candidate | the gate/CI coverage | the packaging | the jar purity | the 2.2.0 cost |
|---|---|---|---|---|
| **(a) `io.github.xdstorage.agent.*` in the main jar + `io.github.xdstorage.tools.XdToolsCli` main-class** | automatic (the main gate, checkstyle fail-fast, doc-contract, CI) | automatic (ships with the artifact; the CLI = `java -cp xdstorage.jar io.github.xdstorage.tools.XdToolsCli …`) | the package-level separation; +~20 KB of the agent classes on a ~1.7 MB jar; ZERO new dependencies | ~1 session |
| (b) a `tools/xdstorage-agent` module | manual (tools/ = separate builds outside the root reactor — the root pom has no `<modules>`; the codegen-plugin precedent builds alone; the CI/checkstyle wiring = new work) | its own artifact; the publication question (Central or not) = a release-time decision | absolute | +1–2 sessions of the build/CI/packaging work before any feature code |

**VERDICT: (a).** The RC is close; (a) ships the whole line under the existing gates
with zero packaging work; the hard rule holds (the interfaces untouched, the surface =
a new package namespace). **The extraction path to (b) is documented and trivial later**
(the package → the module, the codegen-plugin precedent) — IF the agent surface grows
in 2.3.0+, the extraction happens then, with the features already written.

### 2. The read-only contract (the center of the design)

- **The inspection is LOCK-FREE and WRITE-FREE by construction**: it is the verifier's
  model — a tokenizer-level folder walk (XdStorageFolderVerifier is the proven
  precedent; StoragePaths for the portability). No engine open, no folder lock (the
  Windows mandatory-lock conflict with a live application dissolves), no file created
  or modified. THE PIN: the inspection of a folder answers correctly and the folder is
  byte-identical after (the no-file-touched pin, a snapshot walk + the before/after
  tree hash).
- **The write path is absent BY STRUCTURE**: the read-only surface has no write methods;
  an agent writes through the normal embedded open (the application's decision, gated
  by the trust boundary below). There is no "read-only mode" to enforce — there is
  simply no write API on this surface.
- **The torn-reads honesty (documented, not solved):** inspecting a LIVE folder races
  the writer's appends. The contract: inspect a CLOSED folder or a snapshot copy —
  and after PORTREL a `cp -r` copy is self-contained and safe to inspect anywhere
  (the story the agent docs tell). A live-folder inspection is best-effort (the torn
  files report as the verifier's findings, never as errors thrown at the agent).

### 3. The trust boundary (task 37 rides here)

- **The inspection needs NO gate: it instantiates NOTHING** — the tokenizer-level walk
  never runs `newInstance`; an agent can survey an attacker-crafted folder and get
  findings, not code execution. This is a security FEATURE of the read-only surface.
- **The WRITE/open path gets the whitelist gate (task 37's scope)**: at the engine's
  reader instantiation sites — the default = the registered classes only
  (XdStorageClassMetadataRegistry), the loud refusal WITH the offending class name
  (the task-02 posture), the opt-out = `XdStorageConfig.allowForeignClasses(true)` for
  the deliberate foreign-folder reads. The pins: a foreign-class folder reads LOUDLY
  (red-before on today's tree), the legitimate reopen estate green.

### 4. The JSON shape

- `XdAgentJson.toJson(Object)` / `toJson(Collection)` — a dependency-free writer over
  the simple-type model (the same field walk the YAML writer uses; the nested POJOs
  recurse). `fromJson` for the round-trip pin. The golden JSON fixtures pin the SHAPE
  (the field order, the null handling, the nested form) — a form change = a visible
  diff.
- The inspection answers as JSON too (the folder survey: the marker, the per-class
  counts, the verdict) — the agent-parseable form of verify()'s report.

### 5. The CLI shape (task 16)

`io.github.xdstorage.tools.XdToolsCli` — the subcommands over the SAME building blocks:
`verify <folder>` (XdStorageProvider.verify), `inspect <folder>` (the read-only walk),
`export-json <folder> <out>` (the survey + the entity export), `backup <src> <dest>`
(backupTo), `migrate` (the structure-update recipe, dry-run first), `recipe <folder>`
(19). The output: `--json` for the agents/pipelines; the exit codes 0 = clean,
1 = findings, 2 = usage error. The packaging = the Main-Class-less plain jar (the
documented `java -cp` invocation); the shaded tools jar = the documented follow-up
(the 2.3.0 candidate with the module extraction).

### 6. The recovery recipe (task 19)

`recipe <folder>` = the findings→steps mapping over XdStorageVerifyReport (every
task-23 matrix corruption class → the concrete steps: which flag opens it, what to
back up first, what NOT to do). **The scope cut for 2.2.0: the recipe OUTPUT only —
the `recover --execute` safe-subset automation = the follow-up** (the execution touches
the same machinery task 23 rejected automating inside the engine; the recipe-as-plan is
the honest 2.2.0 increment; EMBEDDING's prose steps gain the tool mapping).

### 7. The positioning decisions (recorded, not implemented)

- **09 server-mode: NOT answered by the agent surface.** The agents run the engine
  in-process (the embedded contract) or through the CLI; no network protocol ships.
  The server-mode feasibility task stays its own decision.
- **20 cross-process: NOT answered.** The single-writer contract stays; the agents
  inspect via the CLI/read-only surface, write via the embedded app. The cross-process
  writing stays out.
- 48/22/24/25 — outside this line (the durability/read-snapshot/perf items, landed or
  scheduled elsewhere).
- FP-9: the agent line deliberately does NOT depend on the binary format (the readable
  YAML story IS the agent positioning; the FP-9 gate GO stays the 2.3.0+ candidate —
  the two directions coexist: the readable agent surface now, the binary perf store
  later, different deployment profiles).

### 8. The phases (on the maintainer's word)

- **Phase 2 = 37 TRUSTBDY** (the gate first — the surface depends on it): the reader
  whitelist + the opt-out + the pins.
- **Phase 3 = 18 AGENT-SURFACE**: the inspection walk (the no-file-touched pin), the
  JSON writer (the golden fixtures), the facade.
- **Phase 4 = 16 TOOLS-CLI**: the main-class subcommands, --json, the exit codes.
- **Phase 5 = 19 RECOVERY-RECIPE**: the findings→steps mapping + the CLI `recipe`.
- **Phase 6 = the docs/sync**: GUIDE § "XdStorage as an agent memory store" (the
  honest §3.3 boundaries: not a vector store, not SQL), DECISION-GUIDE's good-fits row,
  the landing line, EMBEDDING § Tooling, CHANGELOG §Added, the train rows 18/16/37/19,
  the MASTER-PLAN item.

## STATUS (2026-12-03, closed)

The layout round (1262232) → the maintainer's word → the implementation. The surface:
`XdAgentStore.inspect/recipe/toJson/fromJson` + `XdAgentJson` (the dependency-free
writer/reader; the golden SHAPE pinned by the exact fixture string) — in the main jar,
`io.github.xdstorage.agent`. The pins (XdStorageAgentSurfacePinTest 6/6): the
no-file-touched inspection (the tree fingerprint before/after — byte-identical), the
per-class counts, the golden shape, the round-trip, the recipe on the damaged copy,
the legacy-migration naming. The docs: GUIDE § XdStorage as an agent memory store (the
honest boundaries: not a vector store), DECISION-GUIDE the good-fits row, EMBEDDING
§ Tooling, the landing line. THE POSITIONING DECISIONS recorded in the design round:
09 server-mode and 20 cross-process — NOT answered by this surface (the in-process +
CLI usage); FP-9 coexists (the readable agent surface now, the binary perf store
later).
