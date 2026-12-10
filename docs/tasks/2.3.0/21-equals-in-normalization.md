---
title: "[2.3.0][EQIN] EQUALS on a secondary field doesn't normalize the enum constant while IN does — the documented 'the same normalization' holds only for IN"
labels: [2.3.0-train, P1, engine, search, bug]
status: done (2026-12-10, the fix landed in c43c8f37 EQIN: the secondary-field
EQUALS normalizes the enum constants through the shared ladder — the bare-equals
asymmetry removed; the pin EQINNormalizationPinTest: the enum-constant criterion
on the String secondary 0 -> the correct matches; filed 2026-12-10 from the
independent application attempt on the 2.2.1 artifact)
---

## Summary

On a secondary (non-primary) index field of type String, `EQUALS` with an ENUM
CONSTANT as the criterion answers 0 (2 records carry the string), while `IN
[constant, constant]` answers all 4. The root:
`IXdStorageCriterionOperator.EQUALS` compares the bare `equals`, while `IN`
routes through the `compareValues` normalizing ladder (the TME9-grade
string/enum reconciliation) — and the IN branch's own javadoc says «the same
normalization as the EQUALS seek», which is true for the primary seek and FALSE
for the secondary-field EQUALS.

## The fix

- The secondary-field EQUALS gets the same value normalization as the IN
  branch (the ladder: the enum ↔ the name string, the numeric coercion);
- the primary-field EQUALS (the tree seek) keeps its path but is audited for
  the same asymmetry (the primary seek normalizes per TME9 — verify);
- the pins: the String-secondary field, the EQUALS with the enum constant =
  the same answer as IN with the constants; the IN control.

## Acceptance

- [ ] The pin: EQUALS(enum constant) on the String secondary == IN's answer.
- [ ] The primary seek audited and pinned (or the asymmetry filed as the
      sibling).
- [ ] The suite ×3.

Estimate: ~0.5 session.

## References

- IXdStorageCriterionOperator (the EQUALS bare-equals vs the IN ladder);
- the IN branch javadoc «the same normalization as the EQUALS seek» — the
  documented claim this task enforces;
- docs/tasks/2.3.0/07 (TME9) — the ladder's origin;
- docs/tasks/2.3.0/20 — the sibling (the secondary enum indexing gate).
