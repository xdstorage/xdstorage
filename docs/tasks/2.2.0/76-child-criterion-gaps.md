---
title: "[2.2.0][CHILDGAPS] The child-criterion semantics gaps — no enum/numeric normalization on the child path (silently empty in every form) and the unknown child field name validates silently: the normalize-vs-refuse decision"
labels: [2.2.0-train, P1, engine, search, bug]
status: open (filed 2026-12-05 by SRCHCHILD 75: the probe matrix pins today's shape — XdStorageChildSearchJoinMatrixTest.childEnumCriterionAnswersEmptyBothForms / .stringCriterionWithNumericValueNeverMatches / .unknownChildFieldNameTodaySilent; this task owns the decision and the fix)
---

## Summary

The child-search join (`XdStorageChildCriterion` + `IXdStorageChildCriterionOperator`)
evaluates the flattened child copies with **raw `instanceof String` checks on both
sides** (`IXdStorageChildCriterionOperator.CONTAINS`) — none of the primary-path
machinery applies. The probed gaps (live ≡ post-reopen, all pinned green as
today's shape):

| Gap | Today | The primary path's behavior (the contrast) |
|---|---|---|
| an **enum** child field | silently empty in BOTH forms (the constant is not a String; the name-string criterion value is, but the field value isn't) | EQUALS answers BOTH forms (the task-70 `compareValues` ladder) |
| a **numeric** child field (`Long`/`int`/…) | silently empty (the value is not a String) | numeric EQUALS/ranges serve; the cross-type coercion even matches numeric-looking strings |
| a **numeric-typed criterion value** on a String child field | silently empty (the value instanceof fails — no numeric pair) | the ladder's numeric pair coerces and matches |
| an **unknown `childFieldName`** | silently empty (the empty collection → false) | an unknown indexName / index field refuses loudly |

The operator set itself = ONE operator (`CONTAINS`, exact String equality — the name
is misleading); there is no RANGE/IN through children at all. The task-70 lesson
applies verbatim: the silent-empty middle is the trap class.

## The decision to make (the maintainer's call)

1. **Normalize the child evaluation** — mirror the primary path's ladder
   (`compareValues`: the same-type fast path → the numeric pair → the
   `String.valueOf` fallback) into the child criterion's per-field compare; the enum
   fields then answer both forms, the numeric fields answer numerically, the
   numeric-typed criteria coerce. The unknown-name gap separately: validate at the
   query construction (the loud refusal, mirroring the unknown-indexName behavior).
2. **Refuse loudly** — keep String-exact CONTAINS but refuse the typed mismatches
   (the enum/numeric child fields refuse at the query construction, like the primary
   path's MIXEDKEY loudness); validate the unknown name loudly.
3. **Document as-is** — SEARCH-GUIDE §5 already documents today's exact shape (and
   the runner pins it); this option re-labels the task wontfix with the traps
   documented.

Whichever fork: the operator NAMING (`CONTAINS` = exact equality) deserves a
deprecation/alias pass in the same round (an API-clarification, not a behavior
change).

## Acceptance criteria

- [ ] The decision recorded here.
- [ ] The chosen behavior implemented (or the wontfix re-label) with the pins
      flipped/kept in the same commit (the matrix's today's-shape pins name this task).
- [ ] SEARCH-GUIDE §5 (the enum semantics) and §4 (the matrix rows) synced.
- [ ] Full suite green ×1 (the release bar ×3 = the train-final pass).

Estimate: 0.5–1 session.

## References

- [75-child-search-guide.md](75-child-search-guide.md) (the discovery + the probe
  matrix), [70-searchfixes.md](70-searchfixes.md) (the primary-path normalization
  precedent), [73-search-enum-bounds.md](73-search-enum-bounds.md) (the same fork
  class on the primary path), `IXdStorageChildCriterionOperator` (the raw
  instanceof-String evaluation).
