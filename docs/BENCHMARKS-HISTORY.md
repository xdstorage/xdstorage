# XdStorage — Benchmarks HISTORY

**Everything on this page is HISTORICAL DATA**: the numbers
measured on the tree states of their own eras (2026-10 … 2026-12-05), NOT the
current release. The current performance = [BENCHMARKS.md](BENCHMARKS.md) — the
head-to-head v2.1.5 vs 2.2.0-RC set measured fresh on one box, one instrument
(2026-12-06). The historical estates below are kept as the BEFORE side of
the train's claims and as the method archive.

---

## 2026-12-22: 86 VECTOR — the exact cosine kNN latency (v1, brute-force)

The probe: the 256-dim vectors (float32 LE via the blob store), the warm
queries, the exact scan through the blob files:

| The vectors | The ms per query |
|---|---|
| 1 000 | **9.2** |
| 10 000 | **64** |

The linear scaling (10× the vectors ≈ 7× the time — the blob reads
dominate, the cosine arithmetic is trivial). THE 1536-DIM MODELS: ~6×
the dimension cost → ~400 ms per query at 10k vectors — the honest
boundary where the v2 approximate-index round starts to matter. Our KB
corpora (the hundreds-to-low-thousands records) sit deep in the
comfortable zone.

---

## 2026-12-22: 85 — the live load run against the fixed sidecar (78k records)

The PR 299 load client (scripts/sidecar-load.py), the full profile: the
sequential 2000, the parallel 8/32/128 clients, the mixed 16+16 for 20 s,
the batches to 50k, the same-record hot updates, the bad-input table, the
full read-back verification. THE FRESH ENGINE + THE FRESH TOOLS (74-L2 +
85 both live). The sidecar started WITHOUT the -D nodelay flag (S1 proved:
the health at 0.9 ms — the sidecar sets the property itself).

| The phase | The external audit (pre-fix) | The live run (post-fix) |
|---|---|---|
| sequential p50 @78k | 16→165 ms, 58→6 ops/s (linear) | **8.6 ms flat, 113 ops/s** |
| 32 clients | the unbounded queue, the latency growth | **134 ops/s, 0 errors** |
| 128 clients | a quarter timed out SILENTLY | **374 ok + 3594 honest 503 + Retry-After** |
| committed-after-abandon | 148 writes | **0 phantom** (the read-back proof) |
| integrity | 78 206 acked, 0 lost | **78 061 acked, 0 lost** |
| batch 50k one request | — | 7.2 s (6 900 rec/s) |
| verify | OK | **OK, 0 findings** |

The 128-clients phase is the S3 story: the saturation answers 503 +
Retry-After instead of the silent wait; the clients that back off lose
nothing (the idempotency key makes their retry twin-free). The sequential
flatness is the 74-L2 story: the same 8.6 ms p50 at 2k and at 78k.

**THE OPERATIONS LESSON (the two false starts)**: the sidecar jar EMBEDS
the engine classes (the tools jar carries its own copy of the engine's
machinery) — rebuilding the tools jar AFTER the engine's mvn install is
MANDATORY, otherwise the sidecar runs the STALE embedded manager while the
fresh jar sits unused in the classpath tail. Two runs were burned on it
(the write cost grew linearly and the delta file never appeared — the
symptoms that name the stale-code disease exactly).

---

## 2026-12-22: 74-L2 — the delta segment flattens the FTS write cost

The probe: 400 documents × ~200-word bodies, the fold threshold 100, the
chunk times per 100 records (the JIT-fair second run on a fresh base):

| The chunk | 1 | 2 | 3 | 4 |
|---|---|---|---|---|
| 100-record batch | 290 ms | 292 ms | 362 ms | 420 ms |

**The growth = ×1.45 over 400 records** — flat against the pre-L2 linear
catalogue rewrite (the external load test measured the linear world: 16→165
ms per save at 78k records, 58→6 ops/s). The mild residual growth = the
B-tree id index and the data folder, not the FTS catalogue. ~3–4 ms per
record through the folds. The write now lands in the kilobyte delta; the
base catalogue rewrites once per fold (100 records at this setting).

---

## 2026-12-22: 82 BLOB — the blob mode vs base64-in-YAML (the first numbers)

The probe: 50 records × 200KB binary, one batch transaction, the cold
reopen load-all; the quiet machine, the isolated run (the first pass ran
against the gate in flight — the timings died, the clean rerun confirms).
The A-side = `@XdStorageBlob byte[]` (the side files); the B-side = the
conventional `String imageB64` in the record YAML.

| The metric | blob side files | base64 in YAML | The read |
|---|---|---|---|
| save, 50×200KB batch | 2177 ms | 263 ms | the blob pays ×8: the per-record file create + the sha256 |
| cold load-all | 960 ms | 220 ms | the bytes materialize from the side files |
| folder size | **10 148 KB** | 13 479 KB | the base64 = the ×1.37 inflation confirmed |
| dedup (the same image ×50) | **347 KB** | — | the naive 10 000 KB → **×29** |

The read: the blob mode trades the per-record write speed for the folder
compactness, the free dedup and the greppable records. For the
attachment-class workloads (the occasional screenshot into the KB notes)
the trade is right; the bulk-import path can amortize later (the task
file's open note).

**THE CORRECTION (2026-12-22, the close-out probe):** the ×8 save delta was
a MEASUREMENT ARTIFACT — the first run paid the JVM's cold start (the JIT +
the lazy engine paths). The fair both-orders rerun: the blob run1 = 1991ms,
**run2 = 803ms (16 ms/record)** vs the text control = 412ms (8 ms/record) —
**the warm delta = ×2, not ×8**. The micro breakdown: the sha256 of 200KB =
0.16 ms, the raw side-file write = 0.26 ms — the blob machinery itself is
trivial; the remaining delta = the extra serialization pass (the fragment +
the journal payload both walk writeObjectData) and the test's own image
generation. The amortization item closes as measured: the safe deferral
(the blobs queued until the commit) was REJECTED — it trades the
write-ahead guarantee (the blob always precedes the record commit) for
~7 ms/record, and the crash in the deferral window loses the blob
permanently (the replayed journal carries the hash, not the bytes). The
eager write stays: the rollbacks leave only the sweepable orphans, the
crashes leave nothing missing.

---

## 2.1.x → 2.2.0: the growth story (read this first)

The train's measured wins, each an same-tree A/B from its own round; the
fresh absolutes from the final-tree pass (the section below). **The net: the FK
cascade ~2.5×, the write path +59% ops at −43% CPU/op, the cold load +61% and +7.4%
with the leak ceiling lifted ~1.8×, the warm reads at the 3.4M ops/s structural
floor — and ZERO regressions across the whole train** (the claims table: 18
CONSISTENT rows, 1 MOVED → the 2.3.0 pool, the rest correctness/docs rows; the
EXSURF facade proxy absorbed at +1%, inside the noise).

| The family | Before | After | The delta | The round |
|---|---|---|---|---|
| FK cascadeSave (c10@1k) | 100.7 ops/s | **193.4 → 251.5 fresh** | **×1.9 → ×2.5 total**; the relation-count constant **33× → 17×** | 21 + 79 |
| FK childDelete (c1@1k) | 272.9 ops/s | **392.0 fresh** | ×1.4 | 21 + 79 |
| Write path (write_heavy) | the pre-24 arm | **11.72k ops/s** | **+59.2% ops, −43% CPU/op** (the realpath-per-append kill) | 24 |
| Cold load (scan_cold) | the pre-25 arm | 104 rounds/12s (8.7 r/s) | **+61%** (25) **+7.4%/+5%** (63r2), the leak ceiling **233→419 rounds (~×1.8)** lifted (67) | 25 + 63r2 + 67 |
| Warm reads (point_warm) | — | **3.42M ops/s** | the structural floor confirmed; the EXSURF proxy +1% = inside the noise | 68 + 78 |
| batch_commit | 29.5k ops/s | **31.9k ops/s** | +8.5% | 68 → 79 |
| search_equals | 522k ops/s | **531k ops/s** | +1.7% | 68 → 79 |
| The readability price (CANYAML) | the cold load −11.7% | won back by the fast-path | the price, paid and recovered | 53 + 63r2 |
| The emitter indent cache | +58% serial | MOVED on the concurrent shape (the 67 interaction) | the reducible lead → the 2.3.0 pool | 64 + 67 |

Notes: every Before → After pair = the same-tree A/B measured in its own round
(the fresh-pairs-only rule — the canonical JMH tables below are a DIFFERENT
instrument and are never compared raw against these). The full 20-row claims
table, the sweeps and the manifests: [`docs/perf/bench220-final-2026-12/`](perf/bench220-final-2026-12/).

## Canonical baseline — 2.1.x HISTORICAL (the unified estate — BENCH, docs/tasks/2.1.0/13)

**The historical comparison base (2026-10/11) — NOT the current state.** The
2.1.0-era canonical tables below are GENERATED from full-run JMH JSON by
`scripts/render-bench-baseline.py` — never hand-typed — and bind to the archived
result set + run manifest in
[`docs/perf/canonical-baseline-2026-11-21/`](perf/canonical-baseline-2026-11-21/) — the 2.1.0
release set (BENCHREFRESH, task 43: the full train feature set, the FK engine idling on the
canonical entities; JDK/CPU/loadavg/flags inside `manifest.json`). The predecessor sets are
preserved for the delta record:
[`canonical-baseline-2026-10-24/`](perf/canonical-baseline-2026-10-24/) (git rev `dffaf9b`)
and [`canonical-baseline-2026-10-22/`](perf/canonical-baseline-2026-10-22/). They remain
the BEFORE side of every 2.2.0 optimization claim (the claims table in
`bench220-final-2026-12/` cites them).

