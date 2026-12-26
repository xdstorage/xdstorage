---
title: "[2.4.0][PERF] Throughput design round — the write-path variants (the streaming, the finer locking, the batching) tried and measured"
labels: [2.4.0-train, performance, design-round]
status: IN PROGRESS (2026-12-27) — **V-A1 (the streaming journal publish) LANDED + MEASURED** (the SW-TIME max -46%, the StringBuilder band -14% relative, the BufferedWriter -17% relative; the WAL 18/0). **O-3 LANDED separately** (the accessible-once metadata: verifyAccess eliminated from the profile). **V-C ATTEMPTED TWICE = DEFERRED to the engine-design wave**: the persistent channel fights the JOURNAL LIFECYCLE OWNERSHIP (the attempt-2 = the WAL 18/0 but the 95 deterministic estate errors — the lifecycle close/cleanup + the static cache across the tests + the wipe/reopen beyond the setup retry); the drafted design (the extracted appendOnce + the invalidateAppendChannel + the retry-on-SETUP-only) = in the git history for the careful IDE implementation. **O-1/O-2 = the honest reverts** (the CI FK-churn catch; the no-measured-win rule — the real prize = the streaming for the resource files). **THE MEASURED CUMULATIVE**: the SW-TIME max 149 -> 67 ms (-55%), the ops +3.4%, the RMW p50 -4.6% (docs/PERFORMANCE.md = the numbers page). REMAIN: V-B (the design-first), V-C (the deferred — the lifecycle owner first), V-D = done (the 12 task).
---

## THE PROBLEM (the measured)

The write throughput per base = the queue ceiling: the single-writer seat
serializes every record write, and each write passes the in-memory
serialization band (~45% of the swarm CPU by JFR: the StringBuilder ladder +
the StringWriter buffering + the BufferedWriter IO) before the atomic file
replace. The read path = fast (the p50 1.4ms) — the ceiling = the WRITE side
only. The stability = NOT the problem: 903k ops, 0 lost, 0 double claims, the
invariants hold — the ceiling = the throughput price of the correctness
choice.

## THE DESIGN ROUND (the variants to consider AND measure — not to argue)

**V-A — THE STREAMING SERIALIZATION** (the in-memory band removal):
the emitter writes straight to the atomic file writer — the StringWriter
stage disappears. The variants inside:
- V-A1: the direct-to-file emitter (the simplest; the crash-safety stays in
  the atomic-replace contract).
- V-A2: the streaming + the size-adaptive buffer (the pre-sized
  BufferedWriter per the record count).
The risk: the journal block = also the in-memory composed (the same surgery
per site); the error paths = the half-written temp files (the atomic replace
absorbs them — verify).

**V-B — THE FINER-GRAINED WRITE LOCKS** (the seat split):
the per-RESOURCE writer locks instead of the whole-base seat — the disjoint
resources write in parallel. The variants inside:
- V-B1: the per-resource seat (the resource-level locks; the cross-resource
  tx = the staged writes stay serial — the FCW lives again?).
- V-B2: the optimistic concurrency on top (the CAS/rev — the sibling feature
  task): the conflicting writers retry, the non-conflicting = parallel.
The risk: THE BIGGEST — the concurrency correctness (the F1/F4-era machinery
assumes the serial writes); the pins (the F1/F4 estate + the swarm invariants)
= the gate. This variant = the design-first, the prototype-second.

**V-C — THE BATCHED JOURNAL FLUSHES**:
the N writes coalesce into one journal block write (the swarm's 606
writes/sec = mostly the journal appends). The risk: the durability point
shifts (the batch window = the loss window — the durableWrites contract!).
The honest scope: the batch ONLY for the non-durable mode, the durable =
per-write as today.

**V-D — THE ACCESSOR CACHE** (O-3 from the 12 task, folded here): the
serialization's reflection ~8% — the independent micro-target, the same TDD
cycle.

## THE TDD/MEASUREMENT PROTOCOL (binding, per the 12 task's lesson)

1. The Step-0 pins before any change: the existing pins (the serialization
   hot-path trio) + the crash-safety pin (the mid-write failure = the base
   file intact — V-A's contract!) + the durability pin (V-C: the durable mode
   = the per-write fsync point unchanged).
2. The baseline: the swarm numbers (the clean box: 903k/300s, the RMW p50
   231ms... wait — the clean p50 = the reads; the write-side p95 = the
   measured target) + the JFR artifact per variant.
3. One variant per change-set; the measured delta or the revert (the 12
   task's rule).
4. V-B = the design round FIRST (the correctness argument on paper + the
   F1/F4 estate as the gate), then the prototype behind a flag, then the
   estate.

## THE DECISION CRITERIA

- The write p95 at N=16 improves ≥2x without the read-p50 regression.
- The crash-safety and the durability contracts unchanged (the pins).
- The F1/F4 estate + the swarm invariants green.
- The honest no-win = the revert + the record (the 12 task's precedent).

## THE RELATED (the sibling filing)

- The conditional writes (the rev/etag CAS) = the correctness FEATURE (the
  app-level lost updates = the current honest limit) — the separate task on
  the same swarm evidence.
- The W1's resource-level before-image = the correctness hygiene (the task
  11's follow-up) — the same write-path wave's natural neighbor.
