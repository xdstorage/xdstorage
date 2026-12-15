---
title: "[2.3.0][IDXREPT] @XdStorageObjectSearchIndex is not repeatable — the second search index of one class cannot be declared, against the builder's repeatable contract"
labels: [2.3.0-train, engine, search, api, bug]
status: done (2026-12/10, same day): the fix = @Repeatable + the container XdStorageObjectSearchIndexes AND the second half …)
---

> done (2026-12/10, same day): the fix = @Repeatable + the container XdStorageObjectSearchIndexes
> AND the second half of the finding — the builder's isAnnotationPresent GUARD was the singular-form
> fossil (false for a repeated-only class: the direct presence is the container, getAnnotation per
> type returns null) — the class silently lost every search index even with the meta-annotation in
> place; the guard dropped (the getAnnotationsByType loop alone is the truth). The matrix V11 = the
> live two-index fixture (both indexes serve, the reopen keeps both trees) + the flipped
> meta-annotation pin; SEARCH-GUIDE names the repeated form. Gates: the matrix 14/14, the full suite
> green ×3. provenance: the owner's verify-the-annotation-combinations round (2026-12/10); the
> finding surfaced as a compile error at the declaration site, then the builder-side contract check


## Summary

The index-variants matrix (XdStorageIndexVariantsMatrixTest, 14 tests green
after the V11 fixture joins) verified the annotation combinations live —
single/multi-field, enum primary and
secondary, List secondary, numeric and java.time and UUID primaries, the small
page t=8, the child join, the Hash/BTree id-index types, the explain plans.
One combination is broken:

**Two search indexes on one class cannot be declared.** The declaration

```java
@XdStorageObjectSearchIndex(indexName = "by_name", indexFieldNames = {"name"})
@XdStorageObjectSearchIndex(indexName = "by_tag", indexFieldNames = {"tag"})
class Doc { ... }
```

is a **compile error**: `XdStorageObjectSearchIndex is not a repeatable
annotation interface`. The engine side is READY for the repeated form —
`XdStorageClassIndexBuilder.buildIndexes` iterates
`cl.getAnnotationsByType(XdStorageObjectSearchIndex.class)` (a loop over the
repeated instances) and its javadoc says «{@code @XdStorageObjectSearchIndex}
(repeatable)» — but the annotation itself lacks
`@Repeatable(XdStorageObjectSearchIndexes.class)` and the container annotation
does not exist. The contract half (the builder) and the declaration half (the
meta-annotation) disagree; the declaration half wins by javac's verdict.

The workhorse today = ONE composite index (the multi-field indexFieldNames)
which serves the primary seek + the secondary post-filters; a genuinely
independent second index (a different primary key per query shape) is not
expressible.

## The compound audit record (what else the matrix checked)

Everything else either works or is already disclosed/filed — no new fix items:

- **Works (13 green pins)**: the single String primary (EQUALS/IN); the
  two-field composite (the primary seek + the secondary EQUALS/IS_NULL/
  IS_NOT_NULL post-filters); the enum secondary (the string and the constant —
  SECINDEX 20 + EQIN 21); the enum primary EQUALS (the string and the constant
  — TME9 07); the List secondary EQUALS-the-element; the numeric primary (GT/
  GTE/LT/BETWEEN + IN + ORDER BY/LIMIT/OFFSET + the DESC tail); java.time
  (the Instant primary EQUALS/IN; the LocalDate/LocalDateTime/Duration
  secondary EQUALS — all four declared in indexFieldNames); UUID EQUALS; the
  small page t=8 on 300 records (the splits, the point lookups, the full
  walk); the child join (childrenIndexes); the explain Hash-vs-BTree plans
  (the Hash range degrades to SCAN with the warning; the BTree walks ordered).
- **Disclosed (pinned green, no fix)**: a secondary criterion on a field NOT
  in indexFieldNames reads nulls and answers 0 — the SECINDEX 20 explain
  WARNING names it («its filter reads nulls and answers empty ... declare the
  field in the index's indexFieldNames»); the matrix V7b pins both the 0
  answer and the WARNING text. A possible future enhancement (the entity-
  backed post-filter for the undeclared fields) is a design decision, not a
  defect — the current behavior is loud in explain and documented.
- **Filed elsewhere**: the enum-primary RANGE family (GT/BETWEEN) refuses
  loudly — ONE TREE TWO ORDERS (TME9 07); the explicit-order range API =
  [01-enum-range-api](01-enum-range-api.md). The matrix pins the refusal.

## Acceptance

- [x] `@Repeatable(XdStorageObjectSearchIndexes.class)` on the annotation +
      the container `XdStorageObjectSearchIndexes` (the release=8-compatible
      plain form).
- [x] The live two-index fixture in the matrix: both indexes of one class
      serve their own primary EQUALS; the reopen keeps both trees.
- [x] The V11 pin in XdStorageIndexVariantsMatrixTest flips to
      `assertTrue(isAnnotationPresent(Repeatable.class))`.
- [x] The builder javadoc's «(repeatable)» becomes true; the SEARCH-GUIDE
      names the repeated form.
- [x] THE SECOND HALF found during the fix: the builder's
      `isAnnotationPresent` guard (the singular-form fossil) silently
      discarded a repeated-only class — dropped; the reflection probe pinned
      the semantics (`isAnnotationPresent` = false, `getAnnotationsByType`
      = 2 on the repeated-only class).

Estimate: ~0.5 session.

## References

- `src/main/java/io/github/xdstorage/annotations/XdStorageObjectSearchIndex.java`
  (no @Repeatable); `XdStorageClassIndexBuilder.buildIndexes` (the
  getAnnotationsByType loop = the ready engine side);
- `src/main/test/io/github/xdstorage/search/XdStorageIndexVariantsMatrixTest.java`
  (the V11 pin + the whole 13-test matrix).