- **Run:** `bash scripts/run-benchmarks.sh [quick|full|sweep]` — the ONE entry point. It owns
  the conditions protocol: quiet-machine loadavg gate, WARN-console logging with no hot-path
  file I/O (`docs/perf/benchmark-log4j2.xml`, passed explicitly — immune to the suite's config
  reshuffles), YAML format, disclosed config flags, JSON results + manifest.
  **Pin the JDK** with `BENCH_JDK=/path/to/jdk` (optional env): the manifest records the
  version of the binary that ACTUALLY ran and its source (parameter or PATH default), so
  the documented 'JDK 21.0.7' condition is provable, not assumed.

### The trees/fragments guidance (the 2026-12-06 sweep — the recommendation cells)

| The knob | The recommendation | The sweep cell |
|---|---|---|
| B+tree fill factor `t` | **t=128 for read-heavy domains** (the read optimum); the insert plateau starts at t=16; **never below t=8** (the small-t node churn: t=2 delete-all = 21× the t=64 cost) | tsweep: t=128 coldFind 43.7 µs/op vs t=64 52.9 (−17%); t=2 deleteAll 2325.9 ms vs t=64 110.8 ms |
| Fragment size | **512–2048 = the plateau** (76.0–78.6k ops/s insert); **512 = the canonical default** per the sweep's verdict (2048 = +3%, within the noise); **frag=8 = the catastrophic cell** (21% of the plateau insert, the 5.5× cold scan, the 2.3× delete); the shipped engine default stays 128 — raise for the insert-heavy domains | fragsweep: frag=2048 78,566 ops/s; frag=8 16,597 ops/s, coldScan 248.2 ms (5.5× the plateau's 45.0) |
| FK cascade sizing | **the flat constant ~17× vs FK-off** (the leafscan killed the O(relations) scan; the fresh walls 235.8–324.5 ops/s extend the recorded 193.4) — size the relation counts to the constant, not to the old 33× | the FK JMH cells (walls-digest.md) + BENCHMARKS § the 2.2.0 update |
| The search-tree `t` | not `t`-sensitive at this scale (the seek = the descent; the fanout matters past ~50k) — the §7 default stands | search.csv: t=8/64/500 within the run noise @2500 |

Evidence: docs/perf/bench220-final-2026-12/ (sweep-digest.md + the CSVs; the driver =
`XdStorageConfigSweep`, n=5000, the same grid as the 2.1.x sweeps).

- **Conditions of this baseline:** 2026-11-21, JDK 21.0.7 (the pinned `BENCH_JDK`; the manifest
  records the binary that actually ran), quiet-machine loadavg gate, WARN-console logging.
  **Machine (performance-critical profile):** AMD Ryzen 9 5900X
  (12 cores / 24 threads, Zen 3), 64 GB RAM, NVMe SSD (Samsung 970 EVO Plus 1 TB,
  non-rotational), ext4, Ubuntu 20.04 (kernel 5.15). The NVMe/ext4 pair matters directly
  for the durability numbers: the `writeDurable` scenario's fsync cost is an NVMe-ext4
  fsync — an HDD or a different filesystem shifts that scenario materially. **This baseline
  carries the full 2.1.0 feature set** — the W-4a id-index journal, the W-4b search-key
  journal, the W-4c shutdown checkpoint, the TREEOVERLAY write path and the commit-time
  revalidation; the FK engine idles on the canonical entities (no FK relations — its cost is
  measured separately, the FK A/B subsection below). The 2026-10-22 set
  ([`docs/perf/canonical-baseline-2026-10-22/`](perf/canonical-baseline-2026-10-22/)) is the
  pre-W-4a before-picture and is preserved for the comparison below.
- **Quick-mode budget:** the task's cap is ≤ 15 min for the whole quick suite; the FULL run
  measured **~2.5 min** wall clock (2026-10-24). Quick runs are strictly cheaper (1 iteration
  per scenario).
- **Families:** `XdStorageCanonicalBenchmark` (the CORE scenarios) and
  `XdStorageSearchEngineBenchmark` (the search-engine scenario family). The plain-Java config
  sweep (`performance/sweep/XdStorageConfigSweep`) stays a separate harness by design (PERF
  §2) — run it via `scripts/run-benchmarks.sh sweep`; its numbers are never merged into JMH
  tables.

#### Reading the CORE scenarios (post-W-4a vs the 2026-10-22 baseline)

- **The write wall is gone (W-4a, task 32).** `writeDataHeavy`: 3,098 ops/s with the data
  journal OFF and **8,967 ops/s with it ON** — was 348/370. The hash id-index commit journal
  removed the O(N) full-file index rewrite from every write commit; both journal arms benefit
  (8.9× / 24×), and the journal-ON arm now wins ~2.9× on this shape (both paths are delta
  appends; the OFF arm still pays checkpoint rewrites).
- **`writeDurable` OFF 8,812 / ON 82 ops/s — the fsync multiplier on this 10-24 set is ~107×** (was ~8×):
  the non-fsync path got 24× faster while the fsync path is bound by per-file fsyncs.
  (The 2026-11-21 canonical set measures ~95× — the delta table below.)
  `durableWrites` remains off by default; the statement is that it is now an even
  bigger lever than before.
- **`commitBatch`: the per-commit fixed cost is gone.** 2,435 / 310 / 62 / 31 tx/s at batch
  10/100/500/1000 (was 116/35/15/11) — but in OBJECTS/s the curve is now **flat**: ~24k–31k
  objects/s at every batch size (was 1.2k→11k). Batching is no longer required for
  throughput; it remains useful for latency-sensitive small writes.
- **`readOnlyTx` 78.5k ops/s** (was 63.6k, +23% — within the noise band, and read-only
  transactions do not touch index resources; flat is the reading).
- **Search family flat within noise; `updateShipRenameSearchKey` +9%** (1,858 → 2,028): the
  rename path rewrites search key-tree nodes, which W-4a does not cover — the W-4b
  logical-op journal is the designed fix and is the next write-path phase.
- `saveAndDeleteIndexedShipWithCrew` +3% (731 → 752) — flat as expected: the benchmark
  dataset is tiny (N≈400), where the wall was invisible. **The scaling evidence lives in
  [`docs/perf/w4a-write-scaling.md`](perf/w4a-write-scaling.md): the small-write cost at
  N=50 000 went 64.9 → 0.13 ms/tx (~500×), now flat across the design point.**

#### Before/after W-4a (the index journal) — full canonical delta

Generated by comparing the archived result sets (2026-10-22 vs 2026-10-24, same machine
class, same protocol). Deltas beyond the error bars are marked; everything else stays within the error bars
noise.

| Scenario | Params | before (10-22) ops/s | after (10-24) ops/s | delta |
|---|---|---:|---:|---|
| `commitBatch` | batchSize=10 | 116 | 2,435 | **+2005%** |
| `commitBatch` | batchSize=100 | 35 | 310 | **+788%** |
| `commitBatch` | batchSize=1000 | 11 | 31 | +192% |
| `commitBatch` | batchSize=500 | 15 | 62 | +308% |
| `loadById_indexBaseline` | — | 215,095 | 231,033 | +7% |
| `readOnlyTx` | — | 63,574 | 78,509 | +23% |
| `saveAndDeleteIndexedShipWithCrew` | — | 731 | 752 | +3% (flat; tiny N) |
| `searchByOrTwoPrimaries` | — | 183,305 | 184,424 | +1% |
| `searchByPrimaryBetweenPagedLimit50` | — | 15,539 | 17,846 | +15% |
| `searchByPrimaryBetweenSelective` | — | 23,974 | 24,191 | +1% |
| `searchByPrimaryBetweenWide` | — | 11,351 | 12,484 | +10% |
| `searchByPrimaryEquals` | — | 228,154 | 226,828 | -1% |
| `searchByPrimaryEqualsWithChildCriterion` | — | 223,649 | 226,502 | +1% |
| `searchByPrimaryEqualsWithFieldCriterion` | — | 220,661 | 229,752 | +4% |
| `searchByPrimaryGT` | — | 15,054 | 14,312 | -5% |
| `searchByPrimaryIn` | — | 22,758 | 22,427 | -1% |
| `searchByScanNotEqualsPrimary` | — | 1,563 | 1,569 | +0% |
| `searchByScanNullPrimaryFieldCriterion` | — | 15,537 | 16,428 | +6% |
| `updateShipRenameSearchKey` | — | 1,858 | 2,028 | +9% (W-4b pending) |
| `writeDataHeavy` | journalWrites=false | 348 | 3,098 | **+790%** |
| `writeDataHeavy` | journalWrites=true | 370 | 8,967 | **+2321%** |
| `writeDurable` | durableWrites=false | 367 | 8,812 | **+2301%** |
| `writeDurable` | durableWrites=true | 47 | 82 | +74% |

#### Canonical tables (generated; full mode; result set 2026-11-21-104837 — BENCHREFRESH, task 43)

The 2.1.0 release set: everything the train ships is in (the FK engine idles on these
entities — no FK relations — but the W-4b search-key journal, the W-4c shutdown
checkpoint, the TREEOVERLAY write path and the commit-time revalidation are all in).
Generated from the JMH JSON by scripts/render-bench-baseline.py; the manifest +
the attribution notes in docs/perf/canonical-baseline-2026-11-21/.

#### `XdStorageCanonicalBenchmark`

