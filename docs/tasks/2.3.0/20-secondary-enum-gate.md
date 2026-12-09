---
title: "[2.3.0][SECINDEX] The enum/List secondary fields of a class's own index silently don't index — and IS_NULL/IS_NOT_NULL invert on the unindexed secondaries"
labels: [2.3.0-train, P0, engine, search, bug]
status: done (2026-12-10, the gate fix + the pins landed in 2b5f5536; filed 2026-12-10 from the independent application attempt on the 2.2.1
artifact — the reviewer's repro with the four records per class, the numbers
below; VERIFIED LIVE ON MAIN: the gate at XdStorageClassIndexBuilder and the
isSimpleType predicate carry no isEnum)
---

## Summary

A class whose own `@XdStorageObjectSearchIndex` declares `{kind, state}` with
`state` an ENUM silently does not index the second field: on four records (two
DONE, two OPEN) — `EQUALS(DONE)` answers 0 (2 in the records), `IN [DONE, OPEN]`
answers 0 (4), `IS_NULL` answers 4 (0 in the records!), `IS_NOT_NULL` answers 0
(4). No warning; `explain` shows a plain INDEX_SEEK. The control: the same class
with `state` as String answers correctly (2 and 4); the enum as the FIRST,
primary field works correctly (2).

## The root (verified on main)

`XdStorageClassIndexBuilder.buildIndexes` (the field loop): the field accessor is
added only when `XdStorageObjectUtils.isSimpleType(cl, null)` — and that
predicate (XdStorageObjectUtils, `isSimpleType`) has **no isEnum** (the
primitives, the Numbers, Boolean, Character, String, UUID, the java.time set —
no enum). `List<String>` as the second field drops the same way (the Collection
gate also absent).

The docs contract is violated: GUIDE (the field-types table and the index
section) names the enum a simple type indexable both as the primary and the
secondary field.

CHILDGAPS (2.2.0/76) already fixed THE CHILD-CLASS path (the join side adds
`|| fieldClass.isEnum()`) — the OWN-FIELD gate was left.

**The inversion bonus**: with the field absent from the index tree, IS_NULL
semantically resolves as "not in the index" → ALL records answer null-positive
(4), IS_NOT_NULL answers nothing (0) — the inverted pair on the unindexed
secondary. Self-consistent but silently wrong.

## The fix

- `XdStorageObjectUtils.isSimpleType`: add `cl.isEnum()` (mirroring the CHILDGAPS
  76 child-side fix — the same predicate family);
- audit the gate for the Collection-of-simple case (`List<String>` per the docs);
- the pins: the {String kind, enum state} class ×4 records — EQUALS/IN/IS_NULL/
  IS_NOT_NULL per the operator table; the enum-as-primary control; the
  List<String>-secondary control;
- the `explain` contract: the unindexed secondary field must say so (the
  degradation note) instead of the plain INDEX_SEEK — the silent wrong answers
  are the F-B family, amplified.

## Acceptance

- [ ] The repro pins green (the four operators on the enum secondary).
- [ ] The IS_NULL/IS_NOT_NULL inversion gone (the indexed semantics).
- [ ] The String control stays green; the enum-primary control stays green.
- [ ] The explain names the unindexed/degraded secondary fields.

Estimate: 0.5–1 session (the gate + the pins).

## References

- GUIDE (the field-types table — the enum = the indexable simple type);
- docs/tasks/2.2.0/76 (CHILDGAPS — the child-side isEnum fix, the precedent);
- docs/tasks/2.3.0/10 (F-B — the silent-empty family);
- docs/tasks/2.3.0/12 (A-2 — the undeclared-index loudness, the sibling).
