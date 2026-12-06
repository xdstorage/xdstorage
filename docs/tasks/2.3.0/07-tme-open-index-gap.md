---
title: "[2.3.0][TME9] The by_status index misses the first-inserted entries — the single-key seek returns the tree's tail, the multi-status union sees all (the 71 parity IN ≠ the EQUALS union); found by populating the Task Manager with the trains' real tasks"
labels: [2.3.0, P0, engine, search, bug, release-blocker]
status: open — **P0, THE RELEASE BLOCKER (the maintainer's word 2026-12/06: «надо фиксить до релиза»)**. Found by the dogfooding round — the Task Manager populated with 147 real tasks from the trains; ON the TMEFIX-fixed engine (the jar built from the post-E1 main); the numbers below are the app-level shape — the engine-level repro = the next step)
---

## Summary

The Task Manager example (05) was populated with the real train tasks: 147 tasks in
four batch transactions (`add --input` arrays: 56 + 3 + 82 + 6), statuses mostly
DONE, 5 OPEN. The id-index path (the plain `list`) sees ALL 147. The **`by_status`
search-index path sees 145**: the single-status EQUALS filter (`list -s OPEN`)
answers **3 of the 5 OPEN tasks** — exactly the entries inserted by the LATER
batch (ids 301, 302, 304); the FIRST-inserted OPEN entries (ids 209, 220 — the
82-task batch) are missing. The multi-status union (`list -s OPEN,DRAFT,WIP`)
answers **5** — all of them. **The 71-pinned parity contract (`IN` = the union of
the per-value `EQUALS`) is broken**: the union sees what its own EQUALS arm does
not.

## The shape (the app-level, exact)

| The query | The path | The answer |
|---|---|---|
| `list` (no filter) | the id index | **147** ✓ (the ids 1–56, 101–103, 201–282, 301–306 — zero holes) |
| `list -s DONE` | the by_status EQUALS | **142** ✓ (correct!) |
| `list -s OPEN` | the by_status EQUALS | **3** ✗ — `[301, 302, 304]`; missing `[209, 220]` |
| `list -s OPEN,DRAFT,WIP` | the multi-status union | **5** ✓ — all of them |
| `dashboard` | the by_status counts | **TOTAL 145, OPEN 3** ✗ (the truth: 147/5) |
| `list -p 201` / `-p "2.2.0 train"` (--json) | the project filter | 82 ✓ |

The insertion order into the OPEN tree: 209, 220 (the 82-task batch — 2 OPEN among
80 DONE) → 301, 302, 304 (the 6-task batch — 3 OPEN). The seek returns EXACTLY the
second batch's entries — **the first-inserted tail of the tree is unreachable
through the single-key seek**. The DONE tree (142 entries across the same batches)
answers correctly — the defect is shape-specific (the OPEN tree: few entries, the
first two inserted in the huge transaction, the growth happened on the later
batch).

## THE ESCALATION (2026-12/06, the hands-on UX round): the records are WRITE-LOCKED-OUT

The same two ids (209, 220) refuse EVERY write through the app: `edit 220 …` /
`done 220` / `rm 220 --yes` all answer **«object of Task-by_status with id 220 does
not exists»** — the update path resolves the record THROUGH the by_status index
keys and the missing entries make the records unreachable for writes while
show/list (the id-index path) see them fine. No Tag with id 220 exists (the E4
cross-class overlap is NOT the trigger — the pure missing-entry form). The
reopen-per-command does NOT heal (the tree on disk itself lacks the entries —
unlike E3's in-memory shape).

**The consequence: the records are ZOMBIES** — visible everywhere, counted, but
uneditable and undeletable; the only escape = recreate (the workaround verified:
the fresh task #601 carries the work). The repair = the index rebuild (62's
machinery) or the engine fix of this root. The `recipe` output currently does NOT
flag the state (the id-count vs the per-status index sums diverge — inspect could
self-detect this; see the app-improvement round).

## THE WIDENED SHAPE (2026-12/07, the raw-layer forensics)

Reading the FRAGMENTS directly (python-yaml + the sibling reconstruction — the
data files hold ALL the records regardless of the index state) gives **150
records** vs the app's 149 (147 + 401 + 601 created in the hands-on round; 501
also exists). The by_status index is missing not 2 but **at least 5 entries**:
209, 220 (in the big batch) AND **401 (DONE), 501 (OPEN), 601 (WIP) — every
record created AFTER the four initial batch transactions** except the 2.3.0
six-batch's OPEN entries (301–304, present). The dashboard's DONE 142 (not 143)
confirms 401's DONE entry is lost too. The shape: after the OPEN/WIP trees'
first-growth state broke (batch 2.2.0), the single-record transactions' inserts
into those trees are ALSO lost, while the 2.3.0 batch's inserts survived — the
tree-state divergence is transaction-pattern-sensitive. THE RAW LAYER IS THE
TRUTH-SOURCE: the data fragments are complete; the INDEX layer diverges. This
also gives the triage a clean instrument: fragment-scan vs index-query per status.

## Why it matters

- The 71 parity contract (`IN` = the union of the per-value `EQUALS`) is pinned —
  this state breaks it (the union 5 vs the arm 3).
- The dashboard and every single-status filter undercount silently — the
  silent-empty/wrong-count family (the house principle: silent = a defect).
- The E1-family suspicion: the tree-header/first-leaf shape after the growth (the
  entries inserted by the first transaction became unreachable; the entries of
  the later transaction are served) — the same "the instance without the parsed
  state / the header not carried" territory the TMEFIX admission guard fixed for
  the stubs, possibly a SIBLING path.

## Reproduce

```bash
export TASK_MANAGER_HOME=/home/evgeny/tmp/xdstore-runs/tm-trains/home
export TASK_MANAGER_DATA=/home/evgeny/tmp/xdstore-runs/tm-trains/storage
java -jar examples/task-manager/target/task-manager.jar list -s OPEN --json --limit 500
#   -> data: [301, 302, 304]   (the truth: [209, 220, 301, 302, 304])
java -jar examples/task-manager/target/task-manager.jar list -s OPEN,DRAFT,WIP --json --limit 500
#   -> data: 5 (the union sees all)
java -jar examples/task-manager/target/task-manager.jar dashboard --json
#   -> counts: {OPEN: 3, TOTAL: 145}   (the truth: 5/147)
```

The batches: `/tmp/tm-trains/batch-*.json` (the 2.2.0 = 82 tasks one transaction;
2 of them OPEN). The engine = the TMEFIX-fixed main (the admission guard landed) —
the finding is a RESIDUE, not the E1 regression.

## The next steps (the owner's)

1. The engine-level repro: strip the shape to the engine probes (the search index
   + the two transactions: the N-entry batch then the M-entry batch; the single-key
   seek vs the union after the reopen).
2. The triage: the single-EQUALS seek's lower bound/the first-leaf walk vs the
   union path's plan (the `explain`-level difference); the tree header after the
   growth transactions.
3. The pin + the fix per the IPO bar; the parity contract re-pinned on this shape.

Estimate: the triage ~0.5–1 session; the fix per the root cause.

## References

- 05 (the example; the E1–E8 ledger), 06 (the TMEFIX round — the fixes this
  finding RESPECTS: it reproduces on the post-fix engine), 71 (the parity pin it
  breaks), 76 (the IN/EQUALS union semantics), 62 (the rebuild — a candidate
  workaround path: the tree rebuild would re-serve; not a fix).