| Scenario | Params | ops/s ± error |
|---|---|---|
| `commitBatch` | batchSize=10 | 1,393 ± 424 |
| `commitBatch` | batchSize=100 | 143 ± 49 |
| `commitBatch` | batchSize=1000 | 14 ± 4 |
| `commitBatch` | batchSize=500 | 29 ± 10 |
| `readOnlyTx` | — | 71,055 ± 9,443 |
| `writeDataHeavy` | journalWrites=false | 3,070 ± 195 |
| `writeDataHeavy` | journalWrites=true | 8,055 ± 584 |
| `writeDurable` | durableWrites=false | 7,867 ± 620 |
| `writeDurable` | durableWrites=true | 82 ± 8 |

#### `XdStorageSearchEngineBenchmark`

| Scenario | Params | ops/s ± error |
|---|---|---|
| `loadById_indexBaseline` | — | 216,857 ± 8,011 |
| `saveAndDeleteIndexedShipWithCrew` | — | 599 ± 16 |
| `searchByOrTwoPrimaries` | — | 186,991 ± 14,983 |
| `searchByPrimaryBetweenPagedLimit50` | — | 15,918 ± 842 |
| `searchByPrimaryBetweenSelective` | — | 23,857 ± 1,455 |
| `searchByPrimaryBetweenWide` | — | 12,142 ± 532 |
| `searchByPrimaryEquals` | — | 224,962 ± 15,947 |
| `searchByPrimaryEqualsWithChildCriterion` | — | 236,728 ± 20,940 |
| `searchByPrimaryEqualsWithFieldCriterion` | — | 226,975 ± 15,053 |
| `searchByPrimaryGT` | — | 15,123 ± 1,349 |
| `searchByPrimaryIn` | — | 23,118 ± 630 |
| `searchByScanNotEqualsPrimary` | — | 1,480 ± 79 |
| `searchByScanNullPrimaryFieldCriterion` | — | 15,306 ± 525 |
| `updateShipRenameSearchKey` | — | 1,701 ± 111 |

#### The delta vs BOTH predecessors (generated; task 43)

| Scenario | Params | 2026-10-24 | 2026-10-22 | 2026-11-21 (new) | 2026-11-21 vs 2026-10-24 | 2026-11-21 vs 2026-10-22 |
|---|---|---|---|---|---|---|
| `commitBatch` | batchSize=10 | 2,435 | 116 | 1,393 | 0.57× ⚠️ | 12.04× ↑ |
| `commitBatch` | batchSize=100 | 310 | 35 | 143 | 0.46× ⚠️ | 4.08× ↑ |
| `commitBatch` | batchSize=1000 | 31 | 11 | 14 | 0.45× ⚠️ | 1.30× |
| `commitBatch` | batchSize=500 | 62 | 15 | 29 | 0.47× ⚠️ | 1.91× ↑ |
| `loadById_indexBaseline` | — | 231,033 | 215,095 | 216,857 | 0.94× | 1.01× |
| `readOnlyTx` | — | 78,509 | 63,574 | 71,055 | 0.91× | 1.12× |
| `saveAndDeleteIndexedShipWithCrew` | — | 752 | 731 | 599 | 0.80× | 0.82× |
| `searchByOrTwoPrimaries` | — | 184,424 | 183,305 | 186,991 | 1.01× | 1.02× |
| `searchByPrimaryBetweenPagedLimit50` | — | 17,846 | 15,539 | 15,918 | 0.89× | 1.02× |
| `searchByPrimaryBetweenSelective` | — | 24,191 | 23,974 | 23,857 | 0.99× | 1.00× |
| `searchByPrimaryBetweenWide` | — | 12,484 | 11,351 | 12,142 | 0.97× | 1.07× |
| `searchByPrimaryEquals` | — | 226,828 | 228,154 | 224,962 | 0.99× | 0.99× |
| `searchByPrimaryEqualsWithChildCriterion` | — | 226,502 | 223,649 | 236,728 | 1.05× | 1.06× |
| `searchByPrimaryEqualsWithFieldCriterion` | — | 229,752 | 220,661 | 226,975 | 0.99× | 1.03× |
| `searchByPrimaryGT` | — | 14,312 | 15,054 | 15,123 | 1.06× | 1.00× |
| `searchByPrimaryIn` | — | 22,427 | 22,758 | 23,118 | 1.03× | 1.02× |
| `searchByScanNotEqualsPrimary` | — | 1,569 | 1,563 | 1,480 | 0.94× | 0.95× |
| `searchByScanNullPrimaryFieldCriterion` | — | 16,428 | 15,537 | 15,306 | 0.93× | 0.99× |
| `updateShipRenameSearchKey` | — | 2,028 | 1,858 | 1,701 | 0.84× | 0.92× |
| `writeDataHeavy` | journalWrites=false | 3,098 | 348 | 3,070 | 0.99× | 8.82× ↑ |
| `writeDataHeavy` | journalWrites=true | 8,967 | 370 | 8,055 | 0.90× | 21.75× ↑ |
| `writeDurable` | durableWrites=false | 8,812 | 367 | 7,867 | 0.89× | 21.44× ↑ |
| `writeDurable` | durableWrites=true | 82 | 47 | 82 | 1.00× | 1.74× ↑ |

**Reading the delta (the attribution work is part of the record — task 43's
"every >10-15% move explained" criterion):**

1. **The commitBatch ⚠️ rows are a MACHINE-STATE DRIFT artifact, NOT a code
   regression.** The attribution A/B (the same single-fork protocol, the same box, the
   same day): the OLD baseline rev dffaf9b re-run TODAY reproduces 1,543 ops/s
   (batch=10) — NOT the archived 2,435 — while TODAY's HEAD measures 1,458. The
   same-code delta is **-5% (noise)**; the archived-vs-new gap comes from the October
   run's system state. The method's self-check: dffaf9b-today FAILS to reproduce its
   own archive on commitBatch while it DOES reproduce it on the search-write scenarios
   (781 vs the archive's 752) — the drift is scenario-dependent (the batch shapes are
   the most machine-state-sensitive: allocation rate + GC timing).
2. **The ONE real code regression: `saveAndDeleteIndexedShipWithCrew` -24%**
   (dffaf9b-today 781 → HEAD-today 596; the old rev reproduces its archive's 752, so
   the drop is code, not machine). The suspect layers are the 2.1.0 correctness wave
   on the indexed-write path: the TREEOVERLAY staging/apply on the index B+trees (the
   convoy fix's price — 24,810 phantoms → 0, the concurrent FKBENCH 0.8 → 121-158
   tx/s) and the W-4b search-key journal writes. The absolute cost stays small
   (599 ships/s); the trade bought correctness + concurrent throughput. Tracked in the
   task-53 W-4 ledger (the post-release optimization candidates).
