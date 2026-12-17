---
title: "[2.3.0][MACHINEOBJ] The machine-object flag: @XdStorageMachineObject — the engine-internal machinery classes (the FTS catalogue, the B+trees) opt out of the cascade and the FK enforcement; the measured non-linearity of the per-node cascade/FK diff (52 min of pure CPU in overlayForeignKeyReads on the v2 FTS probe) gets a general structural remedy"
labels: [2.3.0-train, engine, embedding, foreignkey, performance, p1]
status: done (2026-12-18, QWEN's feature/machineobj-53 (the clone ~/Java/projects/qwen/xdstorage, f088a634→791fe78c) cherry-picked to feature/machineobj-53-qwen and merged to main by zcode's review: the annotation + the ClassInfo flag (the wrapper resolved to the entity — the annotation read from the entity class), the cascade boundary BOTH directions, the FK registry 3-way skip (the machine class/child/parent — one WARN each, the idempotence guard), the FK engine early-return = the defense in depth; the FTS catalogue carries the flag; the pins XdStorageMachineObjectPinTest 4/0 (the RED-before proven: the 2 FK pair trees on disk + the machine data mtime delta from the cascade upsert); the perf A/B (500×1: update 53→40 ms, fkFiles 2→0); the gate ×3 green 2294/0/0 + tools 63/0/0. Filed 2026-12-17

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

- [x] The annotation + the engine skips (the cascade, the FK) + the pins 1–4 green —
  the red-before proven first (noFkFiles: the 2 FK pair trees found; noCascadeDescend:
  the machine data file mtime delta proven), then the skips landed (the cascade boundary
  both ways, the registry 3-way skip + the engine early-return) — 4/4 green
  (branch feature/machineobj-53: f088a634 pins red, deed487b annotation+engine).
- [x] The perf smoke number recorded (before/after) — the 500-owners×1-machine bulk shape
  (the throwaway perf main, the same folder protocol): BEFORE saveMs=748 updateMs=53
  fkFiles=2 → AFTER saveMs=614 updateMs=40 fkFiles=0 (the update phase ×1.3; the effect
  scales with the relations-per-node depth — the FTS case was the deep-graph extreme).
- [x] The FTS classes carry the flag (the belt-and-suspenders over the v2.1 shape) —
  XdStorageStringTermsCatalogue annotated; the FTS pack 47/0/0 green with the flag.
- [x] The estate ×3 green (2294/0/0 + tools 63/0/0). (×1 = this session's run; ×3 = the zcode review.)
- [x] EMBEDDING.md gains the machine-object row (when to mark, what it changes) —
  § Cascade save, the machine-object boundary paragraph.

## THE FOLLOW-UP (2026-12-18, the same session): THE B-TREE MARKING — ×5–7 WRITE SPEEDUP

The maintainer's «пометь движковые объекты: дерево и полнотекстовый поиск. А потом
снять замеры»: `XdStorageBTree` + `XdStorageBTreeNode` marked @XdStorageMachineObject
(the FTS catalogue = already flagged). THE MEASURED (300×1 saves, 3 runs, reproducible):

| Режим | До пометки | После | Ускорение |
|---|---|---|---|
| OFF | 25.8 rec/s | 137.8–142.5 | ×5.5 |
| JOURNAL | 27.6 rec/s | 180.6–186.1 | ×6.7 |
| FULL | 26.9 rec/s | 188.0–189.8 | ×7.0 |

**THE 43-SIDEWALL REVISION:** the «~38 ms/commit atomic-commit durability price» =
NOT the fsync cost — it was the CASCADE+FK OVERHEAD on the B-tree entities riding
the public save path (5 call sites: the search trees ×3, the BTree index resource,
the FK resource). The machine flag = the wall REMOVED. FULL ≥ JOURNAL ≥ OFF now
(the fsync = the noise at this level). The referees: the pins 15/0, the estate
2294/0/0 + tools 63/0/0.

## References

- [47 FTS](47-fts-fulltext.md) — the v2.1 one-document catalogue (the dissolved
  case; the measured history in the commit message b664c8da);
- the FK registry: `XdStorageForeignKeyRegistry.registerRelations` — the
  registration skip point;
- the cascade: `XdStorageAutoSaveCascadeEngine` — the boundary point;
- EMBEDDING.md — the embedding contract (the doc target).
