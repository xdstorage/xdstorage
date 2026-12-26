---
title: "[2.4.0][ENGINE] The intermittent F4-class race — the snapshot prune/resolver race under the concurrent replace streams"
labels: [2.4.0-train, P1, engine, reliability, flake]
status: FIXED (2026-12-27) — **THE ROOT = THE PRUNE MUTATED THE SHARED DELEGATE'S LIVE COLLECTION**: the prune (the F4 fix's read-side mechanism) walked the DELEGATE's live list and removed the snapshot-invisible elements IN PLACE — the shared canonical instance's collection amputated: the concurrent readers with the NEWER snapshots saw the pruned-away children (the F4-class «listed child missing»), and the later save persisted the amputated listing (the app-level data loss!). THE FIX = THE WRAPPER-SCOPED PRUNE: the prune walks the WRAPPER's own materialized copy (the per-reader view) — the delegate untouched; the filtered copy lives and dies with THIS reader. THE VERIFICATION: the FK churn x4 runs = 0 failures (the CI rate was 1-2/5006), the bank transfer green, the full estate 2362/0/0/14, the tools 109/0, the strict javadoc OK. THE DETECTORS = RE-ENABLED (the regression guards). The CI-catch credit: the runner-timing variance surfaced the race the dev box never showed — the CI = the honest friend.
---

## The evidence (the CI catches across the runs)

| The run | The commit | The symptom |
|---|---|---|
| the run #630-era | 9dc4da32-line | the FK churn: **2 of 5006** reads — the listed child missing, 1323 replace commits |
| the latest | 4c391a25-line | the FK churn: **1 of 4782** (the O-1 REVERTED = still red!) + the bank: **account acc-11 missing** under the concurrent transfers (the NEW shape!) |

## THE KEY EXCLUSION (the bisect by the evidence)

**O-1 (the cloning-context map swap) = REVERTED — the race = STILL THERE.**
The O-1 = the innocent accelerant at most (the timing shift), NOT the root.
The race = PRE-EXISTING in the F4 prune/resolver machinery — the probability
window = the runner-timing-dependent (the slower runners = the wider window;
the dev box = never reproduced).

## The root candidates (the design round's hypotheses)

1. **The snapshot prune race**: the F4 fix's prune (every AutoSave collection
   element verified against the reader's snapshot and removed when invisible)
   = the race with the replace commits: the prune sees the element invisible
   (the child's record = mid-replace?) and drops it from the READER's view —
   the reader = the pre-replace snapshot = should see it!
2. **The version-chain resolution miss**: "the listed child that does not
   load" = the parent's snapshot version lists the child; the child's load =
   resolves to the version NOT in the reader's snapshot (the chain gap?).
3. **The bank's "account missing"** = the same class in the transfer shape:
   the account = the frozen/expected record = invisible to a reader mid-stream.

## The repro hunt (the first phase)

- [ ] R-1: the deterministic-ish repro harness: the FK churn loop ×50 on the
      box (the failure rate ≈ 0 locally — the CI-only = the runner-timing;
      the harness = the thread-yield injection to widen the window
      artificially);
- [ ] R-2: the bisect: the F4 fix (the task 02's prune) OFF vs ON under the
      same load — the race attribution (the prune vs the resolver);
- [ ] R-3: the state dump at the failure: the parent's snapshot version, the
      child's chain, the serials — the exact inconsistency shape.

## The fix direction (after the attribution)

- the prune = the snapshot-scoped ONLY (the reader's own snapshot view, never
  the committed state) — the audit of the prune's visibility source;
- OR the resolver = the chain gap fix;
- the pins: the two @Disabled detectors re-enabled + the x10 runs green.

## The honest boundaries

- The failures = 0.02-0.04% of the reads — the rare but the F4-CLASS (the
  correctness family!). The agents' read path = affected probabilistically.
- The dev box = never reproduced — the CI runners = the repro ground (the
  logs-zip flow works).