3. **`updateShipRenameSearchKey`: the archived -16% resolves to -8% code-level**
   (dffaf9b-today 1,866 ≈ the archive's 2,028; HEAD-today 1,723) — mostly machine
   drift, a small real residual from the same layers as (2).
4. **The reads are flat** (every search/read scenario within ±6%): the wave did not
   tax the read paths.
5. **The W-4a gains CONFIRMED on the new set** (the W4-DESIGN acceptance): the journal
   on/off ratio = 8,055/3,070 = **2.6×** (was 2.9×); the writeDurable fsync ratio is
   intact (7,867/82 ≈ 95×, was ~107× — fsync-dominated, noise-immune).
6. **The FK engine does NOT tax these scenarios**: the canonical entities carry no FK
   relations (the engine idles — disclosed in the manifest); the FK cost is measured
   separately by the FK A/B subsection below (the linear 23-160× term fixed by the
   task-21 keyed descent; the remaining flat constant on the relation-write shapes —
   the follow-up round's finding).


#### `XdStorageForeignKeyBenchmark` (the FK-cost A/B — FKBENCH, task 50)

The foreign-key engine's cost, isolated by the A/B (the SAME annotated entity graph with
`enableForeignKeys` on/off; the `plain` arm = the un-annotated twin graph, FK off — the
cascade-vs-engine decomposition: `fk_on − fk_off` = the FK engine, `fk_off − plain` = the
AutoSave cascade). **Generated** from the JMH JSON by scripts/render-fk-bench-table.py
(the dedicated invocation — NOT part of the canonical full run: the per-trial preload
would multiply the nightly smoke's runtime; see run-benchmarks.sh)
(the result set 2026-11-21-074706-fkbench*, the manifest in target/bench-results/ —
JDK 21.0.7, 1 fork, 3×2s warmup + 5×2s measurement, WARN-console logging, YAML, the
fragment 100, the disclosed protocol deviations in the task file).

| Shape | children | parents (relations) | plain | fk OFF | fk ON (2.1.x) | FK degradation | **fk ON (2.2.0 fresh)** | **2.1.x → 2.2.0** |
|---|---|---|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 (1k rel) | 5,558 | 5,422 | 258 | **21.0×** | **324.5** | **×1.3** |
| cascadeSave | 10 | 1000 (10k rel) | 1,984 | 2,304 | 105 | **22.0×** | **251.5** | **×2.4** |
| cascadeSave | 1 | 10000 (10k rel) | 5,895 | 5,714 | 236 | **24.2×** | **318.2** | **×1.3** |
| cascadeSave | 10 | 10000 (100k rel) | 1,987 | 2,026 | 103 | **19.7×** | **235.8** | **×2.3** |
| childDelete (the contract cycle) | 1 | 1000 (1k rel) | 4,290 | 4,143 | 333 | **12.4×** | **392.0** | **×1.2** |
| childDelete (the contract cycle) | 10 | 1000 (10k rel) | 4,281 | 3,679 | 229 | **16.1×** | **277.4** | **×1.2** |
| childDelete (the contract cycle) | 1 | 10000 (10k rel) | 4,160 | 4,281 | 225 | **19.1×** | **272.6** | **×1.2** |
| childDelete (the contract cycle) | 10 | 10000 (100k rel) | 3,961 | 3,646 | 224 | **16.3×** | **253.1** | **×1.1** |
| parentUpdate | 1 | 1000 (1k rel) | 15,253 | 14,616 | 11,036 | **1.32×** | **17,113** | **×1.6** |
| parentUpdate | 10 | 1000 (10k rel) | 11,873 | 12,054 | 9,656 | **1.25×** | **12,597** | **×1.3** |
| parentUpdate | 1 | 10000 (10k rel) | 15,064 | 14,990 | 11,090 | **1.35×** | **16,203** | **×1.5** |

The HISTORICAL 2.1.x-era continuation rows (the pre-head-to-head shape, kept for
the record — the parentUpdate@10@10000 and the fkLookup reads; the reads are free,
the values superseded by the 9-column fresh form above):

| Shape | children | parents (relations) | plain | fk OFF | fk ON (2.1.x) | FK degradation |
|---|---|---|---|---|---|---|
| parentUpdate | 10 | 10000 (100k rel) | 11,863 | 12,107 | 8,985 | **1.35×** |
| fkLookup (child→parent read) | 1 | 1000 (1k rel) | 65,169 | 65,496 | 80,036 | 0.82× |
| fkLookup (child→parent read) | 10 | 1000 (10k rel) | 69,674 | 61,861 | 62,002 | 1.00× |
| fkLookup (child→parent read) | 1 | 10000 (10k rel) | 63,736 | 63,814 | 76,035 | 0.84× |
| fkLookup (child→parent read) | 10 | 10000 (100k rel) | 65,928 | 62,111 | 67,861 | 0.92× |


The **fk ON (2.2.0 fresh)** column = the BENCH220 pass (2026-12-06, the same JMH
instrument, the ±JMH CI in `bench220-final-2026-12/walls-digest.md`): the leafscan's
O(N²)-kill lands exactly on the cascade shapes — the 10-children rows grew **×2.3–2.4**,
the parentUpdate ×1.3–1.6 — while the FK degradation factor itself DROPPED (the same
fresh tree: the flat constant ~17× vs the 20×+ here — the scan cost shrank faster
than the FK overhead).

**The 2.2.0 update (the fk-wall + the fk-leafscan rounds, 2026-12-04/05):** the
linear-with-tree-size term KILLED (the keyed descent, task 21's first pass — the
degradation now FLAT across 1k→100k relations); the flat ~20× constant ATTRIBUTED
(the fk-wall profile: LinkedList.node(int) = 63.8% of the fk_on cascadeSave CPU —
the O(N²) position scans over the t=500 LinkedList keys) and the position-scan
rewrite LANDED (the ListIterators: the leaf scan, the router snapshots, the update
path — the ordering-parity net ×5 + the latch-leak/dup families as the guard). The
measured effect on the scan-bound shape (cascadeSave children=10, the short
protocol, the same box — docs/perf/fk-leafscan-2026-12-05/): **100.7 → 193.4 ops/s
(+92%)** at 1k relations, **98.1 → 183.2 (+87%)** at 10k — FLAT, the constant
halved (~33×→~17×). The children=1/childDelete/parentUpdate shapes = unchanged
(not scan-bound, consistent with the attribution). The remaining = the
serialization floor + the write fanout (the ≤2× north star = the 2.3.0 design
round per the task file). The after-profile: LinkedList.node(int) gone from the
top (63.8% → <1%).

**The UTF8COLD round 2 (2026-12-05, task 63):** the byte-level pre-scan before the
charset decode — a pure-ASCII file (no byte ≥ 0x80) decodes as the ISO-8859-1 bulk
byte-copy instead of the UTF-8 per-byte state machine; any non-ASCII byte routes the
whole payload to the exact UTF-8 path (the semantics byte-identical, pinned by the
deterministic fuzz + the round-trips). Swapped into ALL 13 read chains. The A/B on
the leak-free tree (docs/perf/utf8cold2-2026-12-05/; the round-1 arms were invalid —
the codec-ThreadLocal leak, task 67): **scan_cold 5k 418 → 449 rounds (+7.4%), 50k
40 → 42 (+5%)**. The post-round profile (task 68): the decode share 45→**24%** (the
FP-9 baseline; the 45–58% era = the leak-inflated numbers).

**The WRITEATTR round (2026-12-04, task 64):** the serialization write's sub-leaf
decomposition (the stack-level exclusive attribution): the emitter indent loop 11.2%
(the writer.append("  ") per level per line — the cached per-level indent strings
landed: one append per line), the scalar single-quote 6.1% (the escape fast-path:
the scan-before-replace), the block objects writer 8.3%, the btree node ops 6.0%,
the clone cascade 4.0%, the number formatting = the small share, the long tail =
the atomic file/naming/charset encode. THE MEASURED: cascadeSave children=10 fk_on
**111.4 → 176.3 ops/s (+58%)** from the indent cache alone; the escape fast-path =
within the measured noise. The yaml golden fixtures 375/0 byte-stable. The
remaining serialization = approaching the intrinsic floor (the writer I/O + the SB
inflate + the collection walk); the FP-9 write baseline (the naive codec 3.0–3.68×)
stands.

**The reading (the verdict — after the FKWRITE keyed descent, 2026-11-23; the
pre-fix table is in the task-21 record):**

1. **THE LINEAR TERM IS GONE** (the task-21 fix: `findPhysical`'s multi branch — the
   full leaf-chain scan per FK lookup — replaced by the keyed descent
   `O(log + d)`; the profile re-attribution + the fix in
   docs/analysis/FK_WRITE_PATH_DESIGN.md): the fk_on arm is now FLAT in the tree size
   (cascadeSave c=10: 105→103 across a 10× relation growth — was 74→12.9, a 5.3×
   loss per 10×; childDelete: 229→224 — was 202→51; parentUpdate: 9,656→8,985 —
   was 5,241→961). The headline: **cascadeSave at 100k relations = 103 ops/s vs the
   pre-fix 12.9 = 8.0× faster; the 160.3× degradation → 19.7×**.
2. **parentUpdate is INSIDE the ≤2× band at EVERY size now** (1.25–1.35× — was
   1.4–12.5× LINEAR): the update's FK validation walks (the N-relations checks) were
   the linear term — the keyed descent killed it.
3. **The FK read path is still free** (fkLookup 0.82–1.00× — unchanged or better).
4. **The remaining gap is a FLAT ~12–24× constant on cascadeSave/childDelete** — the
   per-op FK write fanout: every cascade writes the changed tree nodes' files + the
   head files through the 2PC contour (the wall-time cost; the CPU profile showed the
   commit term at 17% — the IO waits the CPU sampler does not see dominate the
   rest). The linear-scan work is DONE; the constant-term lever (the node-write
   consolidation / the journal) is the task-21 follow-up round — a WALL/IO profile
   first, the CPU profile cannot rank it.
5. **The childDelete shape is the CONTRACT cycle** (the CANON 2026-11-20 veto: a
   delete-child-alone while the parent's collection still references it is a designed
   refusal — the sync-the-collection-then-delete cycle is the legal path; both arms run
   it, so the delta stays FK-pure).

The result set: docs/perf/fk-ab-postfix-2026-11-23/ (fk-ab.json; the same-day
same-protocol re-run vs the 2026-11-21-074706 set — the task-43 attribution
discipline: the deltas are CODE, not machine drift).

#### In context — what these numbers measure, and the field frame (BMCONTEXT, docs/tasks/2.1.0/30)

These are numbers for **embedded, transactional object persistence**: every operation runs inside an
ACID transaction committed across multiple resource files (data fragments + id index + search index,
each journaled), with MVCC snapshot reads, triggers and typed object graphs — not raw key-value ops
over a map. The field frame from public materials, order-of-magnitude and workload-dependent (origin
+ date for every figure in § Field-frame sources below): RocksDB's own wiki benchmarks measure
10⁴–10⁶ simple ops/s by workload (~52K *sustained writes*/s in a CPU-bound in-memory test);
Chronicle Map's README advertises "millions of operations per second"; LMDB's sizing guide runs
~336k ops/s with the database memory-resident on 32 cores; MapDB lands 10³–10⁵ ops/s depending on
mode. **None of those figures buys what an XdStorage operation buys**: a single-op rate over a byte
map or an off-heap map is not an ACID multi-resource commit of a typed object graph with
secondary/child indexes, in-commit triggers and snapshot isolation. The use of this page is
therefore the gaps WITHIN XdStorage's own scenarios (the canonical tables above); the cross-product
numbers frame the order of magnitude only — workload, hardware and op semantics differ, and some
figures are marketing claims (labeled as such).

#### Reading the CORE scenarios (the 2026-11-21 canonical set)

- `readOnlyTx` 71k ops/s — begin → load(id) → commit, everything cache-resident: the B2
  read-only short path as a permanent, re-runnable scenario (the original B2 sweep measured
  0.6–0.7 ms/op, flat from N=5000 to N=40000 on the Hash path; this scenario pins the
  pattern into the suite). **In real terms:** ~14 µs per read transaction — request-scoped
  transactions are a safe default, not something to pool or amortize.
- `writeDataHeavy` journal on/off: 3,070 vs 8,055 tx/s — the journal-ON arm wins **2.6×**
  on this shape (the W-4a ratio, re-confirmed on this set). **In real terms:** ~0.12 ms
  per data-heavy write transaction — small objects no longer need batching for throughput;
  batching remains useful for latency-sensitive writes and large atomic units.
- `writeDurable` on/off: 7,867 vs 82 ops/s — **the fsync costs ~95×** on this shape (an
  NVMe-ext4 fsync; an HDD shifts it materially). `durableWrites` is off by default; turn
  it on when the durability requirement outweighs write throughput. **In real terms:**
  this is the price of surviving a power loss (crash safety is free; power-loss safety
  is not).
- `commitBatch` 10/100/500/1000: 1,393 / 143 / 29 / 14 tx/s — in OBJECTS/s the curve is
  **flat (~14k–15k objects/s at every batch size)**: the per-commit fixed cost is gone
  since W-4a. Batching is no longer required for throughput. **In real terms:** the same
  14k objects/s that costs ~10 s one-by-one at batch-10 costs ~1 s at batch-1000 —
  batching now buys latency and atomic-unit size, not raw throughput.

**The write frontier, stated** (the same limitation the README publishes): the
O(N) write-scaling walls are gone — data fragments journal O(delta) per commit since W-3,
the id index since W-4a, the search key-trees since W-4b, and a clean shutdown checkpoints
every journal (W-4c); the small-write cost is flat **0.13 ms/tx from 10³ to 5·10⁴ objects**
([docs/perf/w4a-write-scaling.md](perf/w4a-write-scaling.md)). What remains: the
**relation-write path** — the linear O(relations) scan is FIXED (the task-21 keyed
descent, 2026-11-23: the degradation is now flat in the FK-tree size; parentUpdate is
inside the ≤2× band at every size); what remains is the flat per-op write-fanout
constant on cascadeSave/childDelete (**19.7–24.2× / 12.4–19.1×**, § FK A/B above —
the follow-up round, [docs/tasks/2.2.0/21](tasks/2.2.0/21-fk-write-path.md)) — and the
concurrent-writer envelope on the heavy indexed shapes (10 writers: **121–158 tx/s aggregate,
p99 84–113 ms** — the 2.0.x lock-timeout convoy that decayed to ~1 tx/s is fixed; the shape
is far heavier than `writeDataHeavy`, so the aggregate is shape-specific, not the
single-writer envelope).

#### Nightly regression watch (D-4, docs/tasks/2.1.0/11)

Every nightly the smoke's quick scores are persisted as workflow artifacts (`jmh-scores-latest`
= last nightly wins; `jmh-scores-<date>` dated copies, 90-day retention) and compared against
the previous nightly's scores. Any scenario **>25% slower** emits a `::warning::` annotation,
and the full delta table lands in the job summary. Semantics: **detection, not gating** — the
alert never fails the run. Quick-mode single-iteration numbers on shared runners are noisy:
a warning means "re-measure on a quiet machine (`scripts/run-benchmarks.sh full`)", exactly
the discipline BENCHMARKS.md prescribes. A missing previous artifact (first runs,
pruned history) skips the comparison silently. The gate job is unaffected.

#### Design point — the N=50k boundary measurement (N50K, docs/tasks/2.1.0/20)

The DECISION-GUIDE publishes a design point of 10⁴–10⁵ objects per class; this is its boundary
measurement (probe-mode: plain-Java single run, task 13's conditions protocol via
`scripts/run-benchmarks.sh n50k`; scenario budget 120 s each; fragment size 128; result set
[`docs/perf/design-point-2026-10-23/`](perf/design-point-2026-10-23/) — **measured 2026-10-23,
pre-W-4a**: the write rows below are the before-picture of the wall W-4a/c then removed).

| N | heap bytes/object | bulk load obj/s | range window hits |
|---|---:|---:|---:|
| 5,000 | 1,988 | 5,532 | 0 |
| 50,000 | 1,437 | 11,437 | 14,286 |

| Scenario (probe mode, single run) | N=5 000 ops/s | N=50 000 ops/s | status |
|---|---:|---:|---|
| `indexedEquals` | 42,182.9 | 34,508.8 | ok |
| `pointRead` | 41,526.9 | 67,788.5 | ok |
| `readOnlyTx` | 80,219.5 | 59,117.4 | ok |
| `saveDelete` | 67.5 | 7.0 | TIMEOUT at N=50k (the pre-W-4a ceiling finding) |
| `selectiveRange` | 5,218.9 | 110.0 | ok |

**The design-point comparison, 2026-12-15 (SWEET1E5 — the 10⁵/2·10⁵ walls):** the
50k trend HOLDS past the design point, sub-linearly — the point read 2.75M →
1.67–1.77M ops/s (×0.62 per the N doubling) and 495k at 2·10⁵; the indexed EQUALS
steady 298–380k ops/s @10⁵ / 209k @2·10⁵ (the 110 ops/s selectiveRange design
point = the pre-FP-1a probe instrument, superseded by the driver walls decades of
magnitude earlier — the cells were never comparable). The surprises: the
single-tx save's ×2.8 step at 10⁵ (the 0.13 ms/tx line does NOT extend — the
batched 200/tx shape holds flat 0.045 ms/record through 2·10⁵) and the post-open
search ramp at 7.5·10⁴+ ([2.3.0/42](tasks/2.3.0/42-search-open-ramp.md)). The
walls: BENCHMARKS § the 10⁵/2·10⁵ walls.

