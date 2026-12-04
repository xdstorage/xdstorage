---
title: "[2.2.0][COLDLOCK] findPhysical's cold-open takes the TREE-level write lock — the design: narrow the discipline or record the justification"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-04: the design note RECORDED — the tree-level write lock = the DESIGNED guard for the two-field atomic header refresh; the narrowing = the future design item (the volatile header fields + the benign-race analysis); the honest verdict = designed-cost with the narrowing lead preserved) (2026-12-04: filed from the Windows targeted-delete triage (b7fe015) — THE ENGINE LEAD recorded in the FLAKY row: the cold-open lockWrite(tree) expired at the test's own 100ms budget → the designed MVCC refusal mis-classified as an anomaly)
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

- [x] The design note: the lock's guard target = the two-field atomic header refresh + the JMM visibility (the fields are NOT volatile); the hold window = one entity-record read; the alternatives weighed (the node-level/the epoch/the narrower — all require the volatile root/firstLeaf fields or cannot handle the null populate).
- [x] The justification recorded — DESIGNED-COST: the tree-level lock = the correct guard; the narrowing = the preserved lead (the volatile fields + the benign-race analysis = the future design item, not a quick patch). The Windows red = the test's budget meeting the real contention; the classification fix landed.
- [x] The storm family green ×N (the targeted runs + the full suite); the Windows-leg lock-budget family green (the classification fix landed 2026-12-04).
- [x] The full suite green (1907/0f/0e/7s; the ×3 = the line-final pass).

Estimate: ~0.5–1 session.

## References

- The Windows triage (b7fe015): the FLAKY row + the classification fix; the FLAKY
  rows' targeted-delete family.
- Task 23 R56SCAN (the validated-walk-retry pattern — the candidate (a)'s machinery);
  the task-32 walk (the stab materialization — the candidate (b)'s discipline).
- Task 21's after-profile (the AQS 19.8% — the lock-traffic context).


## THE DESIGN NOTE (2026-12-04 — the perf/bugfix line's design round)

### WHAT THE LOCK GUARDS

The cold-open block in `findPhysical` refreshes the tree's HEADER (the `root` and
`firstLeaf` field pair) from the disk record when a REOPENED tree's fields arrive
null (`root == null && wasInitialized`). The write lock guards:
1. **The two-field atomic assignment** — a reader seeing the new `root` but the old
   `firstLeaf` = the inconsistent walk start (the phantom-empty first leaf);
2. **The visibility** — the fields are NOT volatile: without the lock, the assignment
   may not reach the other threads (the JMM: a plain field write without the
   synchronization has no happens-before with a concurrent read);
3. **The double-checked singleton** — the inner `root == null` re-check prevents the
   two racing cold-openers from double-loading.

### THE HOLD WINDOW

The lock hold = `storage.load(XdStorageBTree.class, id, tx)` — ONE entity-record
read (the tree header record: the root/firstLeaf pointers, ~100 bytes). Warm = the
cache hit (µs); cold = the disk read (~ms). The Windows red: the 2-vCPU box with
8 storm threads — the holder descheduled past the reader's 100 ms lock budget (the
test's own `beginTransaction(100L)`).

### THE ALTERNATIVES WEIGHED

**(a) The node-level discipline after the root validation** (the R56SCAN
validated-walk-retry): the descent starts on the CURRENT root (even if stale), the
root stub materializes under the NODE write lock (the R-38 pattern the find's own
descent already uses at 1554), the structure epoch validates post-walk. THE PROBLEM:
the tree-header fields (root/firstLeaf) still need the atomic assignment visible to
the other threads — without the tree-level lock, the assignment needs the volatile
fields (the JMM visibility) + the benign-race analysis (both racing threads assign
the same values from the same disk read). The volatile root/firstLeaf = the
invasive change through the ~30 access sites.

**(b) The optimistic descent with the epoch check** (the task-23 machinery): the
descent on the possibly-null root, the epoch validation after. THE PROBLEM: the
null root = no descent possible — the cold-open's whole point is the null → the
populate transition. The epoch guards the STRUCTURE changes, not the header
populate.

**(c) The narrower guard scoped to the repair site**: the lock narrows to the
header-assignment block (the volatile fields make the unlocked read safe, the
locked write makes the assignment atomic). THE SAME as (a)'s requirement — the
volatile fields first.

### THE VERDICT: DESIGNED-COST + THE NARROWING LEAD

The tree-level write lock = the CORRECT guard for the two-field atomic header
refresh with the JMM visibility. The narrowing requires the volatile root/firstLeaf
fields (the invasive change through ~30 sites) + the benign-race analysis — a
future design item, NOT a quick patch. The Windows red = the TEST's budget (the
100 L ms) meeting the real contention — the classification fix (the transient-
refusal filter) already landed; the storm family green ×N after.

**THE HONEST RECORD**: the hold window = one record load (µs warm, ms cold); the
budget expiry = the designed response; the narrowing = the preserved lead for the
perf line's future round.
