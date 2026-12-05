# The final-tree walls (2026-12-06, the RC candidate main 5fdd208)

The driver's window totals (12s), x2 runs — the median ± the half-spread; the ops/s
= the totals / 12 (the 68 unit) for the direct comparison.

## N=5000

| Wall | Run1 | Run2 | Median±spread | ops/s | The 68 wall | The verdict |
|---|---|---|---|---|---|---|
| scan_cold | 103 r | 105 r | 104±1 | 8.7 r/s | — | — |
| point_warm | 40.21M | 41.79M | 41.00M ±0.79M | **3.42M/s** | 3.39M/s | CONSISTENT (+1%) |
| write_heavy | 139,639 | 141,707 | 140,673 ±1,034 | **11.72k/s** | 11.6k/s | CONSISTENT (+1%) |
| save_delete | 144,964 | 145,959 | 145,462 ±498 | 12.12k/s | — | — |
| batch_commit | 388,300 | 378,400 | 383,350 ±4,950 | **31.9k/s** | 29.5k/s | CONSISTENT (+8.5%) |
| search_equals | 6,146,919 | 6,588,083 | 6,367,501 ±220,582 | **531k/s** | 522k/s | CONSISTENT (+1.7%) |

## N=50000

| Wall | Run1 | Run2 | Median±spread | ops/s |
|---|---|---|---|---|
| scan_cold | 9 r | 9 r | 9±0 | 0.75 r/s |
| point_warm | 33.50M | 32.44M | 32.97M ±0.53M | 2.75M/s |
| write_heavy | 125,233 | 120,807 | 123,020 ±2,213 | 10.25k/s |
| save_delete | 128,237 | 130,017 | 129,127 ±890 | 10.76k/s |
| batch_commit | 336,900 | 337,500 | 337,200 ±300 | 28.1k/s |
| search_equals | 2,259,247 | 2,193,286 | 2,226,267 ±32,981 | 185.5k/s |

## The FK walls (JMH, fkEnabled=true, atomicCommits=false; the ops/s ± the JMH CI)

| Benchmark | children | parents | Fresh | The leafscan recorded | The verdict |
|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 | 324.5 ±177.7 | 231.5 | ≥ (consistent+) |
| cascadeSave | 10 | 1000 | 251.5 ±195.4 | 193.4 | ≥ (consistent+) |
| cascadeSave | 1 | 10000 | 318.2 ±367.1 | 234.6 | ≥ (consistent+) |
| cascadeSave | 10 | 10000 | 235.8 ±179.6 | 183.2 | ≥ (consistent+) |
| childDelete | 1 | 1000 | 392.0 ±120.0 | 272.9 | ≥ (consistent+) |
| childDelete | 10 | 1000 | 277.4 ±378.2 | 192.9 | ≥ (consistent+) |
| childDelete | 1 | 10000 | 272.6 ±190.2 | 165.1 | ≥ (consistent+) |
| childDelete | 10 | 10000 | 253.1 ±374.3 | 185.7 | ≥ (consistent+) |
| parentUpdate | 1 | 1000 | 17,113 ±619.7 | ~15k (BENCHMARKS) | consistent |
| parentUpdate | 10 | 1000 | 12,597 ±5113.4 | ~12k (BENCHMARKS) | consistent |
| parentUpdate | 1 | 10000 | 16,203 ±1713.7 | — | — |
| parentUpdate | 10 | 10000 | 11,745 ±3329.2 | — | — |

## THE EXSURF-PROXY TRIAGE (the task's special focus)

**No regression.** point_warm (the per-call facade path — every call crosses the
EXSURF JDK proxy) = 3.42M/s vs the 68's 3.39M = **+1%** — inside the noise. The
write_heavy = 11.72k/s vs 11.6k = +1%. The proxy is neutral on the operation walls.