**Reading (with the 2.1.0 update):** reads scale comfortably to 5×10⁴ — point reads,
read-only transactions and indexed EQUALS stay in the same 10⁴–10⁵ ops/s band as at 5×10³.
The heap numbers quantify the ceiling: **~1.4–2.0 KB of heap per object** (≈70–100 MB at
5×10⁴ for this entity) — heap ≈ working set until disk-anchored scans ship, exactly as
DECISION-GUIDE § losses states. **The write row was the train's headline wall**: unbatched
save+delete collapsed 67.5 → 7.0 pairs/s from 5×10³ to 5×10⁴, and W-4a/c flattened the
small-write cost to **0.13 ms/tx at 5×10⁴ (was 64.9 ms/tx)** — the current picture is
[docs/perf/w4a-write-scaling.md](perf/w4a-write-scaling.md) and the canonical `writeDataHeavy`
rows above. The remaining 10⁵-scale caveats: the relation-write cost (§ FK A/B — enable FK
for integrity-critical graphs, not bulk-load loops) and the eager read-snapshot capture
(~10–33% of load cost by graph size, measured and accepted as the alias-safety net in 2.1.0;
the lazy capture is a 2.2.0 candidate — [docs/tasks/2.2.0/22](tasks/2.2.0/22-lazy-read-snapshot.md)).
Verdict: **the 10⁴ end of the design point is fully confirmed; 10⁵ is confirmed for reads and
for journaled writes; heap ≈ working set remains the 10⁵ boundary.** **In real terms:**
50k objects of a typical entity cost ~70–100 MB of heap and read at tens of thousands of
ops/s — inside the envelope. Probe-mode caveats: single-run numbers, and the N=5k phase runs
first in the same JVM (the N=50k point/tx rows benefit from extra JIT warmth — treat cross-N
deltas within ~1.5× as same-band).

#### Field-frame sources (the public figures cited in § In context)

Vendor/third-party published, workload-dependent, quoted for order-of-magnitude framing only — not
like-for-like comparisons (different op semantics, hardware, configurations; marketing claims labeled
as such):

- **RocksDB** — the project's own wiki, *In Memory Workload Performance Benchmarks*
  (github.com/facebook/rocksdb/wiki, page revision dated 2022-11): ~52K *sustained writes*/s in a
  CPU-bound in-memory workload; Get-path workloads run in the millions of ops/s. Band: 10⁴–10⁶ simple
  ops/s by workload and hardware.
- **Chronicle Map** — official README (github.com/OpenHFT/Chronicle-Map, accessed 2026-10): "Millions
  of operations per second, with low and stable microsecond latencies for reads and writes" (vendor
  claim); the vendor's product page adds "up to 30 million updates/sec on a 16-core server"
  (chronicle.software, marketing figure, undated).
- **LMDB** — Symas sizing guide (symas.com, accessed 2026-10): ~336k ops/s with the database resident
  in RAM on a 32-core box; the official benchmark suite is published at lmdb.tech/bench; the
  lmdbjava benchmark set (github.com/lmdbjava/benchmarks, run 2016-06) found LMDB the random-read
  leader among Java-accessible stores.
- **MapDB** — official benchmarks page (mapdb.org/benchmarks, undated six-map comparison); the same
  lmdbjava set (2016-06) measured MapDB ~1.5× slower than LMDB on random gets; community figures put
  disk-backed write throughput around 10⁴ ops/s (Stack Overflow, 2014, a single anecdote — the
  weakest of the four; treat MapDB as 10³–10⁵ ops/s by mode).

#### Cold start — the wrappers compiled at runtime vs generated at build time (FP-3 A/B, task 08)

*Recorded 2026-11-27 on one box (Ryzen 9 5900X, NVMe; load average 1.3 at the start and 1.6 at
the end — an idle IDE and an idle Maven fork are the only neighbours), OpenJDK 21.0.7. Not a JMH
estate: a shell-timed process, read as an A/B on ONE variable, not as an absolute.*

**The question** (MASTER-PLAN Step 3 — "cold-start first-save measured before/after"): what
does the engine pay at startup when it compiles the wrapper classes itself, and what changes
when they were generated at build time?

**One variable.** The application is the quickstart's jar, built twice from the same sources:
without the build-time generation (0 wrapper classes inside) and with it (39 = 13 entity
classes × 3 kinds). Every run is a fresh JVM, a fresh working directory and a fresh storage
folder; the application opens a storage, saves 5 customers and 10 accounts in one transaction,
commits, loads one customer by id, shuts down. 25 runs per arm, interleaved A → B → C, after
one untimed warm-up pass per arm (the page cache is the only thing it warms).

