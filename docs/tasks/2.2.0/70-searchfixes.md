---
title: "[2.2.0][SEARCHFIX] The task-manager prototype's BUG-1..4 — the verification matrix on current main + the fixes (the enum criterion, the count/find parity, the SingleObject contract)"
labels: [2.2.0-train, P1, engine, search, bug]
status: done (2026-12-06: THE MATRIX LANDED — BUG-1 = FIXED on main (a5a5b06-era null-guard; the template-semantics pin added); BUG-2 = TEST-SIDE (the parity HOLDS on the mixed tree: count = find = brute on all 8 values, the mixed-parity repro green; the prototype's claim was self-contradiction — «Expected 3, got 5» «when all 5 = the same status» = 5 IS correct); BUG-3 = LIVE but INVERTED (the phase-0 probe: the enum-object criterion WORKS — served 2/2; the .name()-STRING shape misses — served 0; the filing's mechanism («stored as the constant name») = inaccurate — the write side stores the RAW field value = the live enum; the root = XdStorageSearchIndexKey.compareTo = the RAW compareTo without the mixed ladder — the CCE on the form mismatch → the empty find) → **FIXED: the compareValues mixed ladder (the same-type fast path → the numeric pair → the String.valueOf fallback) mirrored from the node-level compareMixedKeys into the key's compareTo**; both shapes serve 2/2 post-fix; the RANGE-by-enum semantics documented (the name-alphabetical via the string fallback, NOT the ordinal); BUG-4 = FIXED/WORKS (the SingleObject probe: the find serves exactly the matching record 1/4; the durable reopen + the update/delete contract pinned in 71) — **the phase-3 refusal NOT needed: the machinery works for SingleObject**; the empty-tree find = the empty result pinned (not a full scan); the suite ×3 = 1926/0f/0e/7s)
---

## Summary

The other clone's task-manager prototype hit four search-engine issues. This task owns
the verification (the phase-0 repro matrix: LIVE / FIXED / TEST-SIDE per claim) and the
fixes for the LIVE ones — the red-before pins first, the fixes symmetric with the write
side, the suite ×3 per fix.

## The verdict matrix

| # | claim | verdict | evidence |
|---|---|---|---|
| BUG-1 | NPE in the seek-template toString | FIXED on main | the null-guarded `String.valueOf(objectId)` at XdStorageSearchIndexKey:153; the template-semantics pin added this round |
| BUG-2 | count(EQUALS) returns everything on mixed content | pending the phase-0 repro | |
| BUG-3 | the enum criterion never matches (.name() vs toString) | pending the phase-0 repro | expected LIVE |
| BUG-4 | SingleObject + search = the empty tree, the fetch ignores the criteria | pending the phase-3 design read | the contract decision pending |

## Scope

1. The phase-0 verification (the repro matrix).
2. BUG-3: the enum criterion normalization symmetric with the writer.
3. BUG-2: the count/find parity IF live.
4. BUG-4: the SingleObject contract (the full support or the loud refusal).

## References

- Task 71 (the coverage matrix this round builds).
- The 39 design note (the seek-template = the traversal bound, NOT a match).
