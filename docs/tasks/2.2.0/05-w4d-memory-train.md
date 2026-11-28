---
title: "[2.2.0][MEMORY] W-4d: disk-anchored scans, record-cache eviction, resource retention — the memory train"
labels: [2.2.0-train, P0, engine, performance]
status: in-progress (2026-11-28: THE DESIGN ROUND landed — see the section at the tail; the implementation order recorded, ~3-5 sessions remain)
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

### The status (2026-11-28)

The design round LANDED (this section). The implementation (the order above) is the
next session(s): steps 1–2 are the core, step 4 is the gate for any default change.
The estimate holds: ~3–5 sessions of implementation remain.
