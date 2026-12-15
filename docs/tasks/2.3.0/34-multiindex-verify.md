---
title: "[2.3.0][MULTIIDX] The multi-index verification and documentation — the matrix 14/14 green (V11 = the two-index class live), the search-guide/model-guide/access-guide sections aligned"
labels: [2.3.0-train, search, docs, verification]
status: done (2026-12-12): THE LIVE VERIFICATION — XdStorageIndexVariantsMatrixTest 14/14: V11 = the class with TWO …)
---

> done (2026-12-12): THE LIVE VERIFICATION — XdStorageIndexVariantsMatrixTest 14/14: V11 = the class
> with TWO declared indexes (v11_by_name_idx by name + v11_by_tag_idx by tag) — both B+tree pairs
> created, both queried, both served in one run; V1–V10/V12 cover the single-index variants (the
> string/enum/UUID/multi-field/small-t/hash-id matrix). The docs aligned: SEARCH-GUIDE §2 (the
> repeatable annotation, the independent primary per query shape, the B+tree pair per index,
> indexName unique per class), MODEL-GUIDE the annotation table row (repeatable), AGENT-ACCESS-GUIDE
> the /query row (I = any declared index; several per class). The app-developer skill rule 4 =
> rewritten in the earlier sweep (84f6f7b3).


## References

- docs/tasks/2.3.0/23 IDXREPT — the repeatable annotation + the fossil fix (the landed base);
- XdStorageIndexVariantsMatrixTest — the 14 pins (V11 = the two-index class);
- docs/SEARCH-GUIDE.md §2 · docs/MODEL-GUIDE.md — the declaration and the query docs.
