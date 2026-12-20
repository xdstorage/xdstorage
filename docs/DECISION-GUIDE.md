# Choosing XdStorage — a decision guide

For the architect or tech lead evaluating embedded persistence for a JVM application.
Compiled from the outside-architect evaluation ([ARCHITECT-EVALUATION.md](history/ARCHITECT-EVALUATION.md)
§3–§4) and re-grounded in the canonical benchmark baseline
([BENCHMARKS.md](BENCHMARKS.md), 2026-11-21) — every number below cites a section there.

## The one-paragraph positioning

> **XdStorage is for JVM applications that want to persist their actual domain objects —
> graphs, not rows or bytes — with ACID transactions, declarative indexes and triggers,
> in a human-readable folder, with zero native dependencies and zero servers.** The
> design point is **10⁴–10⁵ objects per class** with **thousands of journaled
> write-transactions per second** (the small-write cost is flat 0.13–0.27 ms/tx from 10³ to
> 5·10⁴ objects — the pre-2.1.0 wall that decayed to tens of tx/s at 10⁵ is gone;
> [measured](BENCHMARKS-HISTORY.md#design-point--the-n50k-boundary-measurement-n50k-docstasks21020))
> with indexed reads from thousands to hundreds of thousands of ops/s depending on
> cache residency; beyond that, choose RocksDB/MapDB and build the object layer yourself.

## The sweet spot (HONESTNICHE, 2.3.0/17)

Human-scale datasets (1..10⁵ records per class), human-speed access (a CLI, a GUI,
an agent reading files), and the reviewability/repairability of a folder you can
`cat` — these are features, not accidents. This section states the window with the
numbers; every cell cites its source in [BENCHMARKS.md](BENCHMARKS.md) (§ section
name, the version/estate) or marks itself unmeasured. Two instrument estates appear
below and are never mixed inside a cell: the canonical JMH (the primary, full
facade cycles, dataset N≈400 — the entities preloaded by the benchmark) and the
bench220 driver walls (the secondary, N=5k and N=50k, single-scenario JVMs,
disclosed as not cross-comparable to JMH).

| N records per class | Cold open (first use of the folder) | Point read by id | Secondary search (indexed) | FK cascade write (1:N) | Bulk write (journaled) |
|---|---|---|---|---|---|
| ~4·10² (the JMH dataset) | fresh folder, first commit **176 ms**, with runtime codegen **491 ms** process wall (N-independent; BENCHMARKS-HISTORY § Cold start, 2026-11-27) | **203.7k ops/s** ≈ 5 µs/op (BENCHMARKS § the canonical JMH CORE, 2.2.0 column, 2026-12-06) | EQUALS **229.7k ops/s** ≈ a plain id load; selective range **69.3k**; scan **1.3k** (same section) | **328.5 ops/s** at 1k relations (BENCHMARKS § the FK-cost fresh pair, fk ON, 2026-12-06) | **10.0k tx/s** (writeDataHeavy journal on); durable tier **59 tx/s** (same section) |
| 5·10³ | same N-independent cost as above; the folder-size term of reopen unmeasured | **3.42M ops/s** cache-resident (BENCHMARKS § the bench220 driver walls @5k, 2.2.0-RC, 2026-12-06) | equals **531k ops/s**; a cold full scan **115 ms** (8.7 rounds/s) (same section) | **263.1 ops/s** at 10k relations — flat in the tree size (BENCHMARKS § the FK-cost fresh pair) | **11.7k ops/s** (write_heavy @5k, same section) |
| 5·10⁴ | same note as above | **2.75M ops/s** (the driver walls @50k, same section) | equals **185.5k ops/s**; a cold full scan **1.33 s** (0.75 rounds/s) (same section) | **235.8 ops/s** at 100k relations (BENCHMARKS-HISTORY § the FK A/B, the 2.2.0-fresh column) | **10.25k ops/s** (@50k); the small-write cost **flat 0.13 ms/tx** from 10³ to 5·10⁴ (BENCHMARKS-HISTORY § the write frontier, docs/perf/w4a-write-scaling.md) |
| ~10⁵ | reopen p50 **17–18 ms** (6 → 12 → 18 ms across 5k → 50k → 100k — the size term is weak: ×20 the data, ×3 the reopen; SWEET1E5, BENCHMARKS § the 10⁵/2·10⁵ walls, 2026-12-15) | **1.67–1.77M ops/s** (same section) — the band holds past 5·10⁴ (×0.62 per the N doubling, sub-linear); the design-point trend confirmed | EQUALS steady **298–380k ops/s** (same section) — the design point's «no current number» filled; THE DISCLOSURE: the first ~10–20 s of search after the open run degraded (the ramp — the follow-up [2.3.0/42](tasks/2.3.0/42-search-open-ramp.md)); a cold full scan cycle **~3.0–3.3 s** (O(N), ×2.3 from 1.33 s @50k) | measured at the 10⁵-relation scale: **235.8 ops/s** (the row above) — the flat-constant statement covers it | single-tx saves **3.64–3.74k tx/s** (×2.8 from 10.25k @50k — the single-save shape degrades); BATCHED (200/tx) **flat ~21–22k records/s** through 2·10⁵ (0.045 ms/record; same section); heap live-set **measured 189–215 MB** @10⁵ ≈ 1.9 KB/object (the 1.4–2.0 KB estimate confirmed) |
| 2·10⁵ | — | **495k ops/s** (same section) — half a million point reads/s at twice the old «boundary» | EQUALS steady **209k ops/s** (same section; the ramp disclosure applies) | — | batched **~22.2k records/s** flat (the fill's own 200/tx rate); the heap ≈ 2× the 10⁵ term (not probed — the extrapolation, the recipe in BENCHMARKS) |

**The one-line reading: your N per class and your read pattern give the expected
costs —** point reads and indexed EQUALS stay microsecond-fast THROUGH 2·10⁵
(millions of ops/s cache-resident at 10⁵, hundreds of thousands at 2·10⁵; the
SWEET1E5 2026-12-15 walls extended the window past the old 5·10⁴ design point);
a full scan is the O(N) path (115 ms → 1.33 s → ~3.1 s from 5k → 50k → 100k —
index your queries); BATCHED journaled writes hold ~10–22k records/s across the
whole window (the single-tx-per-save shape degrades ×2.8 at 10⁵ — batch your
bulk loads); FK cascade writes pay a flat
~×10–30 constant vs FK-off (the read walk is free — fkLookup 0.82–1.00×,
BENCHMARKS-HISTORY § the FK A/B); the durable fsync tier costs ~×170 (10,094 vs
59.12 ops/s, the fresh pair).

**The boundaries — where the behavior changes:**

- **The scan wall.** Everything without a selective primary criterion is O(dataset):
  1.3k ops/s at N≈400 (JMH), 115 ms and 1.33 s per cold full scan at 5k and 50k
  (the driver). Past ~10⁵ per class this dominates every non-indexed query.
- **The fragment spread.** 128 records per file (the shipped default) ≈ 780 files
  per class at 10⁵ — more files to open on a cold scan; the sweep grid shows the
  cold-scan plateau within ±10% from 128 to 2048 (BENCHMARKS § the frag-grid,
  2.2.0 column).
- **The FK constant.** The cascade-write cost is flat ~×10–30 vs FK-off at every
  measured relation count (1k..100k) — the linear O(relations) term is fixed
  (the keyed descent); parent updates sit inside the ≤×1.5 band. FK for
  integrity-critical graphs, not hot write loops.
- **The id-index choice** (MODEL-GUIDE § the annotation table,
  [PERFORMANCE-RECOMMENDATIONS.md](history/PERFORMANCE-RECOMMENDATIONS.md) § 7): the
  `Hash` default serves point lookups — the sweet spot's dominant access;
  `BTree` buys ordered ids and ~2× bulk inserts, and its absence degrades range
  queries to `SCAN` (the explain fallback, § Query plans below).
- **Heap ≈ working set.** ~1.4–2.0 KB of heap per object, no eviction
  (§ Where XdStorage loses today, item 3): 10⁵ objects ≈ 140–200 MB — inside the
  window; the boundary of it.

**The defaults, checked against the sweet spot** (the audit; the shipped values,
their source in the code):

- **`fragmentSize = 128`** (`XdStorageProvider.DEFAULT_FRAGMENT_SIZE`) — KEPT. The
  sweep reads 512–2048 as the insert plateau and the shipped default already
  discloses staying at 128 (BENCHMARKS § the tuning guidance). At the sweet-spot
  N the measured read differences between 128 and the plateau are inside ±10%
  (the cold-scan cells above), while smaller files are the reviewability feature:
  a diff, a `grep`, a manual repair touch 128-record units, not 2k-record ones.
  The insert-heavy domain keeps its documented opt-in (raise it), not a default
  shift.
- **`journalWrites = true`** (`XdStorageConfig.Builder`, the W-3 default) — KEPT.
  The journal is both the faster measured arm on the canonical shape (10,039 vs
  3,271 tx/s, the fresh pair — ×1.24 over the 2.1.5 arm) and the crash-semantics
  feature (per-append atomicity + the EOF sentinel; TXJOURNAL 2.3.0/19 extends
  this to the transactional journal). The sweet spot's interactive writes want
  exactly this default.
- **The id-index default `Hash`, t = 500** (`XdStorageClassMetadataRegistry.setIndexInformation`)
  — KEPT. `Hash` serves the point-lookup profile that defines the window (the
  `BTree` opt-in is the documented matrix choice for ordered ids/bulk loads);
  the fill-factor sweep at the sweet-spot scale reads sub-noise (t=128 vs t=500
  coldFind 42 vs 60 µs/op — BENCHMARKS § the t-grid), below anything a human
  or an agent notices. Changing a default here would trade the measured-plateau
  for a shift the numbers do not demand — the tuning knobs stay opt-in.

## What it is NOT for (the anti-features, stated equally loudly)

These are deliberate non-goals of the engine — where choosing XdStorage anyway
means fighting the design, not tuning it:

- **Million-record hot writes.** The write path is measured flat to 5·10⁴
  (0.13 ms/tx) and unmeasured beyond; the scan wall (1.33 s per cold scan at
  5·10⁴) and heap ≈ working set (~1.4 KB/object) make 10⁶-record-per-class
  datasets a RocksDB/MapDB shape, not this one (the numbers: § the table above).
- **Binary interop.** The formats are YAML/XML text by design — the reviewability
  is the feature being bought; the serialization price is disclosed, not hidden
  (the canonical-form cold-load cost −11.7%, paid and won back —
  BENCHMARKS-HISTORY § the CANYAML row; the naive-codec write floor 3.0–3.68×,
  the FP-9 baseline). Nobody should pick XdStorage expecting compact page files.
- **Network access / multi-process sharing.** One process holds the folder
  exclusively ([EMBEDDING.md](EMBEDDING.md) § Lifecycle); there is no wire
  protocol and none is planned in the engine — remote/agent access is the
  sidecar's job (task 2.3.0/13 AGENTSIDECAR). For shared memory or a server,
  choose Chronicle Map or a database — § Do not choose XdStorage when, below.

## How it compares (the order-of-magnitude framing)

Ballpark numbers for the alternatives come from public materials and are workload-dependent;
XdStorage numbers are its own canonical baseline (BENCHMARKS.md § Canonical baseline, JDK 21,
quiet machine, generated tables). The point is the *gaps*, not the digits.

| Product | Model | Transactions / MVCC | Query capability | What you build yourself | XdStorage's edge / gap |
|---|---|---|---|---|---|
| **XdStorage 2.1** | Annotated POJO graphs; 3 storage policies | ACID 2PC; MVCC snapshot/RC reads; triggers in-commit; FK delete-vetoes; concurrent-writer staging | Criteria engine, secondary+child indexes, range ops, `ORDER BY`/`LIMIT`/`count`, `explain()` plans | nothing — the annotated class *is* the schema | — |
| **MapDB 3** | `Map`/`Set` over pluggable store | Optional ACID; MVCC store | none (DIY secondary maps) | serialization, indexing, query layer, domain model | XdStorage gives the model + queries; MapDB wins raw simple-op throughput |
| **JetBrains Xodus** | KV snapshots + entity store | ACID, MVCC | scans; rich queries only via DNQ layer | object-graph policies, typed queries | production-proven (YouTrack); no object model |
| **RocksDB** | LSM key-value, `byte[]` | atomic WriteBatch only | none | the entire object/serialization/query layer + JNI dep | 10⁵–10⁶+ writes/s vs XdStorage's ~10³ journaled write-tx/s — choose it when raw write throughput dominates |
| **LMDB (lmdbjava)** | memory-mapped B+tree | single writer, MVCC readers | cursor scans | everything above + native lib | ~10⁶ reads/s; size-vs-address-space limits |
| **Chronicle Map** | off-heap concurrent map | none | none | marshalling, transactions | multi-process shared memory (unique); latency-oriented, not ACID |
| **H2 MVStore** | B+tree maps, MVCC | per-map commit | none (that is H2-SQL's job) | same as MapDB | pure Java foundation; no indexes/search of its own |
| **H2 / SQLite / HSQLDB** | relational | full ACID | SQL — the benchmark everything is measured against | schema + a mapping layer (JDBC/ORM) | unmatched tooling; XdStorage is for when the mapping layer is the pain, not the answer |
| **EclipseStore** | native Java object-graph persistence | lazy/storing semantics, not MVCC queries | none — data lives in heap, query in memory | indexing, querying | same heap≈DB ceiling as XdStorage, without its indexes/queries |

## Where XdStorage wins outright

1. **The typed domain model *plus* a query engine *plus* triggers.** The annotated class is
   the schema; search indexes, child indexes and insert/update/delete triggers are
   annotations on it. Every alternative makes you build at least one of those layers.
2. **Human-readable, pluggable on-disk format.** YAML (default) / XML folders you can `cat`,
   `grep` and diff in code review; custom formats are an SPI. Nobody else in this class
   offers it. Pre-sentinel legacy folders and format generations are handled explicitly
   (EMBEDDING.md § Compatibility).
3. **Real ACID + MVCC semantics at the object level** — 2PC across resources, snapshot or
   READ_COMMITTED reads, triggers inside the committing transaction, deferred-id observers.
4. **Zero native dependencies, Java 8 bytecode, logging via SLF4J only** — deploys anywhere
   a JVM goes, including legacy estates; your logging backend stays yours.
5. **Engineering transparency** — generated benchmark tables bound to archived run manifests
   (BENCHMARKS.md), a flake ledger (FLAKY.md), design records with rejected alternatives.

## Where XdStorage loses today (read before committing)

1. **Write throughput vs KV stores: one to two orders of magnitude.** Writes are
   commit-bound, but the O(N) index rewrite is gone since W-4a (the hash id-index commit
   journal): the canonical write shapes now measure **~3,100 tx/s (journal off) and ~8,100
   tx/s (journal on)** on the data-heavy shape, and the small-write cost is FLAT across the
   design point (0.13–0.27 ms/tx from 10³ to 5·10⁴ objects — BENCHMARKS § Canonical +
   docs/perf/w4a-write-scaling.md). The remaining frontiers: the multi-writer rate (10
   concurrent writers measure 121–158 tx/s aggregate on the heavy indexed shape — the 2.0.x
   convoy is fixed, the per-writer cost is the frontier) and the relation-write path — the
   linear FK growth was removed by the keyed-descent fix (2.2.0/21; the fresh head-to-head
   pair: cascade-save ×2.2–2.5, child delete ×1.2–1.3, parent update ×1.2–1.4, flat in the
   tree size — BENCHMARKS § FK A/B), and sustained multi-10³ writes/s; fsync-grade durability
   costs ~95× on the canonical shape (`writeDurable`, 2026-11-21 baseline).
2. **Power loss loses recent commits by default.** Default writes are crash-safe, not
   power-loss-safe; flip `durableWrites(true)` (~95× write cost on the canonical shape)
   when fsync-grade durability matters. The verified recovery matrix and the after-a-power-loss recipe:
   [EMBEDDING.md § After a power loss](EMBEDDING.md#after-a-power-loss).
3. **Heap ≈ working set.** The record cache holds the working set; there is no eviction
   until disk-anchored scans ship (W-4). Measured: **~1.4–2.0 KB heap per object** at
   N=5k–50k ([design-point probe](BENCHMARKS-HISTORY.md#design-point--the-n50k-boundary-measurement-n50k-docstasks21020))
   — fine at 10⁴–10⁵ objects/class (≈140–200 MB per 10⁵ objects for typical entities);
   disqualifying beyond that — for now.
4. **Single process per folder.** The storage folder is exclusively locked
   (EMBEDDING.md § Lifecycle). Read-only tooling operates on a copy/backup, not live —
   except `XdStorageProvider.verify(folder)`, the read-only integrity walk (VERIFY, 2.1.0):
   it takes no lock and reports a live storage as IN USE ("results unreliable") instead of
   refusing, so a folder can be checked before deciding on recovery.
5. **Runtime wrapper codegen** is a JDK-only default (EMBEDDING.md § Codegen requirements).
   The build-time generation fix (FP-3, 2.2.0) has landed: the `xdstorage-codegen-maven-plugin`
   or the CLI generate the wrappers into the artifact — JRE-only containers and read-only
   working directories are fine, and the cold start is 2× faster without runtime codegen
   (EMBEDDING.md § Running on a JRE). Graal native-image stays untested.
6. **Adoption maturity**: single-maintainer project, first public release 2026-10. Judge the
   docs and the test estate (1,300+ tests, flake ledger, kill-9 recovery suites) on their merits.

## Choose XdStorage when most of these hold

- The data is naturally an **object graph of JavaBeans** (documents with children, catalogs,
  configs, sessions, work queues, domain events) and a mapping layer is exactly the overhead
  you are trying to delete.
- Scale is **10⁴–10⁵ objects per class**, a few GB of folder at most.
- Write rate **≤ ~10³ tx/s sustained** (measured ~3.1k–8.1k tx/s on the canonical write shapes
  on the 2026-11-21 baseline), reads point-lookup-heavy (indexed reads: 10³–10⁵ ops/s
  depending on residency — BENCHMARKS § Canonical, `loadById_indexBaseline`,
  `searchByPrimaryEquals`).
- **Operability matters**: files you can inspect, a folder you can back up with `cp -r`
  while closed ([tested guarantee](EMBEDDING.md#backup-and-restore)), no server, no native
  library.
- You want **ACID + snapshot reads + triggers without a DBA**, and lazy loading/id
  generation semantics ORM gives you — without ORM's runtime cost and schema.
- Java 8 bytecode or a no-native-lib constraint rules out SQLite/RocksDB/LMDB.
- The data benefits from being **readable by non-JVM tools** (auditors, scripts, editors).

**Concretely good fits:** desktop/rich-client apps, IDE plugins and developer tools,
edge/IoT gateways, k8s operators' local state, microservice-local domain stores below the
SQL line, build/CI tooling state, test fixtures and golden-data sets (readable diffs!),
embedded configuration/feature-flag stores with queries and triggers, **AI-agent memory
and state stores** (the readable YAML records are the agent-parseable surface; the
read-only inspection + the trust boundary + the recovery recipe ship as
`XdAgentStore`/`xdstorage-tools` since 2.2.0 — NOT a vector store: no embeddings, the
criteria engine is the query surface).

## Do not choose XdStorage (yet) when

- You need **>10³ writes/s sustained**, multi-GB data, or heap-independent datasets →
  RocksDB / MapDB.
- **Multiple processes** must share one store → Chronicle Map, or put a server in front.
- You need **SQL, joins or analytics** → H2/SQLite. (The full-text search landed in
  2.3.0 — the word-family matching, the fuzzy correction, the BM25 rank; for
  phrase/proximity and the Lucene analyzer ecosystem, stay with Lucene.)
- You run **JRE-only containers or Graal native-image** today → blocked by runtime codegen
  until FP-3 (AOT wrapper generation) ships; the line moves then.
- You require multi-year vendor support guarantees — see the maturity note above.

## The numbers, in one table (canonical baseline — BENCHMARKS.md)

| What | Measured | Scenario in BENCHMARKS.md |
|---|---|---|
| Point read by id (cache-resident) | ~217k ops/s | `loadById_indexBaseline` |
| Indexed EQUALS search | ~225k ops/s (≈ a plain id load) | `searchByPrimaryEquals` |
| Selective range (`BETWEEN`, `GT`) | ~24k / ~15k ops/s (vs ~1.5k for a scan) | `searchByPrimaryBetweenSelective`, `searchByPrimaryGT` |
| Paged range (`ORDER BY` + `LIMIT 50`) | ~15.9k ops/s | `searchByPrimaryBetweenPagedLimit50` |
| Scan path (no selective primary) | ~1.5k ops/s — O(dataset), keep primaries `EQUALS`/selective | `searchByScanNotEqualsPrimary` |
| Read-only transaction (begin→load→commit) | ~71k ops/s | `readOnlyTx` |
| Indexed save+delete (entity with children) | ~600 ops/s on the 2026-11-21 set (-24% code-level vs 2026-10-24 — the correctness wave's price on the indexed-write path, tracked in the W-4 ledger; see BENCHMARKS.md § the delta) | `saveAndDeleteIndexedShipWithCrew` |
| Indexed rename/update | ~1.7k ops/s (the W-4b key-tree journal is in; the -8% code-level residual is attributed to the same correctness wave) | `updateShipRenameSearchKey` |
| Data-heavy write (journal on/off) | **~8,100 / ~3,100 tx/s** — the O(N) index rewrite removed by W-4a (2.6× journal ratio) | `writeDataHeavy` |
| `durableWrites=true` | ~82 ops/s — **fsync costs ~95×** on this shape; off by default | `writeDurable` |
| Batch commit | ~1,400 tx/s @ 10 obj → ~14 tx/s @ 1000 obj; objects/s **flat ~14k–15k** at every batch size (the archived 2026-10-24 set showed ~24k–31k; the same-rev re-run showed the archived batch numbers were machine-state-flattered — the same-code delta is -5%, BENCHMARKS.md § the delta) | `commitBatch` |
| Small write at N=50k | **0.13 ms/tx** (flat from 10³ to 5·10⁴ — was 64.9 ms/tx pre-W-4a) | docs/perf/w4a-write-scaling.md |
| Concurrent writers (10 tx, heavy indexed shape) | **121–158 tx/s aggregate, p99 84–113 ms** — the 2.0.x lock-timeout convoy (~1 tx/s) is fixed | the TREEOVERLAY stress record (task 53, FKBENCH conditions; the attribution note in BENCHMARKS § the delta) |
| FK-related writes (the split) | **parent update 1.25–1.35× — INSIDE the ≤2× band at every size**; cascade-save **19.7–24.2×**, child delete **12.4–19.1×** — the degradation is now FLAT in the FK-tree size (the linear O(relations) scan is fixed by the task-21 keyed descent: 160.3× → 19.7× at 100k relations, 8× faster); the remaining flat constant = the per-op write fanout (the follow-up round); **FK reads are free (~0.8–1.0×)** | `XdStorageForeignKeyBenchmark` (the FK A/B subsection; the post-fix set 2026-11-23) |

Conditions: 2026-11-21 (BENCHREFRESH — the full 2.1.0 feature set: W-4b/W-4c, the TREEOVERLAY write path, the commit-time revalidation; the FK engine idles on these entities), JDK 21.0.7, quiet Linux box —
**AMD Ryzen 9 5900X (12 cores / 24 threads), 64 GB RAM, NVMe SSD (970 EVO Plus), ext4** —
WARN-console logging, YAML format. The storage pair matters: the durability cost (~95×
with `durableWrites`) is an NVMe-ext4 fsync cost — an HDD shifts it materially. Full
manifest + the attribution notes in `docs/perf/canonical-baseline-2026-11-21/` (the
predecessors: `docs/perf/canonical-baseline-2026-10-24/` and `-2026-10-22/`; the
delta table lives in BENCHMARKS.md § the delta vs BOTH predecessors). Re-run:
`bash scripts/run-benchmarks.sh full`.

Every number above has its field frame and a per-family "in real terms" reading on
[BENCHMARKS.md](BENCHMARKS.md) (§ In context — what the figures measure, the sourced
order-of-magnitude cross-product comparisons, and the write-gap fix plan).

## Query plans: the runtime face of this cost model (EXPLAIN, 2.1.0 task 25)

`storage.explain(Class, indexName, query)` returns the plan the engine would take — the
runtime face of the table above. Paths: `INDEX_SEEK` (EQUALS on the search tree),
`INDEX_RANGE_WALK` (the FP-1a bounded ordered walk — requires a B+tree; a range on a class
whose **id index is Hash** falls back to `SCAN` per the fallback contract), `SCAN` (no
criteria, `NOT_EQUALS`/non-seekable criteria, an index tree not yet built). The plan
reports the bound shape, the post-filters, the shaping and the degradation reason; it is
built from the same routing classification the execution lives by, so it cannot disagree
with it, and it never executes anything.

## Where to go next

- [GUIDE.md](GUIDE.md) — the full guide (data model, transactions, search engine, foreign keys).
- [README.md](../README.md) — the landing page and the quick start.
- [examples/quickstart](../examples/quickstart/README.md) — a runnable end-to-end sample:
  open → tx → save → indexed query → range query → commit → reopen → shutdown.
- [EMBEDDING.md](EMBEDDING.md) — the operational contract (lifecycle, threads, codegen,
  durability, compatibility matrix).
- [PERFORMANCE-RECOMMENDATIONS.md](history/PERFORMANCE-RECOMMENDATIONS.md) — how index type, fill
  factor and fragment size trade off; the structural knobs.
- [FLAKY.md](history/FLAKY.md) and [BENCHMARKS.md](BENCHMARKS.md) — how the project measures and
  discloses its own quality. Trust, but verify — the tools to verify are in the repo.
