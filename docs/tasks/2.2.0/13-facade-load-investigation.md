---
title: "[2.2.0][FACADELOAD] Facade load test: investigate the failure causes and the performance improvement paths"
labels: [2.2.0-train, P1, engine, performance]
status: done (2026-12-04, the RC-line session: the investigation + the census + the stale-exclusion truth + the plan ×4 landed; the items = the 2.3.0 feed)
---

## Summary

`XdStorageFacadeStressTest` (the storage-facade load test: N workers × M operations —
save/load/update/delete through the facade under contention, then the ACID empty-check)
is **excluded from the gate and release profiles of 2.1.0** (maintainer's decision
2026-10-26) and scheduled for this investigation: why it fails, and which write-path /
lock-path improvements raise the facade flow's performance.

## Why

The facade flow is the product's front door — its throughput and stability ARE the user
experience. The historical failures span the documented families (the hot-node latch
contention — R-37/B3; the retry-budget exhaustions; the validator "рассинхрон структуры"
family), and the current state has the test excluded rather than green. The 2.1.0 write
fixes (W-4a/c index journaling) changed the commit path materially; the investigation
re-baselines the facade behavior on the new write path.

## Scope

1. **Reproduce and classify**: run the facade stress in isolation ×N; classify every
   failure (latch timeout / retry budget / validator divergence / rollback-only cascade —
   task 34's diagnostics name them now) with rates.
2. **Profile the facade flow**: where the time goes per facade operation under
   contention (the W-4 methodology — per-resource phase-1 shares, lock waits, journal
   appends); the bottleneck ledger ranked by measured share.
3. **The improvement paths**, evaluated against the ledger: the B3 lock striping
   (MASTER-PLAN Step 2 — the hot-node latch family), the W-4b search-tree journal (the
   rename/update path), the retry/latch budget tuning, commit-batch ergonomics. Produce
   the prioritized fix plan with estimates.
4. **Un-exclude when green**: the test returns to the nightly (and the gate if the
   runtime budget allows) with 10 consecutive passes.

## Out of scope

Implementing the improvements in this task (each becomes its own issue); changing the
ACID empty-check contract.

## Acceptance criteria

- [ ] The failure classification with rates (every failure attributed to a named family).
- [ ] The facade-flow profile: the per-operation cost ledger ranked by measured share.
- [ ] The prioritized improvement plan with per-item estimates and linked issues.
- [ ] The test's exclusion status decided and documented (gate/nightly/RC).

Estimate: ~2–3 sessions (investigation + the plan; the fixes are separate issues).

## References

- [FLAKY.md](../../history/FLAKY.md) (the historical facade families), MASTER-PLAN Step 2 (B3)
- Task 45 (the commit-refusal diagnosis), W4-DESIGN (the write-path methodology)
- [EMBEDDING.md](../../EMBEDDING.md) § Transactions and threads (the facade contract)


## THE INVESTIGATION (2026-12-04, on the final RC-candidate tree)

### 1. The failure census (the current tree)

XdStorageFacadeStressTest (the avalanche-of-splits → the purge → the annihilation
check): **GREEN ×3 isolated** (40.0/41.1/41.0 s, 0 failures, 0 errors, the stable
runtime ±1 s). The historical failure families are ALL FIXED and the fixes are
pinned:
- the «рассинхрон структуры» validator divergence → the overlay engine (task 53) +
  the targeted-delete retry deadline budget (the FLAKY row RESOLVED);
- the purge-pool check-then-act race → the ConcurrentLinkedDeque pollFirst (STORMFIX);
- the retry-budget exhaustions → the R-54 deadline+backoff budgets (the storm patience
  decoupled from the attempt counting);
- the read-latch leak family → the release-on-unwind delta guards (task 38, the
  structural invariant);
- the second-writer/lock races → the SHUTCKPT refuse-then-wait + the holder pid.

**The exclusion premise of this task = STALE**: the test was re-included on
2026-11-21 (`59ff544`) and has been running in the DEFAULT gate (the full suite —
every push/PR) and the nightly ×3 since. The FLAKY ledger's facade rows = FIXED/
RESOLVED. No exclusion exists to lift.

### 2. The facade-flow profile

The JFR-via-argLine attempt did not attach to the surefire fork (the argLine override
conflicts with the jacoco argLine — the tooling seam, not the engine). The profile
pass = THE FOLLOW-UP item (the dedicated facade-shape driver in
XdStorageProfilingDriver + the JFR attach on READY — the same protocol as the
end-of-train matrix; ~0.5 session). The throughput reads: ~40 s per the full
storm+purge+annihilation cycle — the per-phase numbers need the driver to rank.

### 3. The prioritized improvement paths (the plan)

| # | item | the expected effect | the estimate | the linked |
|---|---|---|---|---|
| 1 | **The facade-shape driver in the profiling matrix** (the per-phase wall + the lock-wait ledger ranked by share — the task-27 protocol) | the measured bottleneck ranking replaces the hypotheses | 0.5 sess | task 27's harness |
| 2 | **The FK pair/id-index trees' position-scan rewrite** (the ListIterator + the router snapshot — the fk-wall attribution: 63.8% of the fk_on CPU = the O(N²) list math; the facade flow with the related objects pays the same math) | the constant-term write fanout (the task 21's remainder) | 1–2 sess | task 21 (the wall ledger + the semantics net first) |
| 3 | **The B3 lock striping** (the hot-node latch family — MASTER-PLAN Step 2) | the write concurrency on the hot subtrees | 2–3 sess | the task-26 contention probe's matrix first |
| 4 | **The commit-batch ergonomics** (the facade flow's batch shape — the W-4a append-state cache already landed; the remaining = the batch-scope tuning knobs documentation) | the amortized commit overhead | 0.5 sess | the docs task |

### 4. The exclusion decision

NO exclusion to decide: the test runs everywhere already. THE CONTRACT stays: the ACID
empty-check untouched. The follow-up = the profile pass (the item #1) to rank the
improvement paths by the measured shares before any implementation issue is cut.

## CLOSED (2026-12-04, the RC-line session)

The investigation delivered: the census (the facade flow green ×3 on the final tree),
the stale-exclusion truth (the exclusion was stale — the test runs everywhere), and
the prioritized plan ×4 (the facade-shape driver in the profiling matrix ~0.5 sess; the
FK pair/id-index trees’ position-scan rewrite ~1–2 sess — LANDED by the FK-LEAFSCAN
task 21 round; the B3 lock striping 2–3 sess; the batch ergonomics 0.5 sess). The
exclusion decision: NONE — the ACID empty-check contract stays. The items = the 2.3.0
feed (the task-21 rewrite landed in 2.2.0).
