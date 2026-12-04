---
title: "[2.2.0][RELEDGER] The profiles re-measured on the leak-free tree: the endoftrain LEDGER shares are leak-era — the fresh digest set with the per-shift attribution"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-05: the 14-run matrix on the leak-free tree — the SAME instrument as the endoftrain (the JFR-attach, this time VALIDATED by the burn control: 795 samples/10s); the digest set + LEDGER.md committed under docs/perf/profile-postleak-2026-12/; THE HEADLINES: the scan_cold decode share 45→**24%** (the honest FP-9 baseline, not the leak-era 45–58%) = 67 (the thrash removal) + 63r2 (the ASCII subset); the indent leaves GONE from the write tops = 64; the lock-traffic cluster UNMASKED on the write shapes (the unpark/AQS.signalNext ~8–12%, the lockResource 9.1% = the fresh confirmation of the 13-item-3 striping candidate); **the INTERACTION FINDING: `Emitter.indent` 8% on the concurrent shape = the 64's indent cache rendered COLD by the 67's fresh-codec-per-call — reducible-candidate (a shared static cache; NOT done in 68 — the no-code round)**; the walls: point_warm **3.39M ops/s**, search_equals 522K/s, write_heavy 11.6K/s, batch_commit 29.5K/s; the fixture's non-ASCII em-dash = the data files stay UTF-8 (the fast-path's ceiling on THIS workload = the index/journal subset — the honest note); the endoftrain LEDGER carries the superseded-note; every shift attributed to a named cause, no «unattributed» rows)
---

## Summary

Three fixes landed back-to-back and invalidated every recorded profile share:

1. **IOTLLEAK-67** removed the leak that WAS the scan_cold ceiling (233→419 rounds at
   5k) — the task-27 endoftrain digests were measured on the thrash-inflated JVM: the
   GC pressure skewed every share, the decode 45–58% dominance is suspect.
2. **UTF8COLD-63 round 2** changed the read path itself (the ASCII fast-path decode in
   ALL 13 read chains; +7.4%/+5% scan_cold).
3. **WRITEATTR-64** changed the write path (the emitter indent cache; +58% on the
   scan-bound shape).

The endoftrain LEDGER's shares no longer describe the tree. This task re-runs the
27-harness on the post-fix tree, produces the fresh LEDGER with the per-shift
attribution (which movement is the leak fix, which the fast-path, which the indent
cache), and names the NEXT dominant leaves per shape — the feed into the 2.3.0 pool
and the FP-9 baseline refresh.

## Why

- The next perf target must be chosen by CLEAN shares, not leak-inflated ones — the
  67 disclosure retroactively weakened the 27-LEDGER's rankings («the decode
  45–58%» was measured while the heap thrashed).
- The FP-9 pitch depends on the baseline: the elimination case for the binary
  format is built on the decode/serialize shares — those numbers must be the
  honest, leak-free ones.
- The three known causes make this attribution VALUABLE, not just fresh: each
  shift is attributable to a named landed fix — the ledger teaches which classes
  of fixes moved which shares.

## Scope

1. **The re-run** (the task-27 harness, the same scenarios × sizes): scan_cold,
   write_heavy, batch_commit, point_warm, save_delete, search_equals,
   concurrent_writers — at 5k and 50k, on the current main (2591bdc+).
2. **The fresh evidence dir** `docs/perf/profile-postleak-2026-12/`: the digest
   files + LEDGER.md with the before/after share table vs the endoftrain LEDGER,
   each shift attributed to its cause (the leak fix / the fast-path / the indent
   cache) — the one-known-cause attribution, not just the observation.
3. **The next-dominant list**: per shape, the fresh top leaves, each labeled
   reducible-candidate / structural / intrinsic-floor — the explicit feed into
   the 2.3.0 pool (the AQS/striping item 13-3, the FP-9 baseline, the honest
   floors).
4. **The sync**: a superseded-note in the endoftrain LEDGER.md («the shares =
   the leak-era snapshot; superseded by profile-postleak-2026-12»); BENCHMARKS
   rows updated if the walls moved; the task-68 status → done with the numbers.

## Out of scope

Any new optimization (this is the measurement round — the code is NOT touched);
FP-9 itself; the AQS/striping structural work (13-item-3); the CI perf pins.

## Acceptance criteria

- [x] The fresh digest set + LEDGER.md committed under
      docs/perf/profile-postleak-2026-12/.
- [x] The before/after share table with the per-shift attribution to the three
      named causes (or honest «unattributed — investigate» rows).
- [x] The next-dominant list recorded per shape with the labels — the pool feed.
- [x] The endoftrain LEDGER carries the superseded-note; BENCHMARKS synced if the
      walls moved; the task status flipped with the numbers.

Estimate: ~0.5–1 session.

## References

- Task 67 IOTLLEAK (the leak = the ceiling; the 27 shares leak-inflated), task 63
  round 2 (the fast-path; docs/perf/utf8cold2-2026-12-05/), task 64 (the indent
  cache; docs/perf/fk-leafscan-2026-12-05/).
- Task 27 (the harness + the endoftrain LEDGER — the method and the stale base).
- The java-profiler skill (the JFR-first workflow; the measurement traps).
