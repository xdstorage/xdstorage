---
title: "[2.3.0][SEARCHRAMP] The post-open search ramp — the first ~10–20 s of indexed search after the open run degraded at 7.5·10⁴+ records (the steady state resumes at 300–380k ops/s @10⁵); the mechanism unknown"
labels: [2.3.0-train, engine, search, performance, p1]
status: open (filed 2026-12-15 from the SWEET1E5 measurement round — the false-cliff hunt found it: the 12 s walls at 7.5·10⁴+ returned ops=0 while the 30/60/120 s windows ran 150–380k ops/s steady; the warm-up hypothesis REFUTED — the warm queries run 52–134 ms and the ramp does not care about the warm commit)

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

- [ ] The mechanism named (the JFR/JFR-attach on the ramp window: what runs during
      the first 10–20 s after the open at 10⁵).
- [ ] Either the ramp eliminated (the state loaded at the open — inside the
      measured 17–18 ms reopen p50) or the disclosure stays with the honest
      number in DECISION-GUIDE (it does today).
- [ ] The walls re-taken with a short window after the fix (the 12 s walls must
      return non-zero at 10⁵).

Estimate: 1–2 sess (the diagnosis + the fix or the acceptance of the disclosure).

## References

- [SWEET1E5](24-sweet-spot-1e5-row.md) — the round that found it;
- BENCHMARKS § the 10⁵/2·10⁵ walls (2026-12-15) — the numbers + the warm discipline;
- the F5 candidate (a) — the async-arm family,
  [41-btree-first-leaf-write-conflict.md](41-btree-first-leaf-write-conflict.md).
