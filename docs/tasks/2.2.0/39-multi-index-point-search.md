---
title: "[2.2.0][IDXPT] Point search on a MULTI (duplicate-key) tree scans the whole leaf chain — the R-46 ban revisited with the task-32 walk machinery"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-04, the 39rescope round: ALL THREE STREAMS resolved — B the mixed-type seek NPE fixed (the null-guarded key toString; the type-mismatched seek = the honest empty result, the pin); A the hydration probe DONE-NEGATIVE (the per-object layout unbatchable — the hydration price is INTRINSIC to the per-object layout, the FP-9/2.3.0 territory); C the positioning descent DEFER to 2.3.0 recommended (the scaling insurance at N≥1M; the N50k noise band proven; the R-46 rebuttal pin + the stab materialization requirement recorded in the history))
---

## Summary

The engine deliberately forbids vertical descents on MULTI trees (the javadoc at
`XdStorageBTree.java:1398–1399`, the ban comment at 1441 — R-46: splits may reorder
duplicates between left and right branches). The consequence: EVERY point search on a
secondary index with duplicate keys scans the whole leaf chain. The evaluation's
cited row: at N=50k the selective range query falls from 5 219 to 110 ops/s
(BENCHMARKS.md § N50k). Task 21 fixed the FK relations path (the keyed descent, the
router LEFT); the GENERIC index search still pays the chain.

## Why

- Secondary indexes with non-unique keys are the common case (status, dates, owners) —
  the search cost growing linearly with the INDEX SIZE (not the result size) is the
  worst scaling law the engine has.
- The building blocks now exist and are battle-tested: the DUPKEYS between-equal-
  separators descent (2.1.0) + the task-32 delete chain walk (deep-locked, chain-atomic
  within the walk frame). R-46's reasons can now be addressed by the same discipline
  instead of the blanket ban.

## Scope

1. The design note FIRST (the house rule): why the blanket ban existed, why the
   between-separators descent + bounded chain walk is sound against the R-46 split
   reordering (the task-32 walk's locking argument restated for reads), and what the
   epoch/walk retry (task 23) adds on the read side.
2. The implementation: the MULTI point search descends into the key's separator window
   and walks only that key's range — never the whole chain.
3. The benchmark gate: the N50k selective-range row restored toward the unique-tree
   band; the honest before/after in BENCHMARKS.md (the FKBENCH attribution method).
4. The gates: the btree estate ×3, the DUPKEYS/DUPRACE families (the descent is shared
   ground), the invariant suite, the quick-gate ×3.

## Out of scope

The B-link tree upgrade; the FK relation paths (task 21 owns them); range-query shapes
beyond the point/bounded-range case.

## Acceptance criteria

- [ ] The design note with the R-46 rebuttal recorded.
- [ ] The N50k selective-range benchmark row re-measured, the delta published.
- [ ] The DUPKEYS + DUPRACE estates ×3 green (the shared descent unchanged where it must be).
- [ ] The quick-gate ×3 green.

Estimate: ~2–3 sessions.

## References

- The self-authored evaluation 2026-11-23, §3.3.4 (+ BENCHMARKS.md § N50k, their line refs)
- `XdStorageBTree.java:1394–1441` — the javadoc + the R-46 ban comment
- Task 32 DUPRACE (the chain-walk machinery + its locking argument)
- Task 21 FKWRITE (the keyed-descent precedent on the FK paths)
- Task 23 R56SCAN (the epoch/retry the read walk inherits)


## PROGRESS (2026-12-02, lane-B): the re-measure + the honest split of the premise

**The point-search half: DONE by FKWRITE** (the keyed descent, the `<=` router, the
stab materialization — all in main): search_equals at N=50k = **351,669 ops/s** in the
profiling driver (the whole-chain MULTI scan is gone for the point lookups; the
stale javadoc corrected — "the whole leaf chain is scanned" no longer true for find).

**The range-search half: NOT DONE — the re-measure PROVED it.** The
DesignPointProbe's selectiveRange re-run on the merged main (the same instrument/protocol
as the historical row): **102.9 ops/s at N=50k vs the historical 110.0 — UNCHANGED
(same-band)**. The mechanism: `readRange` (FP-1a) positions from `firstLeaf` and relies
on the early termination at the upper bound — the LOWER-bound positioning (the walk
traverses every key < fromKey) is still O(N). The old claim "the selective range falls
from 5,219 to 110" is REPRODUCED on the current main (the box differs from the
canonical — the same-band honesty applies).

