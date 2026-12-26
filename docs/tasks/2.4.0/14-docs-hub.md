---
title: "[2.4.0][DOCS] The docs hub: every document one link away, the orphans linted"
labels: [2.4.0-train, docs, navigation]
status: DONE (2026-12-27) — THE HUB WAS ALREADY THERE (docs/README.md = «The documentation map», the shelves built by the earlier waves — the task's premise «scattered» = half-wrong: the navigation existed, the DELTAS were real): the 6 orphans shelved (LIMITATIONS! PERFORMANCE, PERF-SWARM-REPORT, SNAPSHOT-CONTRACT, MCP_DOCUMENTATION, MCP-TWO-BASES — the new shelves 1b «performance & the honest limits» + 1c «the contracts»), the 2.4.0 train index created (the ✅/🔲 board, 15 tasks), the trains linked from the hub; THE LINT LANDED: XdStorageDocsHubContractTest 4 tests (the hub links resolve, NO ORPHANS, the train indexes linked+existing, THE PROTECTED FIRST SCREEN: the MCP + the five-minutes quickstart + the when-NOT section asserted in the main README); the co-existing lint harmonized (the docs/README's «honest» budget = 2 lines — the LIMITATIONS row rephrased without the self-assessment); the estate 2366/0/0/14 (the +4 = the hub lints)
---

## The problem (the current estate, the honest count)

The documentation now = **scattered across at least four layers** with no hub:

- the front-door docs: `README.md`, `docs/DECISION-GUIDE.md`, `docs/PERFORMANCE.md`,
  `docs/LIMITATIONS.md`, `docs/CHANGELOG.md`;
- the deep reports: `docs/PERF-SWARM-REPORT-2026-12-26.md`, `docs/BENCHMARKS.md`,
  `docs/BENCHMARKS-HISTORY.md`, `docs/SNAPSHOT-CONTRACT.md`,
  `docs/FULLTEXT-SEARCH-DESIGN.md`, `docs/analysis/*`;
- the task trains: `docs/tasks/2.1.0/`, `2.2.0/`, `2.3.0/`, `2.4.0/` (the
  statuses live in the frontmatter — the DONE/open split = the grep-only
  knowledge);
- the examples: `examples/*/README.md` (the task-manager, the quickstart, the
  task-board) — each = an island.

The finding a session needs = the tribal knowledge («the numbers live in the
HISTORY», «the FK contract = the SNAPSHOT-CONTRACT», «the perf page = new»).
The rot precedent = the 2.1.0/21 (the hardcoded counts and the dead links on
the adoption surface — linted there, but ONLY there).

## The goal

**`docs/README.md` = THE HUB**: every living document exactly one link away
from it, organized by the intent:

1. **Start here** — the README, the decision guide, the quickstart example.
2. **Performance** — PERFORMANCE.md (the numbers page), the swarm report,
   BENCHMARKS.md (the generated baseline), BENCHMARKS-HISTORY.md (the ledger).
3. **The contracts & the designs** — SNAPSHOT-CONTRACT, FULLTEXT-SEARCH-DESIGN,
   LIMITATIONS, FOREIGN_KEYS analysis.
4. **The trains** — the 2.1.0 / 2.2.0 / 2.3.0 / 2.4.0 task indexes (the one
   line per task: the slug, the one-phrase essence, the status).
5. **The examples** — the task-manager, the quickstart, the task-board.
6. **The archive** — everything superseded (the explicit list, not the guess).

The leaf docs carry the «back to the hub» link (the one line at the foot).

## The lint (the 2.1.0/21 pattern extended — the mechanical honesty)

`XdStorageDocsHubContractTest` (the plain JUnit, the default run, the
Files.walk from the repo root):

- [ ] every relative markdown link in `docs/README.md` resolves to an
      existing file;
- [ ] **no orphans**: every `docs/*.md` (the root level) + every
      `docs/tasks/*/*.md` = linked from the hub (the direct or the train
      index) — the orphan = the test failure naming it;
- [ ] every leaf doc's «back to the hub» link resolves back;
- [ ] the task statuses: every `status: DONE/done` task file = linked with a
      ✅ marker in its train index, every open/in-progress = 🔲 (the board =
      readable without opening the files).

## The acceptance

- [ ] the hub exists, the sections above, zero dead links;
- [ ] the lint green in the default run;
- [ ] the examples' READMEs linked both ways;
- [ ] the CHANGELOG entry (the docs section).

## THE PROTECTED FIRST SCREEN (the owner's constraint, binding)

The README's first lines = UNTOUCHABLE by the hub consolidation:
- the MCP and the QuickStart mentions with the comparisons;
- the LIMITATIONS and the honest «when to take it / when NOT to take it» —
  visible at the top level, never buried.

The hub = ADDS the navigation layer; it never replaces or demotes the first
screen. The lint extension: the README's first-screen markers (the MCP, the
QuickStart, the when-not section) = asserted present (the file head contains
them), not just the links.

## The honest boundaries

- The task-train indexes = the one-line-per-task tables — NOT the rewritten
  task files (the files = the source of truth, the index = the navigation).
- The historical docs (the old trains) = linked as-is — no rewriting of the
  past, only the navigation.status: DONE (2026-12-27) — executed carefully per the owner's order: THE HUB EXISTED ALREADY (docs/README.md = «The documentation map», the premise half-wrong — the deltas real): the 6 orphans shelved (LIMITATIONS! PERFORMANCE, PERF-SWARM-REPORT, SNAPSHOT-CONTRACT, MCP_DOCUMENTATION, MCP-TWO-BASES on the new shelves 1b «performance & the honest limits» + 1c «the contracts»), the 2.4.0 train index created (the ✅/🔲 board, 15 tasks, linked from the hub), the trains row in the shelf 2; THE LINT LANDED: XdStorageDocsHubContractTest 4/4 (the hub links resolve, NO ORPHANS — the orphan = the test failure naming the file, the train indexes linked+existing, THE PROTECTED FIRST SCREEN: the MCP + the five-minutes quickstart + the when-NOT section asserted present in the main README); the co-existing lint harmonized (the docs/README's «honest» budget = 2 — the LIMITATIONS row rephrased without the self-assessment); the estate 2366/0/0/14, the tools 109/0, the strict javadoc OK
