---
title: "[2.2.0][BENCH220] The final pre-release benchmark pass — one coherent, current, honest number set for the whole train + the trees/fragments tuning sweep"
labels: [2.2.0-train, P1, engine, performance, release-prep]
status: done (2026-12/06, feature/2.2.0-bench220 — 4 phase commits: the walls (the 6 scenarios × 5k/50k ×2 + the 12 FK JMH cells), the claims table ×20 (CONSISTENT-BASELINE/CONSISTENT+/MOVED/N-A/UNMEASURABLE; NO regressions — the EXSURF proxy measured +1% = clean), the sweeps (t=128 the read optimum, frag 512–2048 the plateau, the small-t/frag-8 catastrophic cells quantified), BENCHMARKS.md carries the 2.2.0 release note + the evidence dir; the suite not run — no code touched; the gates: the fresh pair vs the 68 walls = +1…+8.5%)
---

> The maintainer's demand: the docs need CURRENT numbers; the train's optimization claims were measured on SIX different tree states across six weeks and BENCHMARKS.md still leads with the 2026-10/11 canonical baselines; runs FIRST — the writer task 80 consumes this)
---

## Summary

The 2.2.0 train landed ~20 optimizations with recorded A/B numbers, each measured on
its own tree state: the +59.2% write_heavy (task 24), the +61% scan_cold (25), the
leafscan cascade +92%/the constant 33×→17× (21), the ASCII fast-path +7.4%/+5% (63r2),
the indent cache +58% (64), the CANYAML −11.7% price (53), the leak-free re-profile
(68 — but BEFORE the searchfixes/srchguide/srchfix2/exsurf/btreeid rounds landed).
Since 68 the engine gained the child-join attach/propagation fixes, the enum ladder,
the exception-surface proxy, the BTreeId name-identity — none measured. The release
announcement and BENCHMARKS.md need **one coherent set measured on the final tree**.
This task: the full benchmark pass on the RC-candidate tree, the BENCHMARKS.md
refresh, and the trees/fragments tuning sweep (the data feed for the writer's
recommendations rewrite).

## Scope

1. **The core walls on the final tree** (the BENCHMARKS protocol, the manifest):
   scan_cold, write_heavy, point_warm, save_delete, batch_commit, search_equals,
   cascadeSave (children=1/10), childDelete, parentUpdate — at 5k/50k (the sweep
   sizes per the protocol). The fresh pair for EVERY number the docs cite.
2. **The claims re-statement**: the honest table «the recorded claim → the fresh
   A/B on the final tree» for each landed optimization (the deltas re-derived from
   THIS tree's arms, not copied from the round logs); any claim that does not
   reproduce = the honest row, not a quiet drop.
3. **The trees/fragments tuning sweep** (the maintainer's point 6): the t-parameter
   grid × the fragment-size rows for the guidance rewrite (the cascade economics
   post-leafscan, the scan/insert walls per (t, fragment-size) cell — the
   PERFORMANCE-RECOMMENDATIONS/BENCHMARKS data feed).
4. **BENCHMARKS.md refresh**: the 2.2.0 section with the fresh set + the evidence
   dir `docs/perf/bench220-final-2026-12/` (the digests + the manifest + the
   claims table); the stale top-level rows marked/moved honestly.
5. The FLAKY/LEDGER cross-refs if any family appears.

## Out of scope

New optimizations (measurement only — the reducible leads go to the pool); the CI
perf pins; the writer prose (task 80 owns the text).

## Acceptance criteria

- [ ] The fresh digest set + the manifest committed under
      docs/perf/bench220-final-2026-12/.
- [ ] The claims table: every recorded 2.2.0 optimization claim re-stated on the
      final tree (or the honest non-reproduction row).
- [ ] The trees/fragments sweep table committed (the (t, fragment-size) grid).
- [ ] BENCHMARKS.md carries the 2.2.0 fresh set; the task status flipped with the
      numbers.

Estimate: ~1–1.5 sessions.

## References

- The BENCHMARKS protocol + the canonical-baseline estate; the 27 endoftrain
  LEDGER + 68's postleak matrix (the method); the round evidence dirs (fk-leafscan,
  utf8cold2, fk-wall).
- THE RULES: the perf arms = FOREGROUND only (the sandboxed background = the
  cgroup-committed -Xmx OOM); no mvn -q (the verdict greps); one scenario per JVM;
  the JFR attach burn-validated (795 samples/10s on this box); fresh-pairs-only
  comparisons (the stale-tree numbers never compared raw).
