---
title: "[2.3.0][SWEET1E5] The 10⁵ row of the sweet-spot decision table measured — the reopen-vs-size term, the point read / secondary search / bulk write past 5·10⁴, the heap≈working-set boundary disclosed"
labels: [2.3.0-train, performance, docs, bench]
status: done (2026-12-15, the branch bench/sweet1e5-1e5-row): ALL FOUR cells measured (the same driver instrument, the medians of ×2), the 2·10⁵ row ADDED per the maintainer's «10⁵ маловато — может больше» — point 495k ops/s, EQUALS steady 209k ops/s at 2·10⁵; DECISION-GUIDE unmeasured marks replaced, BENCHMARKS § the 10⁵/2·10⁵ walls landed
---

> open (filed 2026-12-11 from the HONESTNICHE 17 execution — the decision table's ~10⁵ row carries 4
> unmeasured cells; the gap is load-bearing for the positioning statement)


## Summary

The sweet-spot decision table (DECISION-GUIDE § the sweet spot, task 17) answers
«your N per class, your read pattern → the expected costs» — but the ~10⁵ row
is honest about being thin: four cells say `unmeasured`, and one boundary is
estimated from the object sizes instead of measured:

1. **The cold open / reopen-vs-size term** — the fresh-folder cost is
   N-independent (measured), but how reopen degrades with the folder size is
   the gap the sweet-spot claim leans on.
2. **The point read by id past 5·10⁴** — the design point measured
   67.8k ops/s @50k (probe mode, 2026-10-23), and the band is expected to
   hold by the trend — expected is not measured.
3. **The secondary search past 5·10⁴** — the design-point number (110 ops/s
   selective @50k) predates FP-1a; **no current number exists**.
4. **The bulk write past 5·10⁴** — the 0.13 ms/tx line is measured to 5·10⁴;
   beyond it, only the heap≈working-set estimate stands (~1.4–2.0 KB/object
   → 140–200 MB per 10⁵).

The FK cell is covered (the flat 235.8 ops/s at the 10⁵-relation scale) —
out of scope.

## Acceptance

- [x] Every ~10⁵-row cell measured (the same driver instrument, ×2 runs, the
      medians): reopen p50 17–18 ms; point 1.67–1.77M ops/s; EQUALS steady
      298–380k ops/s; single-tx save 3.64–3.74k (+ the batched flat 21–22k
      records/s disclosed); the FK cell = covered (out of scope as filed).
- [x] The `unmeasured` marks replaced with the numbers + the sources
      (BENCHMARKS § the 10⁵/2·10⁵ walls, 2026-12-15); the 2·10⁵ row added.
- [x] The heap measured: 189–215 MB live-set @10⁵ (leak_probe, load 3 cycles)
      ≈ 1.9 KB/object — the 1.4–2.0 KB estimate confirmed; the 2·10⁵ recipe
      attached in BENCHMARKS.
- [x] The design-point comparison: the band HOLDS (the point ×0.62/N-doubling
      sub-linear; the EQUALS steady within ×2 of the 50k wall — the old 110
      ops/s design point was the pre-FP-1a instrument, superseded). The honest
      surprise: the single-tx save ×2.8 step + the post-open search ramp
      ([2.3.0/42](42-search-open-ramp.md)).

Estimate: ~1 session (the measurements + the docs flip).

## References

- docs/DECISION-GUIDE.md § the sweet spot — the row this task fills;
- docs/BENCHMARKS.md + docs/BENCHMARKS-HISTORY.md — the instrument + the design point;
- docs/tasks/2.3.0/17-honest-niche.md — the task that surfaced the gap;
- the bench protocol: the dbms-developer skill (same-instrument only).
