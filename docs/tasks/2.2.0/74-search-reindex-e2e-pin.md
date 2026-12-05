---
title: "[2.2.0][SRCHREINDEX] The search re-index end-to-end pin — an index annotation added to an existing class → the structure update → the finds serve the pre-existing records"
labels: [2.2.0-train, P2, testing, search]
status: open (filed 2026-12-05 by SRCHGUIDE 72: the guide's recipe cites the machinery pins only — this task lands the missing end-to-end pin)
---

## Summary

[docs/SEARCH-GUIDE.md](../../SEARCH-GUIDE.md) §8.2 ("An index added to an existing
class") documents the adopter flow: records saved under an un-annotated class → the
class gains `@XdStorageObjectSearchIndex` → reopen → the structure check detects the
drift → `executeStructureUpdate` runs the built-in `XdStorageSearchIndexStructureUpdater`
→ the index answers about the pre-existing records. **The machinery is pinned**
(`XdStorageSchemaEvolutionTest`, T-3a: the change detection, the updater ledger, the
dual-classloader two-version harness), but **the search-specific end-to-end cell is
not**: no test saves records without the index, adds the annotation, and asserts the
finds serve.

## The work

1. Port the T-3a dual-classloader harness to the search shape: entity v1 (no index) →
   save N records → close → entity v2 (the same FQCN + the search index annotation) →
   open → assert the drift is detected → `executeStructureUpdate` returns the search
   updater → the EQUALS/RANGE/IN finds serve all N pre-existing records → reopen →
   still served (the rebuild durability on the migrated index).
2. The negative control: a class whose annotation did NOT change → the update
   short-circuits (the T-3a ledger's existing cell covers it — reuse, don't duplicate).
3. Upgrade docs/SEARCH-GUIDE.md §8.2 from "filed as 74" to the landed citation.

## Acceptance criteria

- [ ] The end-to-end pin green (red-before provable: run it against the pre-update
      flow — the finds answer empty without `executeStructureUpdate`).
- [ ] The guide's §8.2 cites the landed pin; the sources table updated.
- [ ] Full suite green ×1.

Estimate: 0.5–1 session (the harness exists in T-3a; the search shape is a port).

## References

- [72-search-guide.md](72-search-guide.md) §8.2 (the recipe + the honest gap),
  the T-3a harness (`XdStorageSchemaEvolutionTest`),
  `XdStorageSearchIndexStructureUpdater` (the built-in updater).
