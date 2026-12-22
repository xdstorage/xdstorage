# XdStorage — Benchmarks

**This page = the CURRENT performance only.** The head-to-head set below was
measured fresh (2026-12-06) on this box: **v2.1.5 (the last 2.1.x release) vs the
2.2.0-RC**, the same instrument (`scripts/run-benchmarks.sh full` + the JMH FK A/B
+ the tuning sweeps), the same JDK, the same mode, both sides gated on the quiet
machine. Every historical number (the 2026-10/11 canonical estate, the W-4a
deltas, the round A/B pairs, the bench220 driver walls) lives on
[BENCHMARKS-HISTORY.md](BENCHMARKS-HISTORY.md) as historical
data — the BEFORE side of the claims.

**From a number to a decision:** these figures reshaped as the adoption filter —
the per-scale decision table and the boundaries — live in
[DECISION-GUIDE § The sweet spot](DECISION-GUIDE.md#the-sweet-spot-honestniche-23017).


## Current release numbers (2.3.0, the summary)

The evidence: docs/BENCHMARKS-HISTORY.md (every entry cites its run).

- **The FTS write cost is flat** (74-L2 delta segment): ~9–16 ms per
  record through the folds; the fold every 500 records = one amortized
  catalogue write. The historical linear world (16→165 ms at 78k) = the
  before-side in BENCHMARKS-HISTORY.
- **The sidecar under load** (85): the 78k live profile — the sequential
  p50 8.6 ms, 113 ops/s; the 128 clients = 374 ok + the honest 503s, 0
  lost, 0 phantom; the batch 50k one request = 7.2 s.
- **The semantic search** (86): the exact cosine kNN ~9 ms at 1k vectors,
  ~64 ms at 10k (256 dims; the 1536-dim models ≈ ×6).
- **The images**: the data-URL = the base64 ×1.37 of the source
  (148 KB jpeg → 198 KB URL); the single-fetch cap = LIMITATIONS.md R1.3.

## The machine

| Component | The spec |
|---|---|
| CPU | AMD Ryzen 9 5900X 12-Core / 24 threads (Zen 3), the clock governor default |
| RAM | 62 GiB (the 42 GiB in use at the run time — the working set of the box) |
| Disk | Samsung SSD 970 EVO Plus 1TB (NVMe, non-rotational) |
| Kernel | 5.15.0-139-generic (Ubuntu) |
| JDK | 21.0.7 (the OpenJDK, the same binary both sides — the run-benchmarks.sh default `java`) |
| The load window | the loadavg gated < 1.9 (5 stable readings × 20s) before each side; a local llama process (~0.5 core) and the desktop environment stayed up and are recorded here; a foreign runaway process was SUSPENDED (reversible) for the window |

## The methodology — the PRIMARY instrument: the canonical JMH

- `scripts/run-benchmarks.sh full` — the canonical class defaults (Fork(2),
  4×2s warmup + 5×2s measurement per fork pair), BOTH sides, the same mode, the
  same JDK, the same flags (`-Xmx2g`, the WARN-console log4j2 config — no hot-path
  file I/O), the YAML format, fragmentSize=25 (the canonical CORE = fragment-heavy
  by design, disclosed).
- The quiet-machine gate: loadavg < 2.0 enforced by the script (the refusal
  recorded); this run additionally waited for the stable decay (5 × 20s readings
  < 1.9) before each side.
- The scenarios: `XdStorageCanonicalBenchmark.*` (find/insert/update/delete +
  the batches) + `XdStorageSearchEngineBenchmark.*` (the search-engine family) —
  20 benchmarks per side. The FK A/B = a dedicated invocation (per-trial preload
  up to 10k relations — excluded from the CORE set by the nightly-shape
  criterion): cascadeSave/childDelete/parentUpdate × childrenPerParent{1,10} ×
  parents{1000,10000}, fkEnabled=true, atomicCommits=false, 1 fork.
- The results: JSON per side (`jmh-full.json`), the score = the ops/s (the
  throughput, 1 thread).

## The SECONDARY instrument: the driver walls (bench220, 2.2.0-side only)

`XdStorageProfilingDriver <scenario> <N> 12` — one scenario per JVM, the 12s
windows ×2 runs, the medians reported; the instrument POST-DATES the v2.1.5 tag —
no v2.1.5 driver walls exist (recorded; the driver walls are NOT
head-to-head comparable and are kept on the 2.2.0 side only).

## The 10⁵/2·10⁵ walls (SWEET1E5, 2026-12-15)

The decision table's ~10⁵ row measured (docs/tasks/2.3.0/24) + the 2·10⁵ row the
owner asked for («10⁵ маловато — может больше»). The SAME driver instrument
(`XdStorageProfilingDriver <scenario> <N> <window>`), the same box as the bench220
walls (24 cores), one scenario per JVM, the medians of ×2 runs; the search
scenario warms its query 20× before READY (SWEET1E5: at N=100k the cold first
search cost ~10–20 s and had consumed the whole 12 s window — the false cliff;
the warm20 line names the cold cost, the loop = the steady state).

| cell | 5·10³ | 5·10⁴ | ~10⁵ | 2·10⁵ |
|---|---|---|---|---|
| point read by id (ops/s) | 3.42M | 2.75M | **1.67–1.77M** | **495k** |
| search EQUALS steady (ops/s) | 531k | 183k | **298–380k** | **209k** |
| search warm-up (the cold first queries) | — | — | **~10–20 s degraded flow** (the ramp; [2.3.0/42](tasks/2.3.0/42-search-open-ramp.md)) | the same family |
| reopen p50 (open only, no load) | 6 ms | 12 ms | **17–18 ms** (p99 22–23, max 25–27) | — |
| single-tx save (ops/s, write_heavy) | 11.7k | 10.25k | **3.64–3.74k** (×2.8 down) | — |
| batched save, 200/tx (records/s, the fill's own rate) | 8.5k | 20.8k | **21.5–22.3k** | **22.2k** (0.045 ms/record) |
| full scan cycle (reopen+load+close) | 0.115 s | 1.33 s | **~3.0–3.3 s** | — |
| heap live-set after load | — | — | **189–215 MB measured** ≈ 1.9 KB/object (the estimate 1.4–2.0 KB confirmed; leak_probe load 3 cycles) | not probed — ≈ 2× the 10⁵ term by the linearity (the recipe: leak_probe load 3) |

The conditions: the box carried the standing llama-serve baseline (~0.5
core, load 1.7–3.6 across the runs — recorded, never mixed with the bench220
numbers); the fills ran per-JVM (the fresh `./target/profile-*` folder each run);
the single-tx save's ×2.8 step at 10⁵ = the REAL finding (the small-write flat
0.13 ms/tx line does NOT extend — batch your bulk loads, the 200/tx shape holds
flat 0.045 ms/record through 2·10⁵); the search ramp = the open follow-up, not a
wall (the steady state resumes and holds).

## The sweep grids (BOTH sides, the same grid as the 2.1.x sweeps)

`XdStorageConfigSweep all 5000`: the t ∈ {2,4,8,16,32,64,128,500} × frag=512
(the B+tree fanout); the frag ∈ {8,32,128,512,2048,8192} (the fragment size);
the search sub-suite t ∈ {8,64,500}. One JVM per suite.

## The measurement rules

- The columns = same-instrument only (the JMH-to-JMH only; the driver-vs-JMH
  forbidden — the driver walls live on the 2.2.0 side, labeled secondary).
- The historical comparisons (the 2026-10/11 canonical, the round A/B pairs) live
  on the HISTORY page, labeled.
- The fresh pairs only for the H2H deltas (both sides of every pair = THIS box,
  THIS week, THIS JDK).


## The head-to-head: 2.3.0 vs 2.2.1 (the KB-program release, 2026-12-19/20)

**2.3.0 vs 2.2.1, the same instrument** (`scripts/run-benchmarks.sh full`, the
`v2.2.1` tag in a worktree vs the main tree; both JSONs archived in
[docs/perf/bench-23-vs-221-2026-12/](perf/bench-23-vs-221-2026-12/)). The full
23-scenario table with the reading:
[bench-23-vs-221 § h2h-table](perf/bench-23-vs-221-2026-12/h2h-table.md).

**The one-line verdict: the read/search engine = the parity band (±5%); the
writes = the DELIBERATE durability trade (the durableJournal fsync per commit —
54-FASTDURABLE); the 2.3.0 wins are the capabilities 2.2.1 does not have** (the
full-text search with the RU/EN stemming and the index-scoped cards, the batch
/write 904–4,541 rec/s, the memory_* verb family, the bare-JRE artifacts).

The headline rows:

| scenario | 2.2.1 | 2.3.0 | the reading |
|---|---|---|---|
| searchByPrimaryEquals | 216,376 ops/s | 211,294 | the parity (−2%, the noise band) |
| searchByPrimaryBetweenSelective | 63,828 | 66,906 | ×1.05 — the widest win stays ahead |
| loadById_indexBaseline | 203,196 | 194,146 | the parity (−4%) |
| writeDataHeavy journalWrites=true | 9,974 | 6,957 | **the durability trade**: 2.3.0 fsyncs the COMMITTED marker per commit (54-FASTDURABLE) — 2.2.1's number was the power-loss-lossy write |
| writeDurable durableWrites=true | 59 ops/s | 44 | the same fsync story at the fully-durable end |

**What the H2H cannot show**: the entire KB program (the full-text search 47/55/58,
the batch /write 45 — 904–4,541 rec/s, the memory_* verb family, the bare-JRE
artifacts) = the capabilities 2.2.1 does not have; against them the 2.2.1 baseline
is zero. The FK A/B was not re-run for 2.3.0 (the 12-cell preloads; the FK
mechanics carried no 2.3.0 changes — recorded, not measured).

## The head-to-head: the canonical JMH CORE + the search family

| benchmark | params | v2.1.5 | 2.2.0 | delta |
|---|---|---|---|---|
| commitBatch | batchSize=10 | 1,367 | 1,309 | ×0.96 (-4.3%) |
| commitBatch | batchSize=100 | 138.4 | 142.3 | ×1.03 (+2.9%) |
| commitBatch | batchSize=1000 | 13.82 | 10.69 | ×0.77 (-22.7%) |
| commitBatch | batchSize=500 | 28.38 | 28.30 | ×1.00 (-0.3%) |
| loadById_indexBaseline |  | 213,431 | 203,687 | ×0.95 (-4.6%) |
| readOnlyTx |  | 74,432 | 76,750 | ×1.03 (+3.1%) |
| saveAndDeleteIndexedShipWithCrew |  | 464.0 | 533.3 | ×1.15 (+15.0%) |
| searchByOrTwoPrimaries |  | 173,756 | 166,248 | ×0.96 (-4.3%) |
| searchByPrimaryBetweenPagedLimit50 |  | 14,754 | 29,681 | ×2.01 (+101.2%) |
| searchByPrimaryBetweenSelective |  | 23,146 | 69,250 | ×2.99 (+199.2%) |
| searchByPrimaryBetweenWide |  | 11,774 | 16,568 | ×1.41 (+40.7%) |
| searchByPrimaryEquals |  | 206,678 | 229,706 | ×1.11 (+11.1%) |
| searchByPrimaryEqualsWithChildCriterion |  | 214,791 | 213,598 | ×0.99 (-0.6%) |
| searchByPrimaryEqualsWithFieldCriterion |  | 205,184 | 209,174 | ×1.02 (+1.9%) |
| searchByPrimaryGT |  | 14,271 | 26,793 | ×1.88 (+87.7%) |
| searchByPrimaryIn |  | 22,483 | 57,591 | ×2.56 (+156.2%) |
| searchByScanNotEqualsPrimary |  | 1,513 | 1,312 | ×0.87 (-13.3%) |
| searchByScanNullPrimaryFieldCriterion |  | 15,032 | 14,240 | ×0.95 (-5.3%) |
| updateShipRenameSearchKey |  | 1,141 | 1,434 | ×1.26 (+25.6%) |
| writeDataHeavy | journalWrites=false | 3,086 | 3,271 | ×1.06 (+6.0%) |
| writeDataHeavy | journalWrites=true | 8,105 | 10,039 | ×1.24 (+23.9%) |
| writeDurable | durableWrites=false | 8,271 | 10,094 | ×1.22 (+22.0%) |
| writeDurable | durableWrites=true | 86.81 | 59.12 | ×0.68 (-31.9%) |


**The headline reads**: the search family grew across the board — the selective
between ×3.0, the IN ×2.6, the paged between ×2.0, the GT ×1.9 (the keyed descent
+ the enum ladder + the search fixes); the writes +6…+24% (the journalless +6%, the
journalized +23.9%, the durable +22%); the save+delete +15%; the rename +25.6%.
The slower cells: the batchCommit @batchSize=1000 ×0.77 (the batched
protocol at the 1000/tx shape — the single load path), the scanNotEquals ×0.87
(the full-scan shape), the durable ×0.68 (the fsync-path change — see
BENCHMARKS-HISTORY for the 2.1.x durable baseline context). The scans beyond the
noise: the loadById_indexBaseline ×0.95, the searchByOr ×0.96 (±5% noise band).

**The FK-cost fresh pair (fk OFF vs fk ON, both 2.2.0, the same protocol):**

| benchmark | children | parents | fk OFF (2.2.0) | fk ON (2.2.0) | the FK cost |
|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 | 9,842.2 | 328.5 | **×30.0** |
| cascadeSave | 10 | 1000 | 2,607.3 | 263.1 | **×9.9** |
| cascadeSave | 1 | 10000 | 9,678.1 | 321.1 | **×30.1** |
| cascadeSave | 10 | 10000 | 2,389.4 | 237.9 | **×10.0** |
| childDelete | 1 | 1000 | 8,010.0 | 393.1 | **×20.4** |
| childDelete | 10 | 10000 | 6,062.9 | 250.8 | **×24.2** |
| parentUpdate | 1 | 1000 | 22,882.3 | 16,503.8 | ×1.4 |
| parentUpdate | 10 | 10000 | 16,833.7 | 11,515.1 | ×1.5 |

(the full 12-cell set: [`perf/bench220-final-2026-12/fk-off-digest.md`](perf/bench220-final-2026-12/fk-off-digest.md).
The reading: the parentUpdate band ×1.3–1.5 = the ≤2× band confirmed; the
cascade/delete costs = ×10–30 — the fk-off writes grew ×1.8 vs 2.1.x (the engine
journal/append fixes help the no-FK path too) while fk-on grew ×1.3, so the
RELATIVE FK price on the cascade shapes grew. The guidance stands: FK for
integrity-critical graphs, not hot write loops.)

## The head-to-head: the FK A/B (the relations)

| benchmark | children | parents | v2.1.5 | 2.2.0 | delta |
|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 | 246.2 | 328.5 | ×1.33 |
| cascadeSave | 1 | 10000 | 239.0 | 321.1 | ×1.34 |
| cascadeSave | 10 | 1000 | 106.3 | 263.1 | **×2.48** |
| cascadeSave | 10 | 10000 | 106.1 | 237.9 | **×2.24** |
| childDelete | 1 | 1000 | 332.5 | 393.1 | ×1.18 |
| childDelete | 1 | 10000 | 213.1 | 268.4 | ×1.26 |
| childDelete | 10 | 1000 | 218.2 | 283.8 | ×1.30 |
| childDelete | 10 | 10000 | 207.2 | 250.8 | ×1.21 |
| parentUpdate | 1 | 1000 | 11,890.8 | 16,503.8 | ×1.39 |
| parentUpdate | 1 | 10000 | 11,152.8 | 15,226.2 | ×1.37 |
| parentUpdate | 10 | 1000 | 9,497.7 | 12,250.0 | ×1.29 |
| parentUpdate | 10 | 10000 | 9,390.1 | 11,515.1 | ×1.23 |

All 12 cells ≥ ×1.18. The 10-children cascade = ×2.2–2.5 (the keyed descent + the
leafscan position-scan kill + the propagation fixes on top).


## The head-to-head: the trees/fragments sweeps + the STOP-findings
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


## The secondary instrument: the bench220 driver walls (2.2.0-side only)

## The current walls — the 2.2.0 RC set (BENCH220, task 79, 2026-12-06)

**This is the single source of truth for CURRENT performance numbers.** The final
pre-release pass ran on the RC-candidate tree (every 2.2.0 round merged, the EXSURF
facade proxy included). Evidence + the manifest:
[`docs/perf/bench220-final-2026-12/`](perf/bench220-final-2026-12/).

The walls (the driver's 12s windows, ×2 runs, the median; ops/s = the window total/12):

| The wall | @5k | @50k | vs the 68 walls |
|---|---|---|---|
| point_warm | **3.42M ops/s** | 2.75M ops/s | +1% |
| write_heavy | **11.72k ops/s** | 10.25k ops/s | +1% |
| search_equals | **531k ops/s** | 185.5k ops/s | +1.7% |
| batch_commit | **31.9k ops/s** | 28.1k ops/s | +8.5% |
| save_delete | 12.12k ops/s | 10.76k ops/s | — |
| scan_cold | 8.7 rounds/s (104/12s) | 0.75 rounds/s (9/12s) | the ceiling lifted (67) |

The FK walls (JMH, fkEnabled=true, atomicCommits=false):

| The benchmark | children@parents | Fresh | vs the recorded |
|---|---|---|---|
| cascadeSave | 10@1000 | **251.5 ops/s** | ≥ (consistent+) |
| cascadeSave | 1@1000 | **324.5 ops/s** | ≥ |
| childDelete | 1@1000 | **392.0 ops/s** | ≥ |
| childDelete | 10@10000 | 253.1 ops/s | ≥ |
| parentUpdate | 1@1000 | **17.1k ops/s** | consistent |

The tuning guidance from the same pass: **t=128 for read-heavy domains** (never
below t=8), **fragment 512–2048 = the plateau** (512 = the sweep's pick; the shipped
default stays 128) — the recommendation cells in the section below.

**The re-run rule:** any engine-code commit after the RC tag → re-run the walls
(the fresh pair, the same protocol) before citing numbers.


**The instrument note**: the driver post-dates the v2.1.5 tag — no v2.1.5 driver
walls exist; these walls are NOT head-to-head comparable and are kept for the
operational context only. The full set:
[`docs/perf/bench220-final-2026-12/`](perf/bench220-final-2026-12/) (the claims
re-statement table ×20 included).

## The machine-object marking (53-MACHINEOBJ, 2026-12-18)

The B-tree entities (`XdStorageBTree` + `XdStorageBTreeNode`) + the FTS catalogue
marked `@XdStorageMachineObject` — the cascade/FK skip on the engine machinery:

| Режим durableWrites | До пометки (rec/s, 300×1 saves) | После | Δ |
|---|---|---|---|
| OFF | 25.8 | 137.8–142.5 | ×5.5 |
| JOURNAL (durableJournal=true) | 27.6 | 180.6–186.1 | ×6.7 |
| FULL (durableWrites=true) | 26.9 | 188.0–189.8 | ×7.0 |

**The 43-SIDEWALL «~38 ms/commit atomic-commit durability price» = REVISED:** it
was the CASCADE+FK overhead on the B-tree entities (the public save path, 5 call
sites), not the fsync. The wall = removed by the machine flag. The instruments:
the in-process probe (the 300 sequential save/commit cycles, the 3 runs), the
estate 2294/0/0 = the correctness referee.

## The evidence dirs

- [`docs/perf/bench-215-2026-12/`](perf/bench-215-2026-12/) — the v2.1.5 side
  (jmh-full.json + the manifest + fk-h2h.json + the sweep CSVs).
- [`docs/perf/bench-220-h2h-2026-12/`](perf/bench-220-h2h-2026-12/) — the 2.2.0
  side (the same shapes) + the H2H tables (this page's sources).

## The historical estates

Everything pre-2.2.0-RC:
[BENCHMARKS-HISTORY.md](BENCHMARKS-HISTORY.md) — the canonical 2026-10/11 JMH
bodies, the W-4a deltas, the round A/B tables, the growth story of the train's
rounds (the internal history), the FP-3 cold-start study, the gotchas archive.
