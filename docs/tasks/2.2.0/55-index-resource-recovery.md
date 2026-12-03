---
title: "[2.2.0][IDXREC] The INDEX resources have no torn-base recovery — a power loss at the wrong moment leaves the folder's id-index unopenable"
labels: [2.2.0-train, P2, engine, durability]
status: open (2026-12-03: filed from the W1 flake triage 74a098e — the finding lives in task 19's tail and the FLAKY row; the task-23 matrix family)
---

## Summary

The torn-base-over-journal recovery (READSNAP, task 22) covers the **DATA resources
only**. The **INDEX resources** (the id-index and the search trees) have the same
journal-over-base machinery — but a torn BASE file refuses loudly by design today (the
S-1 posture: the index journals replay only over a readable base). Proven by the W1
journal test's while-open copy shape: the crash proxy catches `indexes/<Class>/index.yaml`
mid-write → the torn base → the reopen refuses. **A power loss at that moment = the
folder's id-index unopenable until a manual repair** — the data survives, the index does
not, and the agent/app story (the self-service recovery) breaks exactly where task 19's
recipes point.

## Why

- The asymmetry is accidental, not designed: the READSNAP recovery was built on the
  data path (the torn-base + the intact journal = replay and win) and the index path
  inherited only the loud refusal.
- The scenario is the RECOVERY story's core cell: «power loss mid-write → reopen» —
  the exactly-proven test shape (the W1 torn-tail family; the local 4/4 red,
  branch-independent).
- The agent-line sharpened the stake: the recovery recipe (task 19) promises the
  self-service path; «delete indexes/<Class>/ and rebuild» is the current manual
  recipe — automatable by the engine itself.

## Scope

1. The design note (thin): the recovery semantics for the index resources — the
   torn base + the intact journal = the same replay the data side does (the index
   journals replay the upsert/delete stream; the base carries the materialized tree);
   the torn base + the missing/short journal = the REBUILD-from-data story (the
   id-index is derivable from the data fragments — the BUG-E restoration machinery
   exists; verify the search trees' derivability separately); the loud refusal stays
   only for «nothing recoverable» (the task-06 posture).
2. The implementation on the index resources' open path (the READSNAP machinery
   generalized); the S-1 refusal narrows to the truly-unrecoverable state.
3. The pins: the W1 torn-tail shape flips to the recovery (the test's premise
   «the copy replays clean» becomes true for the INDEX path — the FLAKY row closes);
   the rebuild-from-data pin; the nothing-recoverable loud pin.
4. The task-19 recipe updated (the index case automated); the FLAKY row closed.
5. The docs: EMBEDDING's recovery matrix cell.

## Out of scope

The search-tree rebuild question if the derivability fails (the design note records
it and spins); the data-resource recovery (task 22 owns it — landed); the binary
format (FP-9, parked).

## Acceptance criteria

- [ ] The design note with the recovery matrix (torn base × journal states × the outcome).
- [ ] The W1 torn-tail shape green through the RECOVERY (red-before: the loud refusal).
- [ ] The rebuild-from-data pin green; the nothing-recoverable state still loud.
- [ ] The FLAKY row closed; the task-19 recipe automated; EMBEDDING's matrix updated.
- [ ] The full suite ×3 green (the Maven lines).

Estimate: ~1–2 sessions.

## References

- The finding: 74a098e (the FLAKY row + task 19's tail), the W1 test shape.
- Task 22 READSNAP (the data-side recovery machinery to generalize).
- Task 19 recovery-recipe (the consumer of the automated case).
- The task-23 matrix family (the recovery scenarios).
