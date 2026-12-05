---
title: "[2.2.0][SRCHGUIDE] The Search Engine Guide — the full guide with runnable examples and plain-language explanations"
labels: [2.2.0-train, P1, docs, search]
status: done (2026-12-05/06: docs/SEARCH-GUIDE.md LANDED — the mental model, the query reference, the type × criteria matrix (the ladder explained), the MVCC posture, the lifecycle recipes, the task-manager walkthrough; the guide-runner SearchGuideExamplesTest = 19 examples IN THE SUITE, the guide's snippets byte-match the runner (verified mechanically, 21/21 blocks + 3 entity/helper fences); the enum asymmetry DISCOVERED and probed (EQUALS both forms / IN constants only / RANGE not served — the runner pins it), filed as 73; the re-index end-to-end pin filed as 74; cross-links EMBEDDING/AGENTS-GUIDE/README landed (the AGENTS-GUIDE torn-tree staleness fixed to the landed 62); the gate 1960/0f/0e BUILD SUCCESS ×1 — the closing STATUS block below)
---

## Summary

The search engine is the product's headline subsystem and it has no dedicated user
document: EMBEDDING tells how to adopt the storage, AGENTS-GUIDE (58) tells an agent
how to operate a folder — neither teaches **how to search**. The semantics now exist
pinned (70/71: the types × criteria × policies matrix, the count/find parity, the
MVCC posture, the rebuild), which makes the guide writable without guessing. This
task: **docs/SEARCH-GUIDE.md** — the full guide with good examples and clear
explanations, structured so an agent or a developer goes from zero to a correct
query in one read.

## Why

- The just-landed work (70: the enum criterion fix; 71: the coverage matrix; 4d1482e:
  the READ COMMITTED posture documented by the maintainer's decision) produced the
  exact semantics a guide must state — and the prototype's BUGS.md proved users
  stumble precisely on the undocumented corners (enum criteria, mixed-content trees,
  policy contracts).
- The house bar from CANYAML-53 applies: **the examples must be runnable IN THE
  SUITE** — a guide whose code compiles and runs against main cannot rot silently.
- Every semantics claim must cite its pinning test (the AGENTS-GUIDE pattern) — the
  guide and the coverage matrix become two views of one truth.

## Scope

1. **The mental model** (plain language first): what a search index is (the B+tree
   pair per index: the search tree keyed by the field value + the key tree keyed by
   the id), when it's created, the structure-update re-index, the storage policies'
   contracts (StoreAsClassObjects / StoreWithParentObject / StoreAsSingleObject —
   the SEARCHFIXES-verified behavior).
2. **The query reference**: EQUALS / RANGE (gt/gte/lt/lte, open bounds, inclusive/
   exclusive) / IN / ORDER BY / offset / limit / LIMIT 0; multi-criteria AND; the
   paged vs the collect plans explained by what the user observes (dedup, the MVCC
   skip, the count semantics).
3. **THE TYPE × CRITERIA MATRIX — the guide's centerpiece**: per field type (String,
   numbers, boolean, enum, null-valued) × criterion — the exact pinned semantics in
   one table; the mixed-content tree ladder (the numeric coercion → the string
   fallback → the seek templates) explained with a worked example; RANGE-by-enum =
   the name-alphabetical order (the 70 fix) stated explicitly.
4. **The MVCC posture section** (per 4d1482e): the search fetches are READ
   COMMITTED; what is visible and counted, the designed skip behavior — the
   documented contract, not a caveat.
5. **The lifecycle recipes** (each = a runnable snippet + the expected output):
   the index on an empty class; the index added later (the re-index); the update/
   delete maintenance (no ghosts); the rollback cleanliness; the reopen durability;
   the torn search tree **self-heals at the first find** (62 — the rebuild story as
   a user feature); the journal replay posture.
6. **The worked example** — one small domain carried through the whole guide (the
   task-manager domain is the natural candidate: the enum status, the mixed types,
   the paging) — copy-paste-runnable Maven snippets, every example = a test method
   in the guide-runner class.
7. **The cross-links**: EMBEDDING and AGENTS-GUIDE link here for everything search;
   BENCHMARKS for the numbers; the task files (39/62/70/71) as the semantics
   sources; the README docs-table row.
8. The guide language = English (the repo docs language); the explanations precede
   the internals — the B+tree mechanics stay behind links, not in the reader's way.

## Out of scope

The engine internals tutorial (the task files own them); FK search; the range-
performance story (39-C, the 2.3.0 defer); the API changes (docs-only task — any
semantics gap discovered while writing = filed, not patched here).

## Acceptance criteria

- [x] docs/SEARCH-GUIDE.md committed: the mental model, the query reference, the
      type × criteria matrix, the MVCC posture, the lifecycle recipes, the worked
      example.
- [x] **The guide's examples run IN THE SUITE** — a guide-runner test class executes
      the example code verbatim (the CANYAML bar); the suite green with it.
- [x] Every semantics claim cites its pinning test (the matrix ↔ the 70/71 test
      names); claims without a pin = either pinned first (filed) or omitted.
- [x] EMBEDDING + AGENTS-GUIDE cross-linked; the README docs-table row added.
- [x] The full suite ×1 green (the runner included); the ×3 = the train-final pass.

Estimate: ~1–2 sessions.

## STATUS (2026-12-05/06): DONE

Landed on `feature/2.2.0-srchguide` (three commits: the runner → the guide → the
cross-links + this closure; not pushed — the maintainer merges).

**The deliverables:**

1. **docs/SEARCH-GUIDE.md** — the search engine guide: §1 the mental model (the
   B+tree pair per index, the two files, the derivable-structure story, the searchable
   policies), §2 the plumbing + the two domains, §3 the query reference (EQUALS /
   RANGE / IN / ORDER BY / offset / limit / LIMIT 0 / AND incl. the composite
   AND/OR/NOT / count + explain), §4 the type × criteria matrix (the ladder: the
   same-type natural order → the numeric pair → the String.valueOf fallback; the
   mixed-content worked example; the cross-type cells), §5 the enum semantics, §6 the
   null values, §7 the MVCC posture (436486f's wording mirrored), §8 the lifecycle
   recipes (empty class / re-index / update / delete / rollback / reopen / the torn
   tree self-heal / the journal posture), §9 the task-manager walkthrough, §10 the
   sources table (every claim → its pin).
2. **SearchGuideExamplesTest** (`io.github.xdstorage.docs`, 19 tests, green in the
   gate) — the runner; the guide's snippets byte-match it (the mechanical verbatim
   check: 21/21 `[guide: …]` blocks + 3 entity/helper fences).
3. **The discovery** (the probe-first discipline paid off): the enum bounds beyond
   EQUALS are NOT served — IN by name-strings answers silently empty, the RANGE
   bounds answer silently empty (enum) / fail loudly (strings, the designed MIXEDKEY
   refusal), live ≡ post-reopen. The task-70 record's "RANGE-by-enum =
   name-alphabetical" = the tree's internal order, not reachable through the range
   API. → **filed [73](73-search-enum-bounds.md)** (the decision: normalize or refuse
   loudly; the silent middle contradicts both house principles). The guide documents
   today's exact behavior and the working recipes (EQUALS/IN by the constants).
4. **[74](74-search-reindex-e2e-pin.md) filed**: the re-index recipe (§8.2) cites the
   machinery pins (T-3a) only — the end-to-end search re-index cell (save without the
   index → add the annotation → the update → the finds serve) has no dedicated pin.
5. **Cross-links**: EMBEDDING (the MVCC bullet + the search-journal bullet),
   AGENTS-GUIDE (§5's note + **the stale torn-search-tree story fixed** — §6/§7 said
   "refuses loudly / task 62 in design" while 62 had landed; now the self-heal truth
   + the guide pointer), README (the docs-table row).

**The gates:** the full suite **1960/0f/0e, BUILD SUCCESS** ×1 (the runner + the
extended DOCSLINT in the run). The ×3 = the train-final pass per the acceptance bar.

**The honestly-not-pinned (filed, not left):** the enum RANGE/IN bounds behavior
(73 — the runner pins today's shape; the engine-side decision is 73's), the search
re-index end-to-end (74). Nothing else in the guide lacks a pin.

**Out of scope, held:** the engine internals tutorials, the FK search, the range-performance story
(39-C), any API change.

## References

- Tasks 70 (SEARCHFIX — the enum criterion + the verified policy contracts) and 71
  (SEARCHCOV — the coverage matrix: the semantics source of truth), 4d1482e (the
  MVCC posture documented by the maintainer's decision).
- Task 62 (the torn search tree rebuilds at the first find — the self-healing story),
  task 39 (the mixed-key semantics), 53 CANYAML + 48 SRCHJNL (the compat/recipes).
- docs/EMBEDDING.md and docs/AGENTS-GUIDE.md (the cross-link targets; the house
  style), the qwen clone's examples/task-manager (the worked-domain source).
