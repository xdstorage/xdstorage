---
title: "[2.2.0][CHILDPROP] The child-join propagation — the child-alone update leaves the parent's flattened copy STALE (the old value answers, the new one never does), and the parent-update path drops the copies: the rebuild design"
labels: [2.2.0-train, P1, engine, search, bug]
status: done (fixed 2026-12-05, feature/2.2.0-srchfix2: the FK-reverse-tree propagation + the reference-stub resolution in the index-record build; both red-before pins green, the embedded cells untouched; the design round resolved to the FK trees — no new reverse structure)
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

OBSOLETE (the fix landed 2026-12-05): both directions propagate; no re-save recipe
is needed anymore. Kept below only as the record of what the trap was.

For the independent children, propagate a child's field change **through the
parent** is currently NOT a workaround either (the parent-update path drops the
copies — the observation above). The only correct carrier today: re-save in a way
that re-runs the SAVE path (delete + re-create the parent, or the application-level
re-creation) — weigh it against not using the child join for the independent
children until this task lands. The embedded children carry no such caveat.
(AGENTS-GUIDE carries the one-line operational note.)

## The resolution (2026-12-05, feature/2.2.0-srchfix2)

The design round resolved to the **FK relation trees** as the reverse carrier — no
new structure: the pair-bearing FK resource already maps child id → parent ids and
is maintained by the FK engine's pair registration. The reverse read is spelled with
the PARENT's AutoSave field (FNKEY 42: the canonical not-reverse relation belongs to
the AutoSave side — that is the resource that receives the pairs).

The probe also exposed the second defect's true mechanism, which the filing had
guessed at: a **loaded parent's AutoSave collection materializes the children as
id-only REFERENCE STUBS** (the generated wrappers with `isReference__()` — the
record reader's `reference:` items). The parent-update path rebuilt its index
record THROUGH the stubs — `setChildInformation` wrote the null stub fields over
the flattened copy: the join answered at the save and went silent at the parent's
own update. (The same stubs would have poisoned the child-alone refresh.)

Two-part fix, one mechanism each:

1. **The stub resolution** — `XdStorageSearchManager.resolveChildReference` in all
   four child-element paths of `buildIndexRecord` (collection / map / array / single
   object): a reference stub with an id resolves to the real child record through
   the owning transaction's plain read — the staged child state serves first (the
   read-your-own-writes), so every rebuild carries the children's current values.
   A real object (the in-memory cascade children) and an unresolved stub (the child
   deleted in this transaction — today's null-valued copy shape kept) pass
   unchanged.
2. **The propagation** — `XdStorageSearchManager.updateParentJoinRecords`, hooked
   after the own-index updates in `update`: for a child with a `@XdStorageParentObject`
   field and a set id, resolve the referencing parents via the FK-reverse tree
   (`lockForeignKeyResource(parentClInfo, childClInfo, parentAutoSaveField)
   .readByChildObjectId(childId, tx)` — the staged overlay included), then re-run
   each parent's own index updates on a FRESH read (one level deep — the copy is
   flat; no recursion; the reverse-tree lookup only, never a scan; silent no-op
   without the FK-declared relation or before the FK engine init). The cascade
   re-save of the parent re-refreshes per child — the redundant intermediate
   rebuilds are the correctness price of the progressive staged state (the LAST
   refresh carries every child's new value).

## Acceptance criteria

- [x] The design round: the reverse-mapping approach chosen (the FK trees vs the
      dedicated reverse structure) + the parent-update path's rebuild fixed.
- [x] The pins: the red-before (the stale-parent cells of `ChildJoinProbe`'s
      sequence, promoted to the matrix) → green; the embedded cell stays green.
      WAS: `childAloneUpdateMovesTheParentAnswer` red 1/2 («the old value stops
      answering ==> expected: <0> but was: <1>»; the loaded child's parent field =
      null — the parent resolution rides the FK-reverse tree, not the field) and
      the NEW `parentUpdateKeepsTheChildCopies` red (the join answered 0 after the
      parent's own update; the load debug printed `issues=1 label=null` — the stub
      shape). BECAME: both green; the whole matrix 13/13; the suite 1976/0f/0e/8s
      ×3 (BUILD SUCCESS each).
- [x] SEARCH-GUIDE §5's propagation note + AGENTS-GUIDE's operational note updated
      to the landed contract (the guide's pins table row rewritten with the 76
      sync; the AGENTS-GUIDE bullet now describes the both-directions propagation
      + the FK veto on the child-alone delete).
- [x] Full suite green ×1 (the release bar ×3 = the train-final pass).

### The residuals (recorded, deliberate)

- The **child-alone DELETE** cell probed post-fix: NOT a defect — the commit-time
  FK check vetoes the delete of a still-referenced child LOUDLY ("Not all foreign
  keys are deleted for relation …"), the transaction rolls back, so the parents'
  copies can never go stale through a committed child delete. The removal rides
  the parent's update (the AutoSave diff dissolves the pair; the rebuilt record
  drops the child part — the stub resolution keeps that rebuild honest). Pinned
  by `XdStorageChildSearchJoinMatrixTest.childAloneDeleteRefusedByForeignKeyVeto`.
- The cascade per-child parent refresh = the redundant rebuilds documented above;
  a per-operation dedup would corrupt the progressive staged state (the first
  refresh would win with a half-migrated copy).
- The unresolved-stub shape (the child deleted in the same transaction) keeps
  today's null-valued copy — unreachable through the FK veto above; kept as the
  defensive default.

Estimate: 2–3 sessions (the reverse map + the two update paths).

## References

- [75-child-search-guide.md](75-child-search-guide.md) (the probe round + the
  matrix), [76-child-criterion-gaps.md](76-child-criterion-gaps.md) (the evaluation
  gaps — the same subsystem), the EMBEDDING FK section (the relation trees — the
  candidate carrier).
