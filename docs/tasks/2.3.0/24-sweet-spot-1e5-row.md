---
title: "[2.3.0][SWEET1E5] The 10⁵ row of the sweet-spot decision table measured — the reopen-vs-size term, the point read / secondary search / bulk write past 5·10⁴, the heap≈working-set boundary disclosed"
labels: [2.3.0-train, performance, docs, bench]
status: open (filed 2026-12-11 from the HONESTNICHE 17 execution — the decision table's ~10⁵ row carries 4 unmeasured …)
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

- [ ] Every ~10⁵-row cell of the decision table is either measured (the same
      instrument: the bench220 driver estate, the cold/warm discipline, the
      before/after noted) or explicitly declared out of the sweet-spot table
      with the reason in DECISION-GUIDE.
- [ ] The `unmeasured` marks in DECISION-GUIDE § the sweet spot are replaced
      with the numbers + their sources (BENCHMARKS gains the sections).
- [ ] The heap≈working-set boundary is either measured (the live set at 10⁵)
      or stated as the estimate with the measurement recipe attached.
- [ ] BENCHMARKS-HISTORY gains the design-point comparison: does the 10⁵ band
      hold the 50k trend? (one honest sentence per cell).

Estimate: ~1 session (the measurements + the docs flip).

## References

- docs/DECISION-GUIDE.md § the sweet spot — the row this task fills;
- docs/BENCHMARKS.md + docs/BENCHMARKS-HISTORY.md — the instrument + the design point;
- docs/tasks/2.3.0/17-honest-niche.md — the task that surfaced the gap;
- the bench protocol: the dbms-developer skill (same-instrument only).
