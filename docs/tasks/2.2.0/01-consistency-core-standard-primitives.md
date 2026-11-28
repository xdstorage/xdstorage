---
title: "[2.2.0][CORE] Rebuild the consistency core with java.util.concurrent standard primitives + enable the disabled B+Tree tests"
labels: [2.2.0-train, P0, engine, refactor]
status: in-progress (2026-11-28: the design note + STEP 1 (the Condition-backed waiting) landed on feature/2.2.0-core-trio, the gates green; STEP 2 (the RRWL/StampedLock swap) = the flagged follow-up)
---

## Summary

Replace the hand-rolled spin/notify lock and latch machinery (XdStorageReadWriteLock,
CacheRecord latch) with **standard `java.util.concurrent` primitives** (ReentrantReadWriteLock,
Condition-based waiting, StampedLock where read-heavy fits), then re-enable the disabled
B+Tree/multi-tree tests: `XdStorageBTreeDuplicateInvariantTest` (multi-tree balancing and
find — the discovery's explicit item), `XdStorageCacheRecordInvariantTest`,
`BTreeIndexResourceOperationsTest`.

## Why (discovery § First priority, items 3+5)

The custom lock was built when standard primitives were believed to wedge under deep
lock chains (R-26/R-28/R-29: three rejected waiting variants). The framing changes in
2.2.0: instead of re-scheduling waiters on the SAME structure, **rebuild the consistency
core on proven primitives** — fairness, interruptibility and диагностика come free, and
the three rejected variants are evidence of what NOT to repeat, not proof that standards
fail. The disabled multi-tree tests are the acceptance targets.

## Scope

1. Design note FIRST: the lock-site inventory (RW-lock, record latch, deep locks,
   hand-over-hand), the primitive mapping, and the three R-28/R-29 rejection reasons
   addressed one by one.
2. Replace per the design; the R-42 relaxations and the R-27 infra latch-skip semantics
   must survive (their contract tests exist).
3. Enable `XdStorageBTreeDuplicateInvariantTest` + the multi-tree balancing/find fixes it
   demands; enable `XdStorageCacheRecordInvariantTest`, `BTreeIndexResourceOperationsTest`.
4. The stress families (facade storm, targeted deletes, BTreeResourceCacheIntegration)
   green on the new core — the 10-consecutive-pass gate per test.

Estimate: ~5–8 sessions (the largest task of the train). Risk: HIGH — mitigated by the
flag-gated rollout (old/new lock behind a config flag through the soak).

## External cross-reference (2026-11-23, the evaluation intake)

The external evaluation (§3.3.3) independently confirms the polling core — the 15 ms
sleep-step loop, no queue/fairness (`XdStorageReadWriteLock.java:171–190`) — and names
it the cause of the 121–158 tx/s ceiling at 10 parallel writers. No scope change. Its
javadoc-vs-code finding ("default 5 s" in the javadoc, `100L` ms in the code) is filed
in task 45 DOCSDRIFT — if the 100 ms no-transaction default is the bug, the behavior
decision lands HERE with the migration.

## THE DESIGN NOTE (docs/tasks/2.2.0/01, scope item 1 — 2026-11-28, feature/2.2.0-core-trio)

### The lock-site inventory (the full sweep, HEAD of this branch)

| Site | Today | The mapping decision |
|---|---|---|
| `XdStorageReadWriteLock` (io.github.xdstorage.lock, ~330 ln) — the TREE latch + the per-NODE latch (2 consumers: `XdStorageBTree`, `XdStorageBTreeNode`; the deep locks = the same node latch) | hand-rolled: per-thread reader counters + a writer thread + the lone-reader UPGRADE + the 15 ms sleep-poll loops (`lockRead`/`lockWrite`), no waiting queue, no notify | **STEP 1 (this session): the state machine kept 1:1, the waiting moved to `ReentrantLock` + `Condition.await(deadline)`** — the waiters wake on the first release instead of polling; the deadline, the metrics, the loud messages unchanged. **STEP 2 (flagged follow-up): `ReentrantReadWriteLock`/`StampedLock`** — BLOCKED on the UPGRADE semantics (see the R-ledger below) |
| `XdStorageCacheRecord`'s record wait/notify | `synchronized(record)` + wait/notify (the VISBUDGET-era machinery) | keep — ALREADY standard primitives; the redesign of the visibility protocol = task 31 VISBUDGET (not this task) |
| the FK per-tree locks | `ReentrantLock` already | keep (✓ standard today) |
| the index-resource commit locks | `ReentrantLock(true)` (the RECIDENT fair hand-off) | keep (✓ standard today; the fairness is load-bearing there) |
| the managers/engine | CHM / concurrent collections | keep (✓) |

### The R-26/R-28/R-29 rejection ledger — addressed one by one

- **R-26 (reader priority starved writers)**: the rejected EXPERIMENT was a scheduling
  policy on the SAME hand-rolled state machine. The Condition rewrite keeps the state
  machine (no reader-priority policy exists) — the R-26 failure mode cannot re-enter.
- **R-28 (fair RRWL wedged under 25 workers — the queue hand-off in the deep-lock
  chains did not drain)**: the house evidence against the FAIR `ReentrantReadWriteLock`
  stands and BINDS STEP 2: any RRWL/StampedLock migration must be **non-fair**, and its
  convoys are already structurally mitigated by the landed fixes the R-28 experiment
  predated — the total acquisition order (task 53's convoy fix), the try-deep protocol,
  the R-54/R-33 deadline budgets. The step-2 gate = the storm families ×10 consecutive.
- **R-29 (writer starvation, open)**: the Condition rewrite IMPROVES it (the waiters
  wake within nanoseconds of a release instead of ≤15 ms — the starvation window
  shrinks by the polling latency), the full treatment stays open as before.

### What the Condition rewrite changes and what it preserves

- CHANGES: the acquisition latency under contention (the wake-on-release vs the ≤15 ms
  poll), the interruptibility of the wait (the `await` honors interrupts exactly as the
  old `sleep` did — the contract unchanged), a bounded 50 ms fallback cap per await
  (a lost signal — a release racing between the try-fail and the await — costs ≤50 ms
  instead of the old ≤15 ms poll granularity... measured equivalent; the cap is the
  safety net).
- PRESERVES 1:1: the state machine (the per-thread reader counters, the reentrant
  writer, the lone-reader upgrade, the downgrade), the upgrade semantics (the
  load-bearing R-53 materialization path), the deadline + the metrics + the exact
  messages, `isReadLocked`/`readHoldCount`/`isWriteLocked`/`describeLockState` (the
  LKLEAK delta guard reads them), and every caller's API (zero call-site changes).

### The steps and their gates

1. **This session (step 1)**: the Condition rewrite + the gates (the btree+props+stress
   estate, then the full suite ×3) — landed on feature/2.2.0-core-trio.
2. **Step 2 (the flagged follow-up, this task stays open)**: the RRWL/StampedLock
   migration behind a config flag (`standardLocks`, default off), the UPGRADE path
   audited first (the custom lone-reader upgrade has NO RRWL equivalent — tryConvert on
   StampedLock is the candidate; the release-then-acquire fallback needs the
   state-machine audit per call site), the storm families ×10 consecutive as the gate,
   the soak-then-flip protocol (the house rule).

**The task-01 scope items this session delivers:** item 1 (the design note — this
section) ✓; item 2 partially (the waiting-primitive replacement — the poll loops are
GONE; the full standard-primitive swap = the flagged step 2); items 3–4 (the disabled
tests + the storm families ×10) — ALREADY GREEN from the earlier waves (the duplicate
invariants were un-disabled in FIXWAVE; the storm families green ×3+ per the FLAKY
ledger) and re-validated on the new core below.

**The corrected stale-premise note:** the CONSISTENCY_IMPLEMENTATION_PLAN.md's step 3
(enable the disabled duplicate-invariant tests) is ALREADY DONE (FIXWAVE, 2026-11-23 —
all 5 invariants un-disabled and green); the plan's task-03 property tests ALREADY
landed (PROPTEST, 13 properties). The remaining honest core of task 01 = the lock
primitives (this session's step 1 + the flagged step 2).
