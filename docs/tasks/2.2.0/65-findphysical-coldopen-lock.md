---
title: "[2.2.0][COLDLOCK] findPhysical's cold-open takes the TREE-level write lock — the design: narrow the discipline or record the justification"
labels: [2.2.0-train, P2, engine, performance]
status: open (2026-12-04: filed from the Windows targeted-delete triage (b7fe015) — THE ENGINE LEAD recorded in the FLAKY row: the cold-open lockWrite(tree) expired at the test's own 100ms budget → the designed MVCC refusal mis-classified as an anomaly)
---

## Summary

The Windows targeted-delete triage (the third occurrence, the mvn-log artifact delivered
the stack) surfaced THE ENGINE LEAD: **`findPhysical`'s cold-open takes the TREE-LEVEL
write lock** (`lockWrite(tree)`) — a heavier discipline than the node-level lock-
coupling the tree walks use. On the 2-vCPU runner the holder's descheduling stretched
the hold past the test's 100 ms lock budget → the designed MVCC-isolation refusal (the
reader's transient filter now recognizes the family — the classification fix landed).
The lead: **why does the cold-open need the tree-level write lock, and can the
discipline narrow** — or the justification recorded as the designed cost.

## Why

- The lock scope = the concurrency envelope: the tree-level write lock serializes ALL
  readers/writers behind one cold-open repair/materialization — the flat contention
  floor every cold subscriber pays.
- The Windows leg's first two reds were the reader-side shapes; the third exposed the
  lock-budget asymmetry — the engine lead was recorded, not yet designed.
- The task-27 matrix's concurrent arm + the AQS 19.8% (task 21's after-profile) both
  point at the lock traffic as the named secondary — the cold-open lock scope is one of
  its contributors.

## Scope

1. **The design note**: why the cold-open holds the tree-level write lock today (what
   it guards: the root materialization? the stab repair? the structure walk?), the
   hold window, and the alternatives weighed: (a) the node-level discipline after the
   root validation (the R56SCAN validated-walk-retry pattern), (b) the optimistic
   descent with the epoch check (the task-23 machinery), (c) the narrower guard scoped
   to the exact repair site. The justification recorded if the tree-level lock is the
   designed answer (the honest verdict).
2. **The implementation** if the design narrows: the gated alternative + the pins.
3. **The pins**: the cold-open correctness (the repaired tree serves; the concurrent
   reader sees the consistent state); the Windows-leg shapes (the lock-budget family
   from the FLAKY row) green under the narrowed discipline.
4. The EMBEDDING/FLAKY cross-refs updated with the verdict either way.

## Out of scope

The B3 lock striping (task 13-item-3 — the hot-node latch family, the bigger
structural item); the single-writer contract (the folder lock — task 20's territory).

## Acceptance criteria

- [ ] The design note: the lock's guard target named, the hold window measured, the
      alternatives weighed with the evidence.
- [ ] The narrowed discipline landed with the pins — or the justification recorded and
      the task closed as designed-cost.
- [ ] The storm family ×N green; the Windows-leg lock-budget family green.
- [ ] The full suite ×1 green (×3 in the final pass).

Estimate: ~0.5–1 session.

## References

- The Windows triage (b7fe015): the FLAKY row + the classification fix; the FLAKY
  rows' targeted-delete family.
- Task 23 R56SCAN (the validated-walk-retry pattern — the candidate (a)'s machinery);
  the task-32 walk (the stab materialization — the candidate (b)'s discipline).
- Task 21's after-profile (the AQS 19.8% — the lock-traffic context).