**The remaining scope (the honest split):** the descent-based LOWER-BOUND positioning
for readRange — the keyed descent lands at the range's fromKey leaf (the same
first-ge-left rule the find uses), then the FP-1a bounded walk forward. This is an
ENGINE change (~1 session: the positioning + the epoch guard interplay + the pins).
The task stays in-progress; NOT a lane-B quick item.

## THE DESIGN NOTE (2026-12-04, the range round — the lower-bound positioning)

**Why the blanket ban existed and why it is now sound.** R-46 forbade the vertical
descents on MULTI trees: splits move duplicate keys BETWEEN left and right branches, so
a descent by a duplicate key could land RIGHT of duplicates living left of an
==separator. THE FKWRITE (21) canon fixed the rule, not the ban: the descent routes by
«the FIRST separator >= key → LEFT child» — the landing is the LEFTMOST subtree that
can hold the key at all (every left subtree's keys ≤ its separators < key is
impossible to violate: the separators bound their subtrees). Duplicates reordered by
splits/borrow live RIGHT of the landing or WITHIN it — the forward walk from the
landing collects them; living LEFT of the landing is IMPOSSIBLE by the separator
bound. The production FK paths have run this descent since task 21 (the routing-
symmetry pin). The range read inherits the same argument: the fromKey landing =
the leftmost position that can hold ≥ fromKey; everything LEFT of the landing is
< fromKey (filtered out by definition).

**The chain discipline**: the walk from the landing = the latch-coupled forward walk
with the stab materialization (the LKLEAK-family block the node find carries — the
REOPENED tree's next links are parser stabs; without the R-53 materialization the walk
ends after the landing leaf — the STORMFIX-2 trap, pinned), the mixed-structure
exposure = the same posture the find's duplicate chain walk has always had (the
range's callers = the streaming viewers; the task-23 epoch work owns the stricter
contract where needed).

**The composition**: the node-level `findRangeFromLeaf` = the find's DESCENT phase
verbatim (the `<=` router, the snapshots under the monitors, the latch choreography,
the retryFind on the tryLockRead loss) with the COLLECTION phase replaced by the range
walk (the from-filter only on the landing leaf; the to-abort via the existing
`RangeWalkAborted`; the stab materialization on every next hop). The tree-level
`readRange`: fromKey == null → the existing full-chain read() (unchanged); fromKey !=
null → the root-stub materialization + the R-54-budget retry loop + the descent +
the bounded walk. The FP-1a overlay semantics unchanged (both paths = the physical
walk the callers know).

**The red-before (this box, N=50k)**: selectiveRange = **81.0 ops/s** (3000 ops in
37 s — the DesignPointProbe, the same instrument/protocol as the historical 110/102.9
rows; the same-band).


## THE RANGE ROUND (2026-12-04) — attempted, measured, REVERTED: the premise refuted

**THE IMPLEMENTATION** (reverted): the node-level descent primitive (the FKWRITE canon
verbatim — the «first separator >= key → LEFT child» router, the snapshots, the latch
choreography) + the tree-level flow: the descent under the tree read latch → the
landing release → the FORWARD-CHAIN PREWARM from the landing (the R-38 discipline —
the chain IO under the per-node write locks, NEVER under a held read latch) → the
IO-free walk from the landing through the range viewer. The correctness pins ×4 green
(the descent = the filtered full-walk reference element-by-element across the 100+
boundary combinations on the duplicate-heavy trees; the R-46 rebuttal pin — the
==separator duplicates of the from key serve from both sides; the bounds).

**THE MEASUREMENTS (the same box/protocol, N=50k):**
- the wide range (the probe's BETWEEN 100k–200k = **28% of the data = ~14k hydrated
  results**): before **81.0** → after **86.2/85.1** ops/s = the noise band;
- the genuinely narrow range (BETWEEN 150k–151k = ~143 results): before **1436.7** →
  after **1403.4/1393.8** ops/s = the noise band;
- THE REFUTATION: the firstLeaf walk's O(N-keys) = the KEY-COMPARISON pass — the
  comparisons are cheap (no hydration in them; the records hydrate only for the
  in-range keys) — **the positioning was never the range's dominant term**. The
  historical «5219→110» collapse = the RESULT-SIZE/hydration story: the «selective»
  range hydrates 14k records — the hydration IS the cost. The old-engine artifact
  (the pre-FKWRITE search path) explains the historical depth.

