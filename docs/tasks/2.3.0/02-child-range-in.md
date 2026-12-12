---
title: "[2.3.0][CHILDRANGE] The range/IN operators through the child join — the child criterion today has ONE operator (EQUALS, the deprecated CONTAINS alias); GT/GTE/LT/LTE/BETWEEN/IN reach-throughs are not expressible"
labels: [2.3.0-train, engine, search, feature]
status: done (2026-12-12, feature/search-range-api ab72c77e): the operator
expansion LANDED — IN + GT/GTE/LT/LTE/BETWEEN through the child join as the
per-record filters over the flattened copies (the scan-shaped semantics, labeled
honestly by explain(): «child filter over the flattened copies — the scan, not a
walk»); the contracts mirror the primary range family exactly: the null copies
never pass, a null bound and a foreign-type pair fail loudly, both BETWEEN ends
inclusive, IN = the ladder membership (the Collection/array demand); the enum
pair orders BY NAME (the copies' stored shape — the TME9 law; byOrdinal = the
primary-path feature); the EQUALS ladder untouched; the undeclared-field gate
(76) serves the new operators unchanged; the child criterion gained the human
toString (the QPOLISH no-@hash contract). TDD: the compile-red
(XdStorageChildRangeTest, 7 cells) → the green 7/7; the runner
childRangeThroughJoinServes + the [guide: child-range] blocks verbatim;
SEARCH-GUIDE §5.2 + §4's child row synced. Gates: the neighbors 52/0/0, the full
suite on the branch (the closure run).
---

## Summary

The child-search join evaluates ONE operator — `IXdStorageChildCriterionOperator.EQUALS`
(exact equality through the engine's normalization ladder; the old `CONTAINS` name is
the deprecated alias). The primary path serves the whole range family (GT/GTE/LT/LTE/
BETWEEN as the bounded tree walks, IN as the membership filter), but the child path has
no range/IN reach-through at all: "the tasks with points > 50" or "the tasks whose
status is in (OPEN, IN_PROGRESS)" cannot be expressed through the join — the caller
must filter in memory after the primary-path answer.

## The design space (the 2.3.0 round's input)

- The child copies live INSIDE the parent's index record (the flattened-copy model,
  SEARCH-GUIDE §5) — there is no child-side tree to walk, so a child GT/GTE/BETWEEN
  evaluates as the per-record filter over the copies (the scan-shaped semantics; the
  seek/walk acceleration of the primary path does not apply). `explain()` must label
  the plan honestly (the scan, not a walk).
- IN = the per-record membership over the copies through the SAME ladder — the cheap
  cell; RANGE = the same per-record filter with the comparison operators — the shared
  compare contract exists (`compareForRange` on the primary operator interface).
- The declaration side: nothing new — the copies already carry every indexed child
  field (the 76 builder gate widened to enums).
- The loudness: the undeclared field/class gates (76) already refuse at the query
  entries; the new operators ride the same gate.

## Acceptance criteria

- [ ] The operator set decision (IN only / IN + the range family), the semantics table
      (the null copies never pass — the range-operator contract mirrored).
- [ ] The implementation with the red-before pins in the matrix (the today's loud
      refusal cells become the served cells) + the coverage-matrix child rows.
- [ ] SEARCH-GUIDE §5 + §4's child row synced; the runner examples verbatim.

Estimate: 1–2 sessions.

## References

- [../2.2.0/76-child-criterion-gaps.md](../2.2.0/76-child-criterion-gaps.md) (the
  EQUALS ladder + the loud validation — the base this expands), the primary operator
  interface (`IXdStorageCriterionOperator` — the range family + `compareForRange`).
