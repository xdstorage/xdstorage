---
title: "[2.2.0][SRCHREINDEX] The search re-index end-to-end pin — an index annotation added to an existing class → the structure update → the finds serve the pre-existing records"
labels: [2.2.0-train, P2, testing, search]
status: done (fixed 2026-12-06, feature/2.2.0-srchfix2: the e2e pin landed — and exposed a FOUR-layer defect chain in the re-index machinery, all fixed in the round; the FIFTH layer (the dual-classloader reopen durability) filed as 2.3.0/03 with the @Disabled pin)
---

## Summary

[docs/SEARCH-GUIDE.md](../../SEARCH-GUIDE.md) §9.2 ("An index added to an existing
class") documents the adopter flow: records saved under an un-annotated class → the
class gains `@XdStorageObjectSearchIndex` → reopen → the structure check detects the
drift → `executeStructureUpdate` runs the built-in `XdStorageSearchIndexStructureUpdater`
→ the index answers about the pre-existing records. **The machinery is pinned**
(`XdStorageSchemaEvolutionTest`, T-3a: the change detection, the updater ledger, the
dual-classloader two-version harness), but **the search-specific end-to-end cell is
not**: no test saves records without the index, adds the annotation, and asserts the
finds serve.

## The resolution (2026-12-06, feature/2.2.0-srchfix2)

The pin exposed a FIVE-layer defect chain — the guide's §9.2 recipe did not work
end-to-end in any layer until this round:

1. **The ADDED-index drift registered no updater** — `generateAndRegisterSearchIndexUpdaters`
   iterated only the OLD structure's index map, so a class that GAINED an annotation
   (the map entry absent from the old map) registered nothing; the drift consumed
   itself (the structure record committed with the new shape) and the index stayed
   empty forever. FIXED: the added-index branch (the new map's entries absent from
   the old map register their updaters like the changed ones; the REMOVED indexes =
   the deliberate residual — the index-drop design, not a structure-update side
   effect).
2. **The update-first re-index primitive threw for never-indexed records** —
   `searchIndexResource.update` refuses a record with no search-index key ("does not
   exists in index keys"); the ADDED index has no keys at all. FIXED: the primitive =
   INSERT then UPDATE — the insert creates the trees lazily and lands the record (the
   idempotent write-back check no-ops the already-indexed ones), the update overwrites
   the CHANGED-index records with the new shape.
3. **The walk hands the UNMODIFIABLE lazy wrapper** — the search manager resolves the
   class metadata from the object's RUNTIME class; the generated wrapper class
   (`ReindexEntity_…UnmodifiableWrapper`) carries no index annotations → getClassInfo
   answered an EMPTY index map → both search calls silently no-oped while the updater
   reported SUCCESS. FIXED: the watcher unwraps to the entity
   (`getWrappedObjectOrSameObject` handles the unmodifiable wrappers).
4. **The search-tree writes staged into the migration's autonomous transaction did
   not survive its commit** — the live index served from the canonical cache while
   the disk had no tree files (the reopen lost everything). FIXED (the carrier
   change): the whole re-index (the walk, the tree creation, the record writes) runs
   in the updater's OWN internal transaction begun through the transactions manager
   and committed explicitly — the same carrier as the 62 torn-tree rebuild ("the
   caller's tx may roll back; the rebuild survives it"). The autonomous-tx write-loss
   mechanism itself stays unexplained — superseded for this flow by the internal-tx
   carrier; if a future round stages OTHER writes into the migration transaction, the
   mechanism deserves its own investigation.
5. **The dual-classloader reopen durability** — the re-built tree files persist, but
   the reopen's tree LOOKUP misses: `XdStorageBTreeId` keys the id-index by the CLASS
   OBJECT (the loader-scoped identity) and the persisted keys round-trip through the
   YAML into a different classloader's Class. FILED (not fixed here): the BUG-B
   family — [2.3.0/03-btreeid-string-identity.md](../2.3.0/03-btreeid-string-identity.md)
   with the complete repro and the @Disabled pin
   (`XdStorageSearchReindexEndToEndTest.reopenServesTheRebuiltIndex`).

## Acceptance criteria

- [x] The end-to-end pin green (red-before provable: run it against the pre-update
      flow — the finds answer empty without `executeStructureUpdate`; the pin asserts
      that cell live).
- [x] The guide's §9.2 cites the landed pin; the wrong no-arg-constructor snippet
      fixed (the built-in registers automatically — no manual registration).
- [x] Full suite green ×1.
- [x] The negative control: the T-3a ledger's existing cell (the unchanged structure
      short-circuits) — reused, not duplicated; the v1-baseline call also pins the
      empty-report shape.

Estimate: 0.5–1 session (the estimate assumed the machinery worked; the reality = the
five-layer chain above).

## References

- [72-search-guide.md](72-search-guide.md) §9.2 (the recipe + the honest gap),
  the T-3a harness (`XdStorageSchemaEvolutionTest`),
  `XdStorageSearchIndexStructureUpdater` (the built-in updater),
  [2.3.0/03-btreeid-string-identity.md](../2.3.0/03-btreeid-string-identity.md) (the
  filed reopen-durability tail).
