---
title: "[2.2.0][CHILDGAPS] The child-criterion semantics gaps — no enum/numeric normalization on the child path (silently empty in every form) and the unknown child field name validates silently: the normalize-vs-refuse decision"
labels: [2.2.0-train, P1, engine, search, bug]
status: done (fixed 2026-12-05, feature/2.2.0-srchfix2: the decision = fork 1 (normalize) + the loud validation; the ladder EQUALS landed (CONTAINS = the deprecated alias), the enum child-join attach widened, the triple gate at the query entries; the pins flipped red→green)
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

## The resolution (2026-12-05, feature/2.2.0-srchfix2)

The decision = **fork 1 (normalize)** + the loud validation, per the maintainer's
round order. Three engine moves, one commit:

1. **The ladder EQUALS** — `IXdStorageChildCriterionOperator.EQUALS`: exact equality
   through the shared normalization ladder (`compareValues` on the same interface —
   the natural compare → the numeric pair → the `String.valueOf` fallback; the same
   contract as the task-70 key ladder and the node-level `compareMixedKeys`). The
   `CONTAINS` name survives as `@Deprecated CONTAINS = EQUALS` (the behavior is
   unchanged; the name never meant containment).
2. **The enum child-join attach widened** (the SECOND layer the fix exposed): the
   builder's `isSimpleType` gate has no enums, so the child-join attach silently
   dropped every enum child field — the flattened copy never carried `status` at
   all, and the enum cell was unreachable at BOTH layers. The attach gate now takes
   `isSimpleType(...) || fieldClass.isEnum()` (scoped to the child attach; the
   global predicate keeps its storage-shape contract).
3. **The triple loud gate** — `XdStorageSearchManager.validateChildCriterions` at
   the three query entries (`search` / `count` / `explain`): an undeclared
   childFieldName, an undeclared child class and an undeclared child criterion
   field each refuse loudly BEFORE any tree access, naming the offending part and
   the declaration annotation to fix — the mirror of the unknown-indexName refusal.
   The silent empty is unreachable.

The operator EXPANSION (RANGE/IN through children) = scoped out →
[2.3.0/02-child-range-in.md](../2.3.0/02-child-range-in.md).

## Acceptance criteria

- [x] The decision recorded here.
- [x] The chosen behavior implemented (or the wontfix re-label) with the pins
      flipped/kept in the same commit (the matrix's today's-shape pins name this task).
      WAS: the today-shape pins green on the pre-fix tree (the suite ×3 on
      fbabee2+4c26e10) — `childEnumCriterionAnswersEmptyBothForms` (both forms 0),
      `stringCriterionWithNumericValueNeverMatches` (0), `unknownChildFieldNameTodaySilent`
      (0), the runner's `childJoinIsStringExactOnBothSides`. BECAME:
      `childEnumCriterionAnswersBothForms` (2/2/1/1 through the constant and the name
      forms), `numericChildFieldAnswersAndCoerces` (the Long criterion on points = 1;
      the 250L on the numeric-looking "250" title = 1; the word copies still miss),
      `unknownChildFieldNameRefusesLoudly` (the three assertThrows), the runner's
      `childJoinTypesNormalize` (the enum both forms + the numeric cell), and the
      operator's own unit pin `XdStorageChildCriterionTest.testContainsMissingOrNonStringValues`
      (the "non-String values give false" cell flipped to the numeric-coercion
      contract — caught by the first ×3 run as the deterministic 1f, flipped
      consciously). The intermediate red: the flipped enum pin errored through the
      new gate BEFORE the builder widening (the gate proved itself against the
      un-widened attach).
- [x] SEARCH-GUIDE §5 (the enum semantics) and §4 (the matrix rows) synced (§5.2
      rewritten to the landed ladder contract + the deprecated alias note; §4's child
      row + the pins table).
- [x] Full suite green ×1 (the release bar ×3 = the train-final pass).

Estimate: 0.5–1 session.

## References

- [75-child-search-guide.md](75-child-search-guide.md) (the discovery + the probe
  matrix), [70-searchfixes.md](70-searchfixes.md) (the primary-path normalization
  precedent), [73-search-enum-bounds.md](73-search-enum-bounds.md) (the same fork
  class on the primary path), `IXdStorageChildCriterionOperator` (the raw
  instanceof-String evaluation).