**THE REVERT'S TRIGGER**: one unexplained NPE on the real-file reopen estate
(`XdStorageSearchIndexKey.toString()` with `objectId=null` — the lead: a null-objectId
key reaching the walk's mixed compare; the search-op keys carry objectId=null by
construction — the entry point of the null key into the WALKED tree = the open
question). The houses rule: an incompletely-understood fix in the core = worse than
the documented limitation — the revert removes it; the lead lives here.

**THE REMAINING RANGE SCOPE (re-scoped)**: the range's real price = the RESULT
HYDRATION (the load-by-id per matched record) — the optimization = the hydration
batching/the projection pushdown (a different task); the positioning descent = the
scaling insurance (O(log) vs O(N-comparisons) at N≥1M) — land it AFTER the NPE lead
is resolved (the design round; the pins in this file's history are the template).


## THE HYDRATION PROBE (2026-12-04, the re-scope round, stream A) — done-negative

The probe: the N5k numeric tree, the cold reopen, the range query (the full load):
**977 ms for 5000 records (195 µs/record)**; the warm reload (the cache hit): **27 ms
(5.4 µs/record)**. The delta = the per-record FILE I/O: the StoreAsClassObjects
layout = one file per object — the range hydration = the per-object file open +
parse + close, unbatchable by the walk-side reordering (the batching cannot
amortize the per-file I/O when each file = one record).

The within-fragment amortization already works: the first read per fragment parses
it whole into the cache; the subsequent reads from the same fragment = the cache
hits (the warm 27 ms = 5.4 µs/record).

**THE VERDICT: the batch hydration is NOT applicable to the per-object layout.**
The range query's real cost on the cold path = the per-object file I/O; on the warm
path = the walk + the cache (cheap). THE LEVER = FP-9 (the binary single-file
format). The projection pushdown = parked as the 2.3.0 candidate (the task's own
note). The stream A closes honestly — the probe answered, no invasive change.


## ПОТОК C — THE DESIGN ROUND (2026-12-04): DEFER to 2.3.0 recommended, the scaling note in EMBEDDING

**The positioning descent** (the implemented-and-reverted round's flow — the keyed
descent + the landing release + the forward-chain prewarm before the IO-free walk)
= semantically correct (the correctness pins ×4 green in the reverted round) but the
measured win at N=50k = the noise band (the wide 81→86, the narrow 1436→1403). The
descent's value = the SCALING INSURANCE: O(log) positioning vs O(N-key-comparisons)
matters at N ≥ 1M — the hypothesis untested on this box (the 50k ceiling).

**THE RECOMMENDATION: DEFER to 2.3.0.**
- The N=50k range = the noise band on the current tree (the measured).
- The N ≥ 1M scaling = the hypothesis, no user request yet.
- The firstLeaf walk = the KEY-COMPARISON pass — cheap (no hydration in it); the
  range's real price = the hydration (the stream A probe: the per-object file I/O).
- The descent implementation = the working template (the correctness pins, the
  latch/prewarm discipline proven) — the 2.3.0 land = the cherry-pick of the
  reverted commit + the NPE lead fix + the N≥1M benchmark.

**The scaling note in EMBEDDING**: the range reads walk from the first leaf (the
key comparisons = O(range-start offset) — negligible below ~100k keys; the
descent-based positioning = the 2.3.0 improvement when the index sizes reach the
million-key scale).

**THE STOP-POINT**: the defer = the recommendation; the maintainer's word overrides
(the implementation = the cherry-pick of the reverted round's btree commit + the
null-guard + the N≥1M gate).

## CLOSED (2026-12-04, the 39rescope round)

All three streams resolved: (B) the mixed-type seek NPE fixed by the null-guarded
key toString (the type-mismatched seek = the honest result, the pin green); (A) the
hydration probe DONE-NEGATIVE — the per-object layout is unbatchable, the hydration
price is intrinsic (the FP-9/2.3.0 territory); (C) the positioning descent DEFER to
2.3.0 recommended (the scaling insurance at N≥1M; the N50k noise band proven twice).
The R-46 rebuttal pin + the stab materialization requirement recorded in the history
for the future round.
