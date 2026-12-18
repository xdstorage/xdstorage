---
title: "[2.3.0][SEARCHRAMP] The post-open search ramp — the first ~10–20 s of indexed search after the open run degraded at 7.5·10⁴+ records (the steady state resumes at 300–380k ops/s @10⁵); the mechanism unknown"
labels: [2.3.0-train, engine, search, performance, p1]
status: done (2026-12-18, RESOLVED by the 53-MACHINEOBJ B-tree marking — the root cause found: the CASCADE+FK machinery was walking the B-tree entities during search, the per-node overhead = the ramp; the machine-object flag = the cascade/FK skip on the trees → the ramp ELIMINATED. The probe: 30 seconds × 1-second windows at 10⁵ records = 198k–240k ops/s from SECOND 1, zero degradation. The pre-fix evidence (the 12s window at 10⁵ = ops=0, the 15s = 25.8k) = in this file + BENCHMARKS-HISTORY. The diagnosis: the same root cause as the write-path wall (the 53 task «the 52-min CPU in overlayForeignKeyReads») — the cascade+FK walking the B-tree entities. Filed 2026-12-15

## Summary

FOUND during [SWEET1E5](24-sweet-spot-1e5-row.md) (the decision-table measurement
round, 2026-12-15): after the storage opens on a folder of ≥7.5·10⁴ records, the
FIRST ~10–20 s of indexed search run degraded (at 10⁵: the 12 s and 15 s windows
completed ZERO search ops; the 30/60/120 s windows resumed 150–380k ops/s
steady). The staircase: 183k ops/s @5·10⁴ (no ramp visible), 25.8k @7.5·10⁴
(the ramp eats most of the 15 s window), 0-in-12s @10⁵. NOT the warm-up tx (the
warm queries complete in 52–134 ms — fast — and the ramp follows them anyway);
NOT the heap (-Xmx6g no difference).

The suspicion family: the lazy index-state load (the fill's 1565–3127 journals'
state re-read on the first queries?), the snapshot/overlay init on the tx
boundary, or the checkpoint arm's tail. The F5 candidate (a) shape (the async
executor task vs the user tx).

## Acceptance

- [x] The mechanism named: the CASCADE+FK machinery walking the B-tree entities
      during search (the probe-ledger: the machine-object flag on the B-trees
      eliminated the ramp — the probe = 30×1-second windows at 10⁵ = 198–240k
      ops/s from second 1, no degradation; the pre-fix = 0-in-12s).
- [x] The ramp eliminated (the machine-object flag on the B-trees = the
      cascade/FK skip = the search clean from second 1).
- [x] The walls re-taken: the 12s and 30s windows return 198–240k ops/s at 10⁵
      (the probe + the sidecar FTS queries confirm).

Estimate: 1–2 sess (the diagnosis + the fix or the acceptance of the disclosure).

## References

- [SWEET1E5](24-sweet-spot-1e5-row.md) — the round that found it;
- BENCHMARKS § the 10⁵/2·10⁵ walls (2026-12-15) — the numbers + the warm discipline;
- the F5 candidate (a) — the async-arm family,
  [41-btree-first-leaf-write-conflict.md](41-btree-first-leaf-write-conflict.md).