| Arm | Where the wrappers come from | Process wall, ms — median [p25..p75] | `main` → first commit, ms | first commit → first load, ms | `./gencode` |
|---|---|---:|---:|---:|---|
| A | compiled by the engine when first needed (JDK 21) | **491** [483..508] | 176 [170..181] | **233** | created, 25/25 |
| B | generated at build time (the same JDK 21) | **246** [243..251] | 175 [172..181] | 2 | never, 25/25 |
| C | generated at build time (a jlink image, no compiler) | 275 [268..280] | 194 [190..202] | 2 | never, 25/25 |

**Reading it,:**

- **The first save does not change** — 176 against 175 ms. The write path needs no compiled
  wrapper: the javac bill of the runtime codegen lands on the **first load** (+231 ms there),
  so the process that saves *and reads once* takes **2.0× longer** without build-time wrappers
  (491 → 246 ms). "Cold-start first save" is flat by measurement; the win is the first read
  and the time to a usable state.
- Arm C is the only way a runtime without the compiler can run at all — without build-time
  wrappers the engine refuses to open a storage, by name
  ([08](tasks/2.2.0/08-fp3-jre-aot.md)). Its wall time is 12% above the JDK's for the same
  application (275 against 246 ms; `main` → open is 118 ms against 84–93 ms).
- The startup check of task 08 (the wrapper supply is verified when a storage is opened)
  compiles nothing: `main` → open is 84 ms in A and 93 ms in B (medians of 10 phase-timed runs).

**At build time** the generation of the quickstart's 39 wrappers takes **0.70 s cold**
(697–732 ms over 5 runs — a whole extra JVM, 342 classes scanned on the compile classpath) and
**0.17 s on an incremental build** (161–186 ms: all 13 entity classes already current, nothing
written). `examples/quickstart/run-on-jre.sh` builds the same jar; the command-line generator
(the `xdstorage-tools` `generate-wrappers` command) prints its own counts.

**A trap found while measuring.** A wall-clock A/B alone would have put the javac cost on the
first save — the process takes 245 ms longer either way. The phase probe (`main` → open →
saved → committed → loaded) is what placed it on the load. Measure phases, not labels.

---

---


## Historical sections (pre-canonical conditions — kept as labeled history)

> The sections below predate the unified estate: two harness methodologies, two JDKs
> (17.0.15 here vs 21.0.7 canonical), developer-load machines, and — for the 2026-10-18
> tables — TRACE console logging on the hot path (PERF §9). Their RELATIVE scenario gaps
> remain useful; their ABSOLUTE numbers are superseded by the canonical baseline above.

# XdStorage — JMH Benchmarks (historical, recorded 2026-10-18)

Recorded: 2026-10-18. Runner: JDK **17.0.15** (OpenJDK, Ubuntu), JMH **1.37**, 24-core / 62 GB Linux box
**under normal developer load** (IDE + JPS daemon + Maven servers were running) — treat the absolute
numbers as ballpark for this class of hardware, not as lab-grade absolutes; the relative gaps between
scenarios are the useful signal.

All three benchmark classes live in `io.github.xdstorage.performance` (test sources), are driven by the
JMH annotation processor at `mvn test-compile`, and are **not** picked up by surefire (no `Test` suffix).
Each has a `main` entry point.

## How to run (historical — the canonical entry point is scripts/run-benchmarks.sh)

```bash
mvn test-compile
CP="target/test-classes:target/classes:$(mvn -q dependency:build-classpath -Dmdep.outputFile=/dev/stdout -Dmdep.includeScope=test)"
java -cp "$CP" io.github.xdstorage.performance.XdStorageSearchEngineBenchmark          # search engine
java -cp "$CP" io.github.xdstorage.performance.XdStorageResourceCacheBenchmark         # resource cache (in-memory)
java -cp "$CP" io.github.xdstorage.performance.XdStoragePerformanceBenchmark           # facade write+read flow
```

Append `quick` to the search-engine benchmark for a 1-iteration smoke (~1 min).
All modes are `Throughput` (ops/s), 3 measurement iterations. The engine currently runs in its
**YAML** on-disk format (the standing default in `XdStorage`).

---

## 1. Search engine through the XdStorage facade — `XdStorageSearchEngineBenchmark`

