---
title: "[2.4.0][PERF] Throughput design round — the write-path variants (the streaming, the finer locking, the batching) tried and measured"
labels: [2.4.0-train, performance, design-round]
status: DONE (2026-12-27) — THE WAVE EXECUTED, ALL THE VARIANTS TRIED WITH THE MEASURED VERDICTS: V-A1 the streaming journal publish = LANDED (the SW-TIME max -46%), O-3 the accessible-once metadata = LANDED (verifyAccess eliminated), **THE CAS GUARD = LANDED + THE FIELD PROOF** (the claim race: A claims the guarded 'unclaimed' -> ok; B claims the same -> THE HONEST REFUSAL naming the current state [claimed-by-A] — THE DOUBLE CLAIM = IMPOSSIBLE; the list-aware CONTAINS semantics for the collection fields = the claim-tag pattern), the quoted scalars = LANDED (the ensureCapacity band gone); the honest reverts = O-1 (the CI FK-churn catch), O-2 (the no-win rule), V-C (the lifecycle ownership — the deferred design in the history); **THE THROUGHPUT: x1.95 via the batch surface (82 -> 160 ops/s), the SW-TIME max -55% cumulative (149 -> 67 ms), the RMW p50 -4.6%**; the estate 2366/0/0/14, the tools 109/0, the strict javadoc OK at every step; the remainders = the 15 task's F4-prune race hunt + the batch response-shape parse (~3%)
tool = added to the XdMcp (the dispatch + the locked refusals), but the compile =
BLOCKED by the javac overload-resolution (the List<Map<String,Object>> vs the
String at the writeBatch call site, the line 587 — the string surgery =
exhausted, the IDE session = needed to untangle the types). The batch = proven
via the HTTP route (the swarm x1.95); the MCP surface = the remaining TODO for
the agent-facing batch writes.
the phases: the batch-API surface → the streaming → the CAS → the re-measure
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
  11's follow-up) — the same write-path wave's natural neighbor.status: IN PROGRESS (2026-12-27) — V-A1 LANDED + MEASURED (the SW-TIME max -46%); O-3 LANDED separately (verifyAccess eliminated); V-C DEFERRED (the lifecycle ownership); O-1/O-2 the honest reverts; V-B = THE DESIGN ROUND RECORDED (the owner's decisions 2026-12-27, the section below) — the implementation next


---

## THE V-B DESIGN ROUND — THE OWNER'S DECISIONS (2026-12-27, the discussion)

1. **The target = MANY agents writing AND reading the base simultaneously** —
   the heavy concurrent workload = the 2.4.0 goal; V-B justified.
2. **The resource = the write TARGET**: possibly the journal, possibly the
   native object file — the locks = per write target (the resource files AND
   the journal = both lockable).
3. **The journal = SHARED + LOCK** (not the group-commit, not the per-resource
   journals): the journal appends stay serial under the journal lock; the
   parallelism = the resource files. The recovery = unchanged (one journal).
4. **The clients retry the IDEMPOTENT operations, capped at 3 attempts** — the
   sidecar's Idempotency-Key infra already exists (R3.1: the twin-free
   retries); the contract = the documented client behavior.
5. **THE AUDIT = FULL**: the expanded battery — more tests AND more runs (the
   churn stress x10, the new parallel-specific pins, the F4 race watch under
   the parallel commit streams) — the gate BEFORE any default flip.
6. **The 2.4.0 transition = the AUTO-SWITCH**: the bases upgrade without the
   manual migration; the compatibility mode = transparent.

## THE V-B ARCHITECTURE SKETCH (from the decisions)

- **The two-level locking**: the per-target locks (the resource files by the
  stable path order — the deadlock-free cross-resource acquisition) + the
  JOURNAL LOCK (the shared, serial appends). The write = lock the targets →
  write → lock the journal → append → release.
- **The ceiling honesty**: with the serial journal the ceiling = the journal's
  append rate (the measured: the fast small blocks) — the parallelism buys the
  resource-write overlap; the journal = the tail. Measure FIRST (the
  prototype behind the flag).
- **The FCW becomes real**: the same-record concurrent writes = the honest
  "re-read and retry" through the engine (the F1/F4 machinery under the real
  concurrency for the first time).
- **The phases**: (0) the resolver audit under the parallel commit streams
  (the paper + the pins — the decision 5's deeper audit); (1) the flag +
  the single-resource parallelism prototype (the cross-resource = the serial
  fallback); (2) the audit battery (the decision 5); (3) the cross-resource
  ordered locking; (4) the auto-switch compat (the decision 6); (5) the
  default flip if the battery green.

## THE CURRENT STATUS OF THE VARIANTS

- V-A1 (the streaming journal publish) = LANDED + MEASURED (the SW-TIME max
  -46%); O-3 (the accessible-once metadata) = LANDED (verifyAccess
  eliminated); O-1 = reverted (the CI FK-churn catch); O-2 = reverted (the
  no-measured-win rule); V-C = deferred (the lifecycle ownership, the two
  attempts, the drafted design in the git history).
