---
title: "[2.2.0][BENCHH2H] The clean benchmark page + the honest head-to-head: v2.1.5 vs 2.2.0-RC on the SAME instrument, the machine spec, the methodology, one results page"
labels: [2.2.0-train, P1, performance, release-prep, docs]
status: done (2026-12/06, feature/2.2.0-benchh2h — 2 commits bb56b19+1d33816: BOTH sides run in FULL mode (the canonical class defaults, Fork(2)) behind the loadavg gate, the same JDK 21.0.7 binary; BENCHMARKS.md = the current page only (the H2H tables, the machine, the methodology), BENCHMARKS-HISTORY.md = all the historical estates labeled; the re-cite = README/EMBEDDING/GUIDE/announcement; THE STOP-FINDINGS: the hash-insert x0.60-0.70 and the mid-t x0.77-0.96 FOR 2.1.5 (the write-price triage = the 2.3.0 pool lead) AND the inverse t=500 x9.17 FOR 2.2.0)
--- — «получилась каша»; THE DIRECTIVE: (1) all historical numbers → a separate page labeled historical; (2) run the benchmarks on v2.1.5; (3) run them on 2.2.0 current; (4) compile; (5) the machine spec (CPU/RAM/SSD); (6) the methodology; (7) re-cite everywhere. The verification done at filing: run-benchmarks.sh + the renderers + the canonical dirs EXIST at v2.1.5 — the same-instrument head-to-head is feasible)
---

## Summary

BENCHMARKS.md grew into a mix: the fresh RC set, the historical 2.1.x canonical
bodies, the round notes, the guidance — the reader cannot tell the story from the
archive. This task splits the page AND produces the clean release claim: the
**same-instrument head-to-head, v2.1.5 (the last 2.1.x release) vs the 2.2.0-RC**,
both runs fresh on this box, the machine fully specified, the methodology written
down, and every performance citation in every doc updated to the head-to-head set.

## Scope

1. **The docs split**: `docs/BENCHMARKS.md` = the CURRENT page only (the
   head-to-head tables, the walls, the machine spec, the methodology, the tuning
   guidance); **`docs/BENCHMARKS-HISTORY.md`** = every historical estate (the
   canonical 2026-10/11 bodies, the W-4a deltas, the round A/B tables, the
   bench220 driver walls + the claims table) under explicit «исторические данные /
   historical data» labels, linked from the main page. Nothing historical remains
   on the main page.
2. **The v2.1.5 run**: the worktree at the `v2.1.5` tag → `run-benchmarks.sh` (the
   canonical estate; the SAME mode both sides — full preferred, quick the recorded
   fallback; never mix modes), the FK A/B invocation (the dedicated
   render-fk-bench-table path), the trees/fragments sweeps (the same grids) → the
   evidence dir `docs/perf/bench-215-2026-12/` (the results + the manifest).
3. **The 2.2.0 run**: the SAME protocol on the current main →
   `docs/perf/bench-220-h2h-2026-12/`. This also FILLS the known gap: the
   canonical JMH CORE scenarios (find/insert/update/delete/search) get their first
   2.2.0 run — the honest JMH-to-JMH columns for the tables that had no fresh pair.
4. **The machine spec** (both manifests + the doc section): CPU (the model, the
   cores, the frequencies), RAM (the size, the type/speed if readable), the SSD
   (the model, the interface), the kernel, the JDK (the pinned version), the
   loadavg window.
5. **The methodology section** (the main page): the canonical JMH protocol (the
   forks, the warmup/measurement iterations, the quiet-machine loadavg gate, the
   WARN-console logging, the BENCH_JDK pinning, the YAML format), the driver
   windows (one scenario per JVM, the 12s windows, the READY protocol — the
   bench220 walls' method, labeled as the secondary instrument), the sweep grids,
   the honesty rules (same-instrument-only columns; the historical comparisons
   live on the history page).
6. **The head-to-head tables** (the main page's core): per scenario — 2.1.5 | 2.2.0
   | the delta — for every comparable cell (the CORE walls, the FK A/B cells, the
   search, the sweeps); the growth story section refreshed FROM THESE PAIRS (the
   round-pairs table moves to the history page as the train's internal history).
7. **The re-cite sweep**: every performance mention across EMBEDDING, GUIDE,
   AGENTS-GUIDE, README, the announcement → the head-to-head set (the WRITE220
   phase-3 method); the stale mentions point at the history page.

## Out of scope

The driver walls on v2.1.5 (the instrument post-dates the tag — recorded honestly
as not-runnable-there); new optimizations; the CI perf pins.

## Acceptance criteria

- [ ] BENCHMARKS-HISTORY.md carries ALL the historical estates (labeled); the main
      page carries NONE.
- [ ] docs/perf/bench-215-2026-12/ + bench-220-h2h-2026-12/ committed (the
      results + the manifests + the machine specs).
- [ ] The head-to-head tables complete (every comparable cell: 2.1.5 → 2.2.0 → the
      delta); the growth story refreshed from them.
- [ ] The methodology section written (both instruments); the machine spec in the
      doc + both manifests.
- [ ] Every performance citation in every doc = the head-to-head set; the task
      status flipped.

Estimate: ~2–3 sessions (mostly machine time — the JMH runs are hours; the same
mode both sides is the non-negotiable).

## References

- 79 BENCH220 (the driver walls — the secondary instrument, stays 2.2.0-side), 43
  BENCHREFRESH (the canonical method), the BENCHMARKS restructure rounds
  (cc17051 + ece4186 — superseded by this split), WRITE220 (the re-cite method).
- THE RULES: the arms FOREGROUND only (the sandboxed background = the cgroup
  -Xmx OOM); no mvn -q; one scenario per JVM (the driver); fresh-pairs-only;
  same-instrument-only columns.