Every operation goes strictly through the facade (`save` / `load(cl, id, tx)` / `update` / `delete` /
`load(cl, indexName, query, tx)`). Dataset: 4 ranges × 101 ships, each with a captain + 2-child crew
(StoreWithParentObject children), preloaded **serially** before workers start; per-trial unique storage
name+directory. Reads at 4 threads; scans and writes single-threaded (commits full-file-rewrite the
resource files — parallel writers measure lock contention, which is the stress tests' domain).

```
Benchmark                                                                Mode  Cnt    Score     Error  Units
XdStorageSearchEngineBenchmark.loadById_indexBaseline                   thrpt    3  480.471 ± 201.287  ops/s
XdStorageSearchEngineBenchmark.saveAndDeleteIndexedShipWithCrew         thrpt    3   38.725 ±  10.675  ops/s
XdStorageSearchEngineBenchmark.searchByOrTwoPrimaries                   thrpt    3  458.752 ± 127.406  ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryEquals                    thrpt    3  468.815 ± 159.740  ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryEqualsWithChildCriterion  thrpt    3  481.610 ± 257.937  ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryEqualsWithFieldCriterion  thrpt    3  485.883 ± 496.181  ops/s
XdStorageSearchEngineBenchmark.searchByScanNotEqualsPrimary             thrpt    3  117.061 ±  39.466  ops/s
XdStorageSearchEngineBenchmark.searchByScanNullPrimaryFieldCriterion    thrpt    3  132.715 ±  28.714  ops/s
XdStorageSearchEngineBenchmark.updateShipRenameSearchKey                thrpt    3   74.847 ±  29.508  ops/s
```

### FP-1a: range operators (added 2026-10-22)

Four scenarios joined the benchmark: `searchByPrimaryBetweenSelective` (lexicographic window over a
small prefix of the thread's names — the walk terminates past the upper bound),
`searchByPrimaryBetweenWide` (upper bound at the end of the band — approaches scan cost),
`searchByPrimaryGT` (lower bound only — no early termination by design) and `searchByPrimaryIn`
(one membership-filtered walk). Quick mode (single iteration — ballpark, same box as the table above):

```
XdStorageSearchEngineBenchmark.searchByPrimaryBetweenSelective   thrpt  22907 ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryBetweenWide        thrpt  12095 ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryGT                 thrpt  15538 ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryIn                 thrpt  23911 ops/s
XdStorageSearchEngineBenchmark.searchByScanNotEqualsPrimary      thrpt   1506 ops/s   (the scan these replace)
```

**Reading:** a selective upper-bounded range runs ~15× the scan it replaces — the walk
terminates past the upper bound and fetches only the matching objects, while the scan visits and
reads every record. `IN` behaves like a selective walk. A **lower-bound-only** range (`GT`/`GTE`) and a
**wide** range degrade toward scan cost by design — documented in the guide (docs/GUIDE.md) § Search engine; the walk
starts at the first leaf because the engine deliberately avoids vertical descents for
duplicate-bearing trees (the R-46 invariant). Quick-mode rows: 9 → 13 (the nightly row assertion is a
lower bound and stays valid).

### FP-1b: paged range — LIMIT pushed into the walk (added 2026-10-22)

One scenario joined: `searchByPrimaryBetweenPagedLimit50` — the SAME wide window as
`searchByPrimaryBetweenWide` with `.limit(50)`. The limit is pushed down into the ordered walk
(`XdStorageBTree.WalkTerminated`): the walk stops the moment the page is complete, fetching 50
objects instead of 100. Quick mode (single iteration, same box as the FP-1a rows):

```
XdStorageSearchEngineBenchmark.searchByPrimaryBetweenPagedLimit50   thrpt  15719 ops/s
XdStorageSearchEngineBenchmark.searchByPrimaryBetweenWide           thrpt  12588 ops/s   (same window, unbounded)
```

**Reading:** ~25% ahead of the unbounded same-window range — the pagination win grows with
the page/window ratio and is bounded by the per-object fetch cost (the walk itself is a minor share).
DESC pages do NOT get this win: the leaf chain is singly linked, so DESC must collect the full match
set before it can slice from the tail (documented in the guide, docs/GUIDE.md § Search engine). Quick-mode rows: 13 → 14
(the nightly row assertion is a lower bound and stays valid).

**Reading:**

- **Indexed search costs ≈ a plain id load** (~470 vs ~480 ops/s): the B+tree key lookup + record read
  adds almost nothing over the id-index path on a hit. Secondary field criteria and child criteria
  (evaluated on the already-fetched index record) are free in this configuration.
- **OR of two primaries** (~459) pays roughly one extra tree lookup — near-linear in the number of
  EQUALS branches.
- **Scan paths are ~3.5–4× slower** (~117–133 ops/s): every index record is visited and every surviving
  entity is read. This is the O(dataset) path — keep primary EQUALS criteria in queries when possible.
- **Writes are commit-bound**: rename (1 commit ≈ 13 ms, includes the key-transfer
  keyTree.update + delete/insert) runs ~75 ops/s; save+delete (2 commits, child indexing) ~39 ops/s.
  The dominant cost is the full-file resource rewrite per commit, not the index maintenance itself.
- Under 4-thread read load the engine occasionally logs
  `infra record ... stayed invisible past the wait budget — serving absent` — the documented
  infra-invisibility family; occasional degraded (empty) reads are included in the numbers.

## 2. Resource cache, in-memory — `XdStorageResourceCacheBenchmark`

Isolated `XdStorageResourceCache` over mocks (no disk, no facade): 1000 cached entities.

```
Benchmark                                               Mode  Cnt    Score     Error  Units
XdStorageResourceCacheBenchmark.runMixedReadWriteLoad  thrpt    3  431.528 ± 234.337  ops/s
XdStorageResourceCacheBenchmark.runPurePredicateReads  thrpt    3  258.626 ± 195.426  ops/s
```

Both at 8 threads. `runPurePredicateReads` is a full 1000-record predicate scan per op;
`runMixedReadWriteLoad` interleaves scans with delete/insert mutations plus a full 2PC cycle
per op. The wide error bars reflect the loaded box; re-measure on a quiet machine before
using these as regression baselines.

## 3. Facade transactional flow — `XdStoragePerformanceBenchmark`

Real file storage, per-op: begin tx → `save` (UUID-keyed entity) → `load` by id → commit, 4 threads,
2 forks (10 measurement iterations total).

```
Benchmark                                                            Mode  Cnt    Score     Error  Units
XdStoragePerformanceBenchmark.benchmarkTransactionWriteAndReadFlow  thrpt   10  127.340 ±  24.568  ops/s
```

A full transactional write+read cycle through the facade costs ~8 ms — consistent with the
search benchmark's per-commit cost (~13 ms for the heavier ship graph with children).

---

## Addendum: journalized defaults (2026-10-19, W-3)

`XdStorageConfig.journalWrites` defaults ON since W-3: data-class commits append to a
per-resource journal (`O(delta)`) instead of full-file rewrites; id-index/search-index/B+Tree
infrastructure still full-rewrite BY DESIGN SCOPE. Quick-mode re-run of the search benchmark
on the same box, same day (single-iteration quick mode — treat as ballpark):

```
loadById_indexBaseline                   ~443   (was 480 full-mode / 493 quick; quick-mode noise band)
saveAndDeleteIndexedShipWithCrew         ~38    (was 38.7)  — UNCHANGED
searchByOrTwoPrimaries                   ~431   (was 459)
searchByPrimaryEquals                    ~466   (was 469)
searchByScanNotEqualsPrimary             ~98    (was 117)
updateShipRenameSearchKey                ~73    (was 74.8)  — UNCHANGED
```

**Honest reading:** the write scenarios did NOT get faster on this benchmark — it is
index-heavy (every save/delete rewrites the id-index + search-index files, which the journal
deliberately does not cover). The journal's measured wins are for data-file-heavy write
patterns (fragment rewrites dominate there) and crash semantics (per-append atomicity + EOF
sentinel instead of torn multi-file rewrites). The ≥10× write acceptance target requires
journaling the index paths — the deferred W-4 work (see WRITE-PATH-DESIGN.md).

## Addendum: read-only transaction commit path (2026-10-22, B2)

The PERF study §5.3 (2026-10-19 edition) measured a begin → load → commit read-only cycle at
~25 ms/op (Hash, N=5000), scaling with the resource cache size, and named it the top
read-heavy optimization candidate (task B2). **That figure no longer reproduces at the 2.1.0
HEAD — measured before making any code change for B2** (same harness,
`performance/sweep/SweepFindTxVerify`, same box, serial, `resourceWriteOuts` delta watched):

```
hash  N=5000   0.69 ms/op   writeOuts=0
hash  N=20000  0.63 ms/op   writeOuts=0
hash  N=40000  0.74 ms/op   writeOuts=0     <- flat: no cache-size scaling
btree N=5000   0.70 ms/op   writeOuts=0
```

**Honest reading (the W-3 precedent):** the ≤1 ms/op acceptance target is already met — not by
a dedicated B2 patch, but as a side effect of the commit-path rework the campaign already
shipped (R-45 commit atomicity + R-46 `XdStorageResourceCache` collaborator split; the
per-resource `hasChanges` filter in `XdStorageTransaction.commitInternal` routes no-change
resources around the 2PC iteration). B2's shipped deliverable is therefore the *contract*:
a dedicated test suite (`XdStorageReadOnlyCommitPathTest` — committed-count +1 / write-outs +0,
snapshot isolation under a concurrent writer, rollback-only still throws, a parent still waits
for an open nested read-only tx, concurrent readers commit clean) plus this evidence. The old
N=40000 scaling check guards against the cost silently returning with dataset growth.

JMH facade flow (write+read scenario, quick mode, same box): 132.9 ± 27.6 ops/s vs the
documented 127.3 ± 24.6 — same band, no write-path regression.

## Gotchas learned while writing these benchmarks

1. **Preload serially, in the shared `@Setup(Level.Trial)`.** Parallel per-thread preload trips the
   known "рассинхрон структуры" validator flake, and JMH **silently skips** the failed benchmark
   instead of failing the run — always count the rows in the final table.
2. A benchmark that does not reference the `@State(Scope.Thread)` class gets **no thread setup** —
   the scan scenarios originally measured an empty database (21k ops/s of nothing).
3. Query criteria must **match the sampled entity**, otherwise the benchmark measures the no-hit
   filter path (~20× faster, meaningless).
4. Storage name + directory must be **unique per trial** (provider registry returns the old instance
   by name until `shutdown()`; stale on-disk data poisons caches — see R-50).
5. Search-engine entities must be **top-level classes** (wrapper codegen cannot resolve
   `Outer$Inner` binary names in generated source).
6. **Runtime wrapper codegen is not paid by the first save** — the write path needs no
   compiled wrapper; the first *load* pays it (+231 ms in the quickstart). A wall-clock A/B
   cannot tell the two apart: time the phases (§ Cold start, task 08).

## 2026-12-26 — the agent-swarm through the real sidecar (2.4.0/04, the first reference)

The box = the dev machine WITH the co-tenant (the Qwen session live) — the
numbers = the honest co-tenancy baseline, not the clean lab. The swarm = the
mixed transport (the HTTP routes + the streamable-http MCP tools/call), the
N=16 agents × 300s, the four patterns (the 60% RMW cells / the 20% journals /
the 15% queue claims / the 5% FTS probes), the disposable base perf-swarm.

- the ops: 14 845 ok, 0 FCW conflicts, 0 double claims, SURVIVED
- the lat (the mixed transport): the RMW p50=231ms p95=1 849ms max=3 550ms;
  the journal create p50=131ms p95=958ms; the FTS probe p50=105ms p95=216ms;
  the queue skip p50=103ms
- THE FINDING 1: the sidecar SERIALIZES every write (the single-writer seat)
  — the engine FCW never fires through it; the app-level lost updates (the
  read-modify-write without the CAS) = the possible silent loss class → the
  rev-audit = the instrument TODO
- THE FINDING 2: the RMW p95 = 1.8s at N=16 = the single-writer queue
  saturation signal — the scale-out shape = the per-base fan-out (the bases
  shard), not the per-base concurrency
- THE FINDING 3: the MCP transport = the STREAMABLE HTTP (/mcp + the
  mcp-session-id); the legacy /sse = gone from the current mcp-proxy (the old
  uvx cache = the SSE era) — the swarm client = streamable
- the script: scripts/sidecar-swarm.py (the stdlib-only, the hand-rolled
  streamable MCP client)

## 2026-12-26 — the PROFILING pass on the swarm (2.4.0/04, the JFR 120s window)

THE CO-TENANCY NOTE (the honest context, the owner's order to record): the
whole PERF wave ran WHILE a parallel Qwen session worked a different task on
the same box (the senior-java base live, its sidecar + the MCP bridge up). The
numbers = the co-tenancy baseline; the clean re-run = planned after the Qwen
session ends (the same stand: perf-swarm :18105/:9912, the same script
N=16 x 180s + the JFR; the artifact = /tmp/perf-swarm.jfr, 18.7 MB, kept for
the diff).

The JFR profile (settings=profile, the active window ~25s of the swarm before
the audit runner detached — the hotspot SHAPE valid, the absolute numbers =
the re-run's job):

- ~21% — the StringBuilder growth in the YAML writer (ensureCapacityInternal
  + inflateIfNeededFor + putCharSB): the pre-sizing = the direct win
- 13.7% — IdentityHashMap.clear(): the PojoCloner's per-clone visited map —
  the pooled/reused map = the cheap win
- 10.9% — BufferedWriter.implWrite: the YAML write IO
- ~10% — the YAML writer family (the emitter, the containers, the objects)
- ~8% — the reflection verifyAccess + simpleTypeToString: the uncached
  accessors
- 3% — ConcurrentHashMap.transfer: the cache resizes (the churn)
- THE LOCKS: EMPTY — the single-writer runs without the monitor contention;
  the bottleneck = the pure CPU of the serialization + the cloning

The verdict: ~85% of the swarm CPU = the YAML write path + the cloning. The
optimization task = docs/tasks/2.4.0/12-perf-serialization.md (the TDD
discipline: the behavioral pins first, then the perf deltas on the same
JFR/JMH instruments).

## 2026-12-26 — O-1 LANDED: the cloning-context map swap (2.4.0/12)

The fix: XdStorageCloningContext.clear() = the retained-capacity
IdentityHashMap.clear() per root call -> the FRESH map per root call (the
young-gen reclaim). The TDD chain: the Step-0 pins (the clone fidelity, the
concurrent clones, the YAML round-trip) green BEFORE and AFTER; the estate
2362/0/0/14; the strict javadoc OK.

The JFR delta (the swarm N=16, the same stand): IdentityHashMap.clear()
13.7% -> 9.39% = the -4.3pp (-31% relative) — PARTIAL: the remaining 9.39% =
the OTHER IdentityHashMap sites (the AutoSaveCascadeEngine's per-cascade set,
XAgentJson) — the follow-up target, not the context. The co-tenancy caveat
stands (the Qwen session = live for both runs — the shape comparison valid,
the absolute = the clean re-run after it ends).

## 2026-12-26 — O-2 ATTEMPTED AND REVERTED per the no-win rule (2.4.0/12)

The pre-sizing of the journal StringWriters (8192) = NO measured win: the
ensureCapacityInternal band = 15.25% (before) vs 17.99% (after) — within the
noise, the ladder still climbs (the journal/resource buffers grow to the
MB-scale REGARDLESS of the start). THE REAL FIX = ARCHITECTURAL: the records
are serialized INTO an in-memory StringWriter before the file — the streaming
emitter straight to the file writer removes the whole band, not its ladder.
Filed as the follow-up (the streaming serialization = the next perf wave's
head). O-3 (the accessor cache) = still open. O-1 stays landed (its delta =
measured). The revert = the clean tree, the estate 2362/0/0/14 stands.

## 2026-12-26 — THE CLEAN REFERENCE: 903k ops, the engine's real face (2.4.0/04)

The post-Qwen clean box (the LLM unloaded): the same stand, the same script,
N=16 x 300s — **902 999 ops ok, 0 FCW, 0 double claims, SURVIVED; the read
p50 = 1.4-1.7 ms, the p95 = 2.5-7.9 ms; the real journal writes = 182k
(~606 writes/sec sustained); the FTS probes = 37k at the p50 1.4 ms.** The
x60 vs the co-tenancy run = the environment's contribution (the VRAM-resident
LLM saturated the box), not the engine's variance.

The full report = docs/PERF-SWARM-REPORT-2026-12-26.md (the setup, the
workload, the findings, the limits, the recommendations, the artifacts). The
honest caveats: the cell-RMW pattern degenerated to the create-vetos through
the MCP (the read-shape mismatch — the swarm tool TODO); the max-latency
outliers (30-40s) = the warm-up/connection storms on the first touches.

## 2026-12-27 — THE V-A BASELINE MEASUREMENT (task 2.4.0/13, the clean box)

The swarm N=16 x 150s, the REAL RMW workload active (7487 read-modify-write
cycles — the previous clean run's 903k = dominated by the MCP read-shape
vetos, the comparison = the pattern-mix shift, not the regression):

- the ops: 12 308 ok, 0 FCW, the SW-TIME (the engine's own write timing):
  n=7525 p50=11ms p90=24ms p99=38ms max=149ms — the engine write = HEALTHY;
- **THE LIVE DOUBLE-CLAIM CAUGHT: 'http-3 AND mcp-8'** — the
  read-check-then-write TOCTOU through the serial seat = the last-writer-wins:
  BOTH agents read 'unclaimed', BOTH wrote 'claimed', the second overwrote.
  The first invariant break across all runs = THE CAS FEATURE PROVEN by the
  field, not by the argument;
- the client lat (the RMW = the 3 round trips + the queue): p50=128ms
  p95=1031ms — the serial-seat queueing under the 16-agent pressure;
- the JFR (the clean baseline): the StringBuilder band ~18% + the BufferedWriter
  13.1% + the IdentityHashMap.clear 9.8% (the O-1 reverted = back) + the
  reflection ~8.7% = the serialization band ~45% CONFIRMED on the real RMW
  workload. The V-A baseline = recorded; the next = the surgery per the
  13 task's protocol.

## 2026-12-27 — V-A1 LANDED: the streaming journal publish (2.4.0/13)

The commit-journal publish = the emitter straight into the append FileChannel
(the in-memory StringWriter + the full-block byte copy = GONE). The crash
mid-block = the torn block without the EOF trailer = the recovery drops it
(the valid-prefix discipline — the same contract). The durable mode = the
force AFTER the trailer lands (S-2 parity).

The delta (the swarm N=16 x 150s, the real RMW workload, the clean box):

| the metric | the baseline | V-A1 | the delta |
|---|---|---|---|
| the SW-TIME max | 149 ms | **80 ms** | **-46%** (the buffer-ladder tail gone) |
| the SW-TIME p50 | 11 ms | **10 ms** | -9% |
| the StringBuilder band | 17.9% | **15.4%** | -14% relative |
| the BufferedWriter | 13.1% | **10.8%** | -17% relative |
| the ops ok | 12 308 | 12 497 | +1.5% |
| the RMW p50/p95 | 128/1031 ms | 124/1008 ms | ~the noise |
| the double claims | 1 | 0 | the race = probabilistic (the TOCTOU untouched — the CAS = the separate feature) |

THE HONEST VERDICT: the MODEST win at THIS workload's scale (the small
blocks; the client latency = the read+queue dominated) — BUT the correct
architecture: the memory band removed = the scalability under the bigger
records/transactions (the MB-scale bodies = where the O-2-era ladder lived).
The WAL tests 18/0, the estate 2362/0/0/14, the strict javadoc OK.

## 2026-12-27 — O-3 LANDED: the accessible-once metadata members (2.4.0/13)

The fix: XdStorageObjectField's ctor grants setAccessible(true) ONCE per the
metadata member (the field + the getter + the setter) — the per-call
AccessibleObject.verifyAccess = eliminated from the hot path (the members =
created once per class; the hot get/set skips the check).

The delta (the swarm N=16 x 150s, the clean box, the real RMW workload):

| the metric | the V-A1 run | **O-3** | the delta |
|---|---|---|---|
| verifyAccess in the profile | 4.2% | **ABSENT** | the band eliminated |
| the ops ok | 12 497 | **12 751** | +2% |
| the RMW p50 | 124.0 ms | **121.8 ms** | -1.8% |
| the SW-TIME p50/max | 10/80 ms | 10/116 ms | ~the noise |
| the double claims | 0 | 0 | = |

The cumulative drift from the V-A baseline: the ops +3.6%, the RMW p50
128.6 -> 121.8 ms (-5.3%). The estate 2362/0/0/14, the tools 109/0, the
strict javadoc OK. The remaining top = the StringBuilder band (~13.5%, the
encoding's inherent cost = the streaming-writer follow-up) + the emitter
indent (8.45%, the relative share rose as the neighbors shrank) + the
IdentityHashMap.clear (~10.2%, the OTHER IdentityHashMap sites = the
cascade/XdAgentJson follow-up).

## 2026-12-27 — THE PROFILE TOPS LANDED: writeQuotedScalar (2.4.0/13)

The fix: the writers' quoted class-name scalars (`"'" + FQCN + "'"` — the
implicit StringBuilder per call, 13 sites) -> the emitter's
`writeQuotedScalar` = the THREE DIRECT APPENDS, no builder at all.

The delta (the swarm N=16 x 150s, the clean box, the real RMW workload):

| the metric | the baseline | **the tops** | the delta |
|---|---|---|---|
| ensureCapacityInternal | 13.4% | **GONE from the top** (the inflate residual 6.7%) | the band halved+ |
| StringWriter.append (the feeder) | the top feeder | **GONE** (V-A1) | = |
| BufferedWriter | 13.1% | **19.3%** | the work MOVED to the IO layer (the honest shift: the builders eliminated = the appends go straight to the writer) |
| IdentityHashMap.clear | 9.8% | 9.2% | ~the noise (the other sites = the follow-up) |
| **the SW-TIME max** | 149 ms | **67 ms** | **-55% cumulative** |
| the SW-TIME p50/p99 | 11/38 ms | 10/37 ms | ~ |
| the ops ok | 12 308 | **12 725** | +3.4% cumulative |
| the RMW p50 | 128.6 ms | **122.7 ms** | -4.6% cumulative |
| the double claims | 1 | 1 (the TRIPLE this time: http-5+http-13+mcp-8) | the probabilistic TOCTOU — the CAS urgency compounds |

The estate 2362/0/0/14, the tools 109/0, the strict javadoc OK. The profile's
new top = the BufferedWriter (the IO layer) — the next lever = the byte-level
writes/the bigger buffer; the IdentityHashMap.clear = the OTHER sites'
follow-up.

## 2026-12-27 — THE POST-OPTIMIZATION RE-RUN (2.4.0/04+13, the clean box)

The repeat of the reference swarm after the wave landed (V-A1 + O-3 + the
quoted scalars + the FK self-heal): 24 498 ops / 300s / N=16, the REAL RMW
mix (14 869 full cycles), **the SW-TIME max = 45 ms (-70% vs the 149 ms
baseline; p99 = 34 ms)**, 0 FCW, 0 double claims (this run), SURVIVED. The
full addendum = PERF-SWARM-REPORT-2026-12-26.md §8. The comparison rules =
recorded there (the 903k run = the veto-dominated shape).

## 2026-12-27 — THE BATCH SURFACED TO THE SWARM: x1.95 throughput (2.4.0/13)

The journal pattern switched to the batch form (one POST /write op=save =
10 creates = one engine tx, SIDEBATCH 45):

| the metric | the per-record baseline | **the batch x10** | the delta |
|---|---|---|---|
| the ops ok / 150s | 12 308 (~82/s) | **23 941 (~160/s)** | **x1.95** |
| the journal p50/p95 | 75.7/523 ms per create | **26.1/69.3 ms per 10-create batch** | the p95 -87% |
| the RMW p50/p95 (the freed server) | 128.6/1031 ms | **74.5/570 ms** | **-42/-45%** |
| the RMW cycles | 7 487 | **14 950** | x2 |
| the SW-TIME (the engine writes) | p50=11 max=149 | p50=10 max=67 | = |
| the double claims | 1 | 0 | = |

THE LESSON: the engine was NEVER the bottleneck — the client round-trips were.
The batch form existed (SIDEBATCH 45) — the agents just needed to use it.
The honest gaps: ~684 'id'-key errors (~3%, the batch response shape parse —
the client-side TODO); the known no-mapping 0.5%.
