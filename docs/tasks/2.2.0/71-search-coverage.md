---
title: "[2.2.0][SEARCHCOV] The search-engine coverage matrix — types × criteria × policies × lifecycle × MVCC × compat × properties"
labels: [2.2.0-train, P1, testing, search]
status: done (2026-12-06: the matrix classes LANDED — the coverage classes ×6: the types×criteria matrix (the EQUALS/RANGE/IN/shaping/null cells, count == find == brute per cell), the mixed-tree tree-order RANGE semantics pinned (the string-order documented, 8-after-200), the policies×lifecycle (ClassObjects update-without-ghosts; SingleObject durable find + update/delete; the torn pair → the 62 rebuild serves in the same session; the rollback without the dirt; the empty-tree find = empty), MVCC + compat (the CANYAML reopen, the unicode/em-dash keys), the jqwik properties ×2 (the per-value parity + the total, the seed-model). **THE MVCC LEAD: DOCUMENTED PER THE MAINTAINER'S DECISION (2026-12-06, «пока только документируем»)** — the EMBEDDING § Transactions bullet + the AGENTS-GUIDE §5 note state the READ COMMITTED posture of the search fetches (the staged record of tx B visible/counted in tx C's find — the observed 2, the spec-expected 1); the strictly-committed accounting = the consumer's post-filter/fresh-read guidance. The snapshot-strict fetch = the recorded option if a consumer needs it (NOT planned); the pin stays @Disabled with the lead marker; the suite ×3 = 1941/0f/0e/8s)
---

## Summary

The search engine's coverage matrix: the types × the criteria × the storage policies ×
the lifecycle × the MVCC visibility × the compatibility × the properties. Every cell:
count == find.size == the brute-force filter.

## The matrix (the classes land here)

1. TYPES × CRITERIA: String/long/int/double/boolean/enum/null × EQUALS/RANGE (the open,
   the included/excluded)/IN/ORDER BY/offset/limit/LIMIT 0 — each cell: count ==
   find.size == brute-force.
2. MIXED content: one tree receives different types — the numeric-coercion ladder +
   the string fallback + the seek templates: pinned semantics.
3. POLICIES: StoreAsClassObjects / StoreWithParentObject / StoreAsSingleObject × (the
   index before/after the saves/the structure-update re-index) — populate, find, count,
   update/delete without ghosts; the SingleObject = the 70-phase-3 contract.
4. LIFECYCLE: the index on the empty class → the first record indexed; the index added
   later (the re-index); the reopen durability; the torn pair → the 62 rebuild serves;
   the journal replay; the rollback without the dirt.
5. MVCC: the invisible records skipped and NOT counted.
6. COMPAT: the CANYAML space-indent files read and searched; the PORTREL tails; the
   unicode keys (the cyrillic + the em-dash); the ASCII fast-path form.
7. PROPERTIES (jqwik, the PROPTEST seed-model): the random entity sets × the random
   criteria → count == brute-force for EVERY value; the RANGE semantics vs brute-force;
   the paging slices == the list slices.
