---
title: "[2.2.0][CHILDPROP] The child-join propagation — the child-alone update leaves the parent's flattened copy STALE (the old value answers, the new one never does), and the parent-update path drops the copies: the rebuild design"
labels: [2.2.0-train, P1, engine, search, bug]
status: open (filed 2026-12-05 by SRCHCHILD 75: observed post-75-fix on the independent pair (the AutoSave + StoreAsClassObjects children); the embedded children move correctly through the parent's update — XdStorageChildSearchJoinMatrixTest.maintenanceMovesAndSilences pins that cell)
---

## Summary

After the 75 fix (the collection child-join attaches for the independent policies),
the INDEPENDENT children's join answers correctly at the parent's save — but the
**update propagation is broken in both directions** (probed live AND post-reopen
during the 75 round; the red-before pin = the @Disabled
`XdStorageChildSearchJoinMatrixTest.childAloneUpdateMovesTheParentAnswer`):

1. **The child-alone update does not propagate.** An independent child's indexed
   field updates through the child's own `update` → the child's own index moves, but
   the PARENT's index record keeps the flattened copy with the OLD value: the parent
   keeps answering the old label and never answers the new one.
2. **The parent-update path drops the copies.** Re-saving the parent (`load` →
   `update`, the AutoSave re-upsert flow, the in-memory children present — the
   loaded collection size = 1) rebuilds the parent's index record WITHOUT the
   children's flattened parts: the join that answered 1 after the save answers 0
   after the parent's own update. The SAVE path builds the copy correctly; the
   UPDATE path does not.

The embedded children are unaffected (they move through the parent's update —
`XdStorageChildSearchJoinMatrixTest.maintenanceMovesAndSilences` pins that cell).

## The mechanism (the design round's input)

- The flattened copy lives inside the parent's index record
  (`XdStorageSearchIndexRecord.childrenIds` / `.childrenFieldValues`); it is built at
  the parent's index-record assembly (the save path, `buildIndexRecord` →
  `setChildInformation`).
- The child-alone update rebuilds only the CHILD's own index record — nothing maps
  "this child id is embedded in THOSE parent records" → the parents' copies stay
  stale. The candidate carriers for the reverse map: the FK relation trees (when the
  relation is FK-declared), or a new child-id → parent-record reverse structure for
  the non-FK joins.
- The parent-update path builds the record through a different flow
  (the AutoSave update/upsert ordering) where the child parts are dropped — the save
  path's `setChildInformation` is either not reached or runs before the children's
  state settles.

## The interim operational recipe (until the fix)

For the independent children, propagate a child's field change **through the
parent** is currently NOT a workaround either (the parent-update path drops the
copies — the observation above). The only correct carrier today: re-save in a way
that re-runs the SAVE path (delete + re-create the parent, or the application-level
re-creation) — weigh it against not using the child join for the independent
children until this task lands. The embedded children carry no such caveat.
(AGENTS-GUIDE carries the one-line operational note.)

## Acceptance criteria

- [ ] The design round: the reverse-mapping approach chosen (the FK trees vs the
      dedicated reverse structure) + the parent-update path's rebuild fixed.
- [ ] The pins: the red-before (the stale-parent cells of `ChildJoinProbe`'s
      sequence, promoted to the matrix) → green; the embedded cell stays green.
- [ ] SEARCH-GUIDE §5's propagation note + AGENTS-GUIDE's operational note updated
      to the landed contract.
- [ ] Full suite green ×1 (the release bar ×3 = the train-final pass).

Estimate: 2–3 sessions (the reverse map + the two update paths).

## References

- [75-child-search-guide.md](75-child-search-guide.md) (the probe round + the
  matrix), [76-child-criterion-gaps.md](76-child-criterion-gaps.md) (the evaluation
  gaps — the same subsystem), the EMBEDDING FK section (the relation trees — the
  candidate carrier).
