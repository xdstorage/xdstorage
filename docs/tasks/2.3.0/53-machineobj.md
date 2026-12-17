---
title: "[2.3.0][MACHINEOBJ] The machine-object flag: @XdStorageMachineObject — the engine-internal machinery classes (the FTS catalogue, the B+trees) opt out of the cascade and the FK enforcement; the measured non-linearity of the per-node cascade/FK diff (52 min of pure CPU in overlayForeignKeyReads on the v2 FTS probe) gets a general structural remedy"
labels: [2.3.0-train, engine, embedding, foreignkey, performance, p1]
status: open (filed 2026-12-17 from the FTS live-round: the v2 probe caught the cascade+FK walking the whole subtree per node update — the FTS case dissolved by v2.1's one-document catalogue, the general structural remedy is still missing for any engine-internal machinery)

## Summary

THE MEASURED PROBLEM (the FTS v2 probe, 2026-12-17): every `update()` of an
engine-objects graph node (the trie ball/leaf, the AutoSave machinery) triggered
`cascadeAfterPersist` → the child `update()` → the FK `process()` → the
`readByParentObjectId` overlay diff. The stack sample showed **52 minutes of pure
CPU in `XdStorageForeignKeyResource.overlayForeignKeyReads`** for one interrupted
import. The v2.1 one-document FTS catalogue dissolved THIS case; the structural
remedy for the CLASS of problems (the engine-internal machinery persisted as
engine objects) = missing.

## THE DESIGN

1. **`@XdStorageMachineObject`** — the class-level annotation: "this class = the
   engine-internal machinery, not the user graph":
   - the cascade (`cascadeAfterPersist`) does NOT descend from/to it;
   - the FK enforcement skips its relations (no FK pairs, no FK B-trees);
   - the trust/named-closure stays as-is (the machinery = always trusted).
2. The flag lands on: `XdStorageStringTermsCatalogue` (+ the leaf, the POJO now),
   and optionally the B-tree internals if they ever route through the public save
   path.
3. The FK registry: the relations from/to the machine classes = not registered
   (the loud skip, the one-line WARN at the registration).
4. The cascade engine: the machine class = the cascade boundary in both directions.

## THE PINS (the red-before discipline)

1. **`XdStorageMachineObjectTest`** — a user entity with an AutoSave field pointing
   at a machine-class object: the save works, the load works, the reopen works
   (the machinery = a plain serialized field from the user's perspective).
2. **The no-FK pin** — no FK B-tree resources created for the machine relation
   (the file-list assertion after the save).
3. **The no-cascade pin** — the cascade does not descend into the machine class
   (the child-mutation probe: the parent update does not rewrite the machinery
   resource).
4. **The FK-suite neighbour pin** — the REGULAR FK graphs unaffected (the FK suite
   = the referee, green ×3).
5. **The perf smoke** — the bulk update of 500 machine-object records: the wall
   time recorded before/after (the honest number into BENCHMARKS or the task).

## Acceptance

- [ ] The annotation + the engine skips (the cascade, the FK) + the pins 1–4 green.
- [ ] The perf smoke number recorded (before/after).
- [ ] The FTS classes carry the flag (the belt-and-suspenders over the v2.1 shape).
- [ ] The estate ×3 green.
- [ ] EMBEDDING.md gains the machine-object row (when to mark, what it changes).

## References

- [47 FTS](47-fts-fulltext.md) — the v2.1 one-document catalogue (the dissolved
  case; the measured history in the commit message b664c8da);
- the FK registry: `XdStorageForeignKeyRegistry.registerRelations` — the
  registration skip point;
- the cascade: `XdStorageAutoSaveCascadeEngine` — the boundary point;
- EMBEDDING.md — the embedding contract (the doc target).
