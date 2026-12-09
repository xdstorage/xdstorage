---
title: "[2.3.0][QPOLISH] The small search-API polish: the no-args SearchQuery answers 0 against its javadoc 'matches everything'; the explain prints the criterion as Object@hash"
labels: [2.3.0-train, engine, search, api, polish]
status: partially done (2026-12/09, main): (2) the explain criterion toString LANDED
(XdStorageCriterion/XdStorageCriterionNot/XdStorageComplexCriterion render
'field OPERATOR value' — the shared humanName dictionary on the operator
interface; pinned). (1) the no-args match-all = THE FINDING, not shipped: the
match-all change broke 63 estate tests — the engine's internal flows rely on
the no-args query answering EMPTY (the count/load parity, the backup/upgrade
walks, the cache validation); the javadoc's match-all promise conflicts with
the load-bearing empty-answer, the resolution needs the owner's design word.
The demanded-shape pin is disabled with the finding reference.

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
