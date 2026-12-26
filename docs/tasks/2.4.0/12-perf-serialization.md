---
title: "[2.4.0][PERF] Serialization/cloning hot-path optimization — the three flame-verified targets, TDD discipline"
labels: [2.4.0-train, performance, tdd]
status: IN PROGRESS (2026-12-26) — O-1 LANDED (the map swap; the JFR delta 13.7% -> 9.39% = the -31% relative, PARTIAL: the remainder = the OTHER IdentityHashMap sites — the cascade engine, XdAgentJson). The Step 0 = 3/3 GREEN (the P-b root = the StoreAsClassObjects + the quick-model combination; the working shape = SingleObject + the private fields + the accessors). O-2 SHARPENED: the JFR stack extraction (the BEFORE artifact) shows the StringBuilder growth feeds = the CLONING WALKS (cloneObject/clonePojo/internalUnwrapAndCloneAsReference = 500+ samples — the implicit concats inside: the id generation, the conversions) + the YAML writers (writeObjectData/writeComplexItemInline ~250) — the pre-sizing = NOT the one-liner: the targeted surgery per the walk's concat sites, the next session's focused work. O-3 = open. The instruments: the pins (3/3), the JFR before/after artifacts (/tmp/perf-swarm.jfr, /tmp/perf-after.jfr), the swarm script.
---

## The evidence (the JFR, the swarm N=16, the co-tenancy baseline)

~85% of the swarm CPU = the YAML write path + the cloning. The three flame-
verified targets, the biggest first:

1. **~21% — the StringBuilder growth in the YAML writer**
   (`ensureCapacityInternal` + `inflateIfNeededFor` + `putCharSB`): the
   emitter/objects-writer build the output by the default-capacity appends —
   every record pays the array-copy ladder.
2. **13.7% — `IdentityHashMap.clear()`** — the PoJoCloner's per-clone visited
   map: constructed and cleared per clone call; the swarm clones a lot (the
   F1/F4 era defensive copies).
3. **~8% — the uncached reflection** (`AccessibleObject.verifyAccess` +
   `simpleTypeToString`): the getter/setter lookups re-verify access per call.

Plus the context: the locks = EMPTY (the single-writer = no monitor
contention) — the whole win = the pure CPU; the p95 RMW = 1.8s at N=16 (the
co-tenancy baseline) = the tail these targets shave.

## THE TDD PROTOCOL (binding — the honest order)

**Step 0 — the behavioral pins BEFORE any optimization** (the red-proof that
the safety net exists; each optimization must keep them green):

- [ ] P-a: the clone-fidelity pin — the cloned record equals the source
      field-by-field (including the nested collections and the cycles: the
      two parents referencing one child resolve to one cloned child, not two).
- [ ] P-b: the YAML round-trip pin — the write → the read returns the same
      field values for the nested/map/collection shapes (the existing YAML
      tests cover most; the gap = write the missing shapes FIRST).
- [ ] P-c: the concurrent-clone pin — two threads cloning the same source
      graph simultaneously produce two independent correct copies (the pooled
      visited-map must not bleed the identity across the threads).

**Step 1 — the perf baseline recorded** (the honest before-numbers, the same
instruments as the profiling pass):

- [ ] B-a: the JMH micro-benchmarks for the three targets (the cloner on the
      representative graph, the emitter on the representative record, the
      accessor cache lookup) — the numbers into BENCHMARKS-HISTORY.
- [ ] B-b: the swarm JFR re-run artifact (the post-Qwen clean baseline — the
      co-tenancy note applies: the first clean numbers = the reference).

**Step 2 — the optimizations, one per change-set, each = the pin-green + the
JMH delta in the same commit:**

- [ ] O-1: the visited-map pool/reuse in XdStoragePojoCloner (the thread-local
      or the per-call reuse; P-c guards the bleed). The expected: the ~13%
      swarm-CPU band.
- [ ] O-2: the StringBuilder pre-sizing in the YAML emitter/writers (the
      estimate from the record's field count/the prior size). The expected:
      the ~20% band.
- [ ] O-3: the accessor cache (the Method handles or the cached
      AccessibleObject set per class) for the serialization path. The
      expected: the ~8% band.

**Step 3 — the acceptance:**

- [ ] All the Step-0 pins green, the whole estate green (the main + the
      tools), the strict javadoc clean.
- [ ] The JMH deltas recorded per target (the before/after in
      BENCHMARKS-HISTORY); the honest rule: a target with NO measured win =
      reverted, not kept for the aesthetics.
- [ ] The swarm re-run (the post-Qwen clean box): the RMW p95 delta recorded
      (the 1.8s co-tenancy baseline vs the clean box — the two variables
      (the co-tenancy AND the fix) = separated by the B-a micro-numbers, not
      conflated).
- [ ] The W1-era behavior untouched: the FTS find's stale-stem post-verify
      stays green; the copyRecord's id-preserving contract stays green.

## THE DEEP-STACK DISCOVERY (2026-12-27, the 20-frame extraction)

The IdentityHashMap.clear band (~10%) = **OUR OWN XdStorageCloningContext.clear()**
(line 86, the reverted O-1's retained-capacity clear) — NOT "the other sites"
(the cascade/XdAgentJson guess = WRONG, corrected). The mechanics: the map =
per-THREAD = the pooled sidecar threads keep their GROWN capacities from the
heavy walks — EVERY root call pays the O(capacity) clear on the giant map.

The fix = the SIZE-AWARE reset: the small maps (< ~256 entries) = the cheap
in-place clear; the big = the FRESH map swap (the capacity released). The
CAUTION: the plain swap = the reverted O-1 (the CI FK-churn flake correlation
— the innocent-accelerant hypothesis: the faster clear = the timing shift =
the pre-existing F4 race EXPOSED, not caused). The size-aware variant = the
different timing shape — try it WITH the FK-churn stress as the gate (the
x3 runs + the CI), the revert on the flake per the O-1 precedent.

## The honest boundaries

- The expected bands (13%/20%/8%) = from ONE JFR profile on a co-tenancy box —
  the numbers = the hypotheses until B-a measures them. No target is sacred.
- The YAML format does not change (the byte-compatible output — the bases on
  disk stay readable).
- The PoJoCloner's contracts (the memory: the parent-link/deferred-id
  reverted era) = pinned by P-a before the pool touches it.
