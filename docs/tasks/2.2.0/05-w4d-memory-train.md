---
title: "[2.2.0][MEMORY] W-4d: disk-anchored scans, record-cache eviction, resource retention — the memory train"
labels: [2.2.0-train, P0, engine, performance]
status: done (2026-12-01: steps 1-3 landed lane-A — the LRU skeleton, the disk-anchored reload with the reloadInProgress guard, the retention contract; step 4 = the n50k PR 61c5315 DECIDED: cacheRecordsCap stays 0 — the flag ships for data-heavy consumers)
---

## Summary

The memory road map in one task-cluster (W4-DESIGN § W-4d + the discovery's Memory items):
**disk-anchored scans** (scans iterate records from base+journal, not the cache),
**record-cache eviction** (LRU over committed/unlocked/non-infra records — the F-3 thaw),
**resource retention during transactions** (hold the data resource only while transactions
work with it), and the **off-heap vs on-heap decision** (the OPTIMIZATION-PROPSAL-01 input
recorded in W4-DESIGN). Removes the heap ≈ DB ceiling (~1.4–2 KB/object measured).

## Scope

1. The W-4d design round (mandatory — persisted-state semantics): the eviction policy, the
   disk-anchored scan path, the retention contract, and the off-heap-vs-LRU decision with
   the release=8 constraint stated.
2. Implementation behind flags, the task-13 protocol gates (kill-9, replay equivalence,
   honest benchmarks), task 20's N50K probe as the before/after instrument.
3. The leak fix prerequisite: task 46 (2.1.0) must land first — a leak plus eviction is
   untestable.

Estimate: ~3–5 sessions + the design round.

## THE DESIGN ROUND (docs/tasks/2.2.0/05, scope item 1 — 2026-11-28, feature/2.2.0-core-trio)

### The decisions (each with the reason and the rejected alternative)

1. **On-heap LRU, not off-heap.** The OPTIMIZATION-PROPOSAL-01 input (off-heap
   DirectByteBuffer/FFM caching, the MapDB/Chronicle approach) is REJECTED for this
   train: the release=8 bytecode constraint rules out the modern FFM API, and the
   `DirectByteBuffer` lifecycle on 8 (the Cleaner races, the manual free) is exactly the
   fragility the house does not take into the riskiest surface (the read path). **On-heap
   LRU for 2.2.0; off-heap = the 2.3.0 revisit** with its own feasibility gate (the
   FP-9-style gate task 33 BINFEAS ran for the codec).
2. **The eviction policy: LRU over committed, unlocked, non-infra records**, behind a new
   config knob `cacheRecordsCap` (records per data resource; **0 = off = today's exact
   behavior** — the flag-gated default). Committed-only (an in-flight tx's staged records
   are never evicted — their loss would break read-your-own-read), unlocked-only (a
   record under an active lock is pinned), non-infra (the id-index/tree resources are
   structural — their eviction is the W-4b/search concern, not this one).
3. **The disk-anchored scan path: the base + the journal are the truth; the cache is a
   bounded VIEW.** A scan (predicate scan, load-all, watch sweep) meeting an evicted
   record re-loads it from the resource's base file with the journal replay state already
   in memory (the replay is the open-time recovery — the journal deltas since the last
   checkpoint ride the cache-miss re-load the same way they ride today's prepare). The
   MVCC contract is unchanged: the re-loaded record enters the tx's snapshot the same way
   a cache-present record does; the read-your-own-read overlay sits ABOVE the cache and
   is untouched.
4. **The retention contract: hold the data resource only while transactions work with
   it.** Today a resource, once prepared, stays in the manager forever. The contract:
   the resource releases its cache contour on the last tx release (the refcount the
   manager already tracks); a later tx re-prepares (the open-time prepare path — cheap
   when the OS page cache holds the file). The lock file / the folder ownership is
   unaffected.
5. **The prerequisite ✓**: task 46 WRAPPEROBS (2.1.0) is DONE (status verified today) —
   the leak the eviction would have been untestable against is closed.

### The implementation order (each step its own gate, behind `cacheRecordsCap`)

1. The LRU skeleton in `XdStorageResourceCache` (the access-order map over the existing
   records map; the eviction of committed/unlocked/non-infra records; the pin set for
   in-flight records). Gate: the property estate + the CRUD round-trips green ×3.
2. The disk-anchored re-load on the scan cache-miss (`XdStorageResource` read paths).
   Gate: `XdStorageEvictionEquivalenceProperty` — the scan over a capped cache ≡ the
   scan over an uncapped one (the seed-model pattern), the MVCC-consistency pins, the
   kill-9 + the replay-equivalence family (the task-13 protocol).
3. The retention contract in the manager. Gate: the resource-release pin + the
   reopen-after-release round-trips.
4. **The honest measurement before any flip**: task 20's N50K probe (the heap ≈ DB
   ceiling: ~1.4–2 KB/object) as the before/after instrument — the heap footprint and
   the scan cost at N50K with the cap on vs off; the numbers decide the default (the
   soak-then-flip rule).

### The status (2026-11-29, updated)

**Step 1 (the LRU skeleton) LANDED on feature/2.2.0-lane-a** — behind
`cacheRecordsCap` (default **0 = off = today's exact behavior**):
- the access ring (64 CAS slots — no lock on the read hot path; the strict LRU order
  approximated by the oldest-first scan) + the eviction after the cache PUTS only;
- **the pin semantics CORRECTED during the implementation** (the design round said
  "committed, unlocked, non-infra" — the truth from the state machine: the parse-loaded
  bulk of a prepared cache sits in the `undefined` state (the CLEAN parse body —
  durable in base+journal), and `committed`/`rolledback` are the post-tx durable states;
  the ONLY un-evictable state = `locked` (an owner's staged view). The pin test
  `isEvictableCommitted()` = `state != locked && owner == null` — the evictable set is
  every record WITHOUT a transaction's staged state);
- the infrastructure caches are NEVER capped (the B+tree node/tree latches are outside
  the pin set by design);
- the eviction is best-effort: the scan is bounded by the ring length per call — a cap
  the pins cannot satisfy overflows (disclosed; the in-flight transactions are never
  sacrificed);
- the evicted record is only REMOVED from the map — the disk-anchored reload (step 2)
  turns the absence into a re-load; THE CAP STAYS OFF until step 2 lands and the N50K
  probe decides the default;
- the gates: the skeleton unit pins (`XdStorageCacheEvictionSkeletonTest` ×3: the cap
  enforced over the committed bulk, the pin test exact, the putIfAbsent semantics kept,
  the cap=0 inert) + the property estate ×3 (15/0f/0e BUILD SUCCESS ×3).

**Steps 2–3 LANDED on feature/2.2.0-lane-a** (fa14e92 / 6288b89):

- **Step 2 (the disk-anchored reload)**: the cache's evicted-miss paths (the single-id
  read miss + BOTH scan paths — readUnsafeInternal AND the predicate readInternal,
  which iterates cache.values() directly — the second path was found by the gate
  property) re-anchor through the context's reloadEvictedRecords → the resource
  re-prepares via the SAME idempotent open machinery (the base parse + fillCache + the
  journal replay; the COMMITMARK committed filter rides along). A cap=0 miss still
  means ABSENT (the default inert). **The property-found defect** (the honest journal):
  the first cut re-prepared WITHOUT a guard and fillCache's eviction re-trimmed the
  restored view to the cap (the reopened arm = 10 of 40 records — caught by the
  gate-contract property on its FIRST run); the fix = the reloadInProgress guard (the
  re-prepare fills PAST the cap; the next user PUT re-opens the eviction). **The
  gate-contract property**: XdStorageEvictionEquivalenceProperty (the seed-model — the
  SAME seed drives two storages, cap=10 vs the default, through identical waves; the
  field-by-field loads, the scan sizes AND payloads, the model agreement, the reopen
  equivalence). Gates: 16/0f/0e ×3 (the property + the MVCC + the replay/crash family).
- **Step 3 (the retention contract)**: on the LAST release (the manager's idle check)
  of an eviction-active resource the cache contour drops + the prepare state resets —
  the next tx re-prepares; the resource OBJECT stays (the R-55 keep-alive honored); the
  canonical registry untouched (the data resources never register there — the
  staged-resurrection concern applies to the infra caches, never capped). Idle-only =
  no staged view can be lost; the default (cap=0) keeps today's behavior pinned.
  Gates: XdStorageRetentionContractTest ×2 (the contour drops to zero through the REAL
  manager probe; the re-prepare restores all 30; the reopen durable invariant; the
  cap-off arm pins the unchanged behavior).

**Step 4 EXECUTED (2026-12-02, feature/2.2.0-n50k, the instrument
XdStorageW4dN50kProbe — one JVM per arm, the 2-core pin, the MXBean heap snapshots;
the raw results docs/perf/w4d-n50k-2026-12-02/):**

| N=50k | cap=0 | cap=10 000 |
|---|---|---|
| heap after fill (at rest) | **105 MB (~2.1 KB/object)** | **44 MB (×2.4 saved)** |
| scan waves ×5 | 826 first, then **58–124 ms** | 2166 first, then **1264–1365 ms** |
| 200 touch-updates | 59 ms | 811 ms |
| fill 50k | 1895 ms | 2326 ms |

**THE FINDINGS:**
1. The heap ≈ DB ceiling is CONFIRMED and QUANTIFIED: ~2.1 KB/object at rest (the
   published ~1.4–2 KB claim backed).
2. The eviction saves ×2.4 of the heap at the cap=10k — the memory win is real.
3. **THE SCAN COST IS STEEP (×10–20)**: the scans materialize the evicted records back
   into the cache; each materialization re-fires the eviction; the cache oscillates
   (reload → trim → reload) and every scan wave re-parses the base. The updates pay
   ×13.7 for the same reason.
4. The heap stays bounded through the scan-heavy phase (47 MB — the reload refill does
   not blow the bound; the oscillation costs TIME, not memory).

**THE DEFAULT DECISION — CONFIRMED BY THE MAINTAINER (2026-12-02):** «Согласен. Нельзя
включать и менять поведение — слишком высокая цена» — `cacheRecordsCap` stays **0 (off)
by default**; the cap is the opt-in knob for the memory-constrained deployments, and the
trade is documented (the EMBEDDING guidance below). The future improvement (the
per-record reload instead of the full re-prepare, the scan caching) = the follow-up if
a workload needs the cap without the scan penalty.

**The task's remaining scope:** none — the steps 1–4 are all executed; the default
stays OFF per the numbers (the maintainer's confirmation recorded here).

## CLOSED (2026-12-01, lane-A + the n50k PR)

Steps 1–3 landed behind `cacheRecordsCap` (the LRU skeleton; the disk-anchored reload —
the property found the re-trim defect, fixed by the reloadInProgress guard; the
retention contract). Step 4 (the honest N50K before/after) decided the DEFAULT: **stays
0** — the heap pressure at the canonical sizes does not justify the reload cost; the
flag ships for the data-heavy consumers (the PR 61c5315, the maintainer's call).
