# The trees/fragments sweep head-to-head (the same grid both sides, n=5000)

## The t-grid (frag=512)

| t | v2.1.5 insert | 2.2.0 insert | Δ | v2.1.5 coldFind µs/op | 2.2.0 | v2.1.5 deleteAll ms | 2.2.0 |
|---|---|---|---|---|---|---|---|
| 2 | 2,304 | 2,133 | ×0.93 | 1,210 | 1,083 | 2,536 | 2,435 |
| 4 | 13,569 | 12,736 | ×0.94 | 364 | 436 | 612 | 496 |
| 8 | 28,021 | 26,913 | ×0.96 | 186 | 217 | 200 | 274 |
| 16 | 40,000 | 31,566 | ×0.79 | 117 | 117 | 124 | 193 |
| 32 | 44,139 | 33,901 | ×0.77 | 82 | 74 | 137 | 156 |
| 64 | 39,081 | 44,792 | ×1.15 | 97 | 66 | 77 | 112 |
| 128 | 36,437 | 39,872 | ×1.09 | 56 | 42 | 78 | 120 |
| 500 | **4,781** | **43,837** | **×9.17** | 54 | 60 | 139 | 209 |

## The frag-grid (the hash entity)

| frag | v2.1.5 insert | 2.2.0 insert | Δ | v2.1.5 coldScan ms | 2.2.0 | v2.1.5 deleteAll ms | 2.2.0 |
|---|---|---|---|---|---|---|---|
| 8 | 37,047 | 22,140 | ×0.60 | 137.6 | 153.0 | 69.1 | 84.5 |
| 32 | 53,988 | 57,689 | ×1.07 | 102.5 | 55.9 | 34.4 | 42.5 |
| 128 | 109,793 | 72,208 | ×0.66 | 68.1 | 46.4 | 26.5 | 30.3 |
| 512 | 114,255 | 73,893 | ×0.65 | 65.0 | 48.7 | 25.5 | 36.2 |
| 2048 | 115,080 | 73,963 | ×0.64 | 63.3 | 44.8 | 25.6 | 32.5 |
| 8192 | 111,339 | 77,460 | ×0.70 | 63.4 | 59.0 | 25.3 | 44.5 |

## The STOP-findings (2.1.5 faster — surfaced, not silenced)

1. **t=500 (×9.17 IN FAVOR of 2.2.0 — the inverse finding)**: the 2.1.5's insert at
   the extreme fanout = 4,781 ops/s (the t=2-level catastrophe); the 2.2.0 = 43,837
   — a ×9.2 fix the train never claimed. The probable carrier: the node-mutation
   rounds (NODESNAP-66's monitor discipline, the leafscan iterators). Worth a
   targeted look in 2.3.0 (the claim = free).
2. **The hash-entity insert ×0.60–0.70 FOR 2.1.5** (the 2.2.0 slower): the 2.2.0's
   hash insert = 72–77k vs the 2.1.5's 110–115k. The candidates: the CANYAML
   canonical writer (the disclosed −11.7% does NOT cover ×0.65 = −35%), the EXSURF
   facade proxy on the per-record save path, the fresh-codec. THE TRIAGE LEAD → the
   2.3.0 pool: the one-variable A/B (the proxy off / the CANYAML off). The
   counterweight: the 2.2.0's coldScan = ×1.3–1.4 FASTER on the same cells.
3. **The mid-t insert ×0.77–0.96**: the same write-side price family (the t-grid
   cells at 16–32); the reads (the coldFind) = BETTER in the 2.2.0 at t ≥ 64
   (66–42 vs 97–56).
