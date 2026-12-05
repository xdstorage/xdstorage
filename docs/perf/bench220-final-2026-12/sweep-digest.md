# The trees × fragments sweep (2026-12-06, n=5000, the same grid as the 2.1.x sweeps)

The driver: XdStorageConfigSweep tsweep|fragsweep|search 5000 (one JVM per suite).
The raw CSVs: tsweep.csv / fragsweep.csv / search.csv (this dir).

## The t-grid (the B+tree node fanout, frag=512, n=5000)

| t | insert ops/s | reopen ms | coldFind µs/op | deleteAll ms |
|---|---|---|---|---|
| 2 | 2,201 | 37.98 | 1101.0 | 2325.9 |
| 4 | 13,009 | 19.08 | 420.9 | 471.0 |
| 8 | 27,884 | 12.11 | 218.0 | 243.4 |
| 16 | 43,929 | 11.09 | 133.0 | 177.2 |
| 32 | 42,237 | 10.37 | 73.2 | 146.8 |
| 64 | 43,839 | 9.74 | 52.9 | 110.8 |
| **128** | **46,438** | 9.43 | **43.7** | 122.0 |
| 500 | 45,111 | 9.75 | 57.1 | 230.4 |

## The fragment-size grid (the hash entity, t n/a, n=5000)

| frag | insert ops/s | reopen ms | coldScan ms | updateAll ms | deleteAll ms |
|---|---|---|---|---|---|
| 8 | 16,597 | 17.91 | 248.2 | 85.4 | 93.5 |
| 32 | 51,853 | 11.95 | 51.8 | 41.9 | 45.7 |
| 128 | 69,117 | 9.71 | 46.0 | 37.0 | 35.2 |
| 512 | 76,046 | 9.35 | 45.0 | 37.1 | 30.7 |
| **2048** | **78,566** | 10.02 | 43.0 | 35.5 | 29.1 |
| 8192 | 75,242 | 9.52 | 44.2 | 34.8 | 29.5 |

## The observations (the data for the task-80 recommendations; no prose here)

1. The t economics post-leafscan: the insert plateau STARTS at t=16 (43.9k/s — t=8
   = 63% of the plateau, t=4 = 30%, t=2 = 5%). The read optimum = **t=128**
   (coldFind 43.7 µs/op; t=64 = 52.9 = −17% the worse; t=500 degrades the read
   (57.1) AND the delete (230 ms) — past the optimum).
2. The small-t cascade economy: t=2 deleteAll = 2325.9 ms vs t=64 = 110.8 ms —
   the **21× spread** survives the leafscan round (the leafscan fixed the position
   scans, not the small-t node churn). Never below t=8.
3. The fragment economy: the insert plateau = frag 512–2048 (76.0–78.6k/s); frag=8
   = the catastrophic cell (16.6k/s insert, the 5.5× coldScan, the 2.3× delete);
   frag=8192 = flat-to-negative. **512 remains the canonical default; 2048 = a
   marginal +3% insert, within the run noise.**
4. The FK cascade walls (see walls-digest.md): the fresh cascadeSave cells ≥ the
   leafscan's recorded (+8…+40% — the leafscan wins ABSORBED and slightly grown);
   the constant = **~17× as recorded** (100.7 → 193.4 pre/post = the recorded; the
   fresh 251.5 extends it).
5. The search-tree t (the search suite, t=8/64/500 @2500): the deltas within the
   run noise — the search walls are NOT t-sensitive at this scale (the search
   seek = the tree descent, the fanout matters only past ~50k).
