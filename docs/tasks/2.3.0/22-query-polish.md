---
title: "[2.3.0][QPOLISH] The small search-API polish: the no-args SearchQuery answers 0 against its javadoc 'matches everything'; the explain prints the criterion as Object@hash"
labels: [2.3.0-train, engine, search, api, polish]
status: done (2026-12/09, main): (1) the no-args match-all LANDED — the empty-criterions query matches every record of the …)
---

> done (2026-12/09, main): (1) the no-args match-all LANDED — the empty-criterions query matches
> every record of the index (the javadoc contract; the empty-pairs path in
> evaluateCriterions/handleQuery matched nothing). (2) the explain criterion toString LANDED — the
> criterion classes render 'field OPERATOR value' via the shared humanName dictionary (the operator
> interface; the SearchManager delegates). Pins: QueryPolishPinsTest (the match-all, the readable
> render without Object@hash, the (null,null)-form regression guard). Gates: the suite x3 green
> 2184/0f/0e/12.


## Summary

Two small search-API items from the same application attempt:

1. **The no-args `new XdStorageSearchQuery()` answers 0 records.** The class
   javadoc says «A query with no criteria matches every record of the index»,
   the constructor says «matches everything»; `explain` even says the criteria
   are absent and the full index scan follows. The root:
   `evaluateCriterions` (XdStorageSearchManager) iterates the criterion pairs —
   and the pair list is empty, so nothing matches. The fix: the empty criteria
   list (and the null) = match-all per the documented contract (the code
   honors the javadoc, not the reverse).
2. **The `explain` prints the secondary criterion as
   `XdStorageCriterion@35636217`** — the criterion classes have no `toString`.
   Ask: the readable render (`field operator value` — the same vocabulary the
   EXPLAIN text already uses).

## Acceptance

- [ ] `new XdStorageSearchQuery()` over an indexed class = every record (the
      pin).
- [ ] `explain` renders the secondary criteria readably (the pin).
- [ ] The javadocs stay as the contract (no doc change needed).

Estimate: ~0.5 session.

## References

- XdStorageSearchManager `evaluateCriterions` (the empty-pairs path);
- XdStorageSearchQuery (the javadoc = the contract);
- docs/tasks/2.3.0/12 (A-2, the sibling search-surface item).
