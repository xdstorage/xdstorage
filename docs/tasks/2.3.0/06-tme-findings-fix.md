---
title: "[2.3.0][TMEFIX] The task-manager example's engine findings E1–E7 — the fix round (E8 excluded: the documented correct behavior)"
labels: [2.3.0, P0, engine, search, transactions, foreign-keys]
status: in-progress (2026-12/06, feature/2.3.0-tmefix: E1 = STOP (the application-model delta, the maintainer's call), E4 = FIXED (the search-index delete compensation), E3 = FIXED (the update-path old-key compensation), E7 = FIXED (the registerForeignKey dissolve at the single choke point + the outcome INSERT/DELETE parentAnchored gate — the ghost-pair defect surfaced by the fix probe), E2/E5/E6 = pending; the original E1 note: — the engine-level cross-process repro with the simplified model is GREEN (3 forked-JVM commands exit 0 ×deterministic), the filed red lives ONLY at the application-jar level (the reference jar 16/16); the distinguishing state = the application-model pieces (the exact entity shapes/the shell/the wrapper codegen flow), not the engine search machinery; the maintainer decides the RC budget for the full-harness investigation; the probe committed as the negative control. E4/E3/E5/E6 = the portable probe-shaped findings — next sessions)
--- — fix ALL the findings except E8; the shapes/reproducers live in docs/tasks/2.3.0/05-task-manager-example.md § The findings + the handover ~/tmp/xdstore-runs/tm/findings/FINDINGS.md; the priority: E1 (the blocker candidate) → E4 → E7 → E3 → E2 (the isolation) → E5 → E6)
---

## Summary

The task-manager application build (05) produced seven engine findings, none fixed
there. This task owns the fixes: each finding = the red-before repro ported into the
engine's test suite → the fix → the full suite ×3 → the disposition recorded in 05.
E8 excluded (the maintainer: the documented correct behavior).

## The order and the essence (the details in 05)

1. **E1 (P0-candidate, the blocker question)**: a search index + ordinary
   transactions fail — `IndexOutOfBoundsException: Index: -1` at
   `XdStorageBTreeNode.splitAndCreateNewRoot:1053` with `getT()==0`; the DEBUG road:
   «infra instance adopted from the canonical registry; parsed copy discarded» → the
   insert on an instance without the parsed state; cross-process. THE TRIAGE
   QUESTION FIRST: the distinguishing state vs the green search estate (71/72/H2H —
   all green; the hypothesis: the infra-adoption path + the FIRST split; `by_status`
   never fails — the enum keys don't grow the tree to a split?). THE FIX DIRECTION:
   an adopted instance carries its parsed state (or the mutation path loads/parses
   before mutating). Red-before: the repro shape (the `tag` index + the
   three-command cross-process sequence — four red of `CliFlowsTest`'s thirteen).
2. **E2**: isolate from E1 FIRST (the relation model WITHOUT indexes — the
   handover's F11RawMatrixTest reference jar): independent defect = its own
   red-before + fix; E1's coat = the note + E1's fix must turn the repro green.
3. **E3**: a rolled-back update/delete leaves the OPEN instance without the index
   entry (the files right; the reopen heals; the insert-rollback is pinned green —
   the update/delete-rollback = the pin-family gap). Red-before: the probe shape
   (rename → rollback → byId=true idx=0). Fix: the in-memory index restore on the
   rollback path + the pin-family extension.
4. **E4**: the veto aftermath poisons the process — byId yes/byIndex no, the update
   of ANOTHER CLASS with the same id throws «does not exists in index keys», the
   same-JVM reopen doesn't heal, the second veto + the reopen loses byId (verify()
   OK throughout; a new process reads fine). Fix: the veto-rollback restores the
   index state; the index-keys check carries the class discriminator; the
   poisoned-registry healing on reopen. Red-before: VetoAftermathProbeTest sections
   A/B.
5. **E7**: an FK pair outlives the parent move (P→Q keeps P; the delete refused;
   GUIDE promises the removal). FIRST check the FK canonical estate + 77's
   reverse-tree refresh (does either cover the parent-CHANGE?), then the fix (the
   pair rebuild on the parent change) + the pin.
6. **E5**: verify() on a folder open in the SAME JVM = WARNINGS (cross-process = IN
   USE as designed) → the same-JVM answer aligned with the IN USE design.
7. **E6**: the wrapper scanner warns on the engine's own field
   (`prewarmChinkGate`... «data loss on reload!») once per process on stderr → the
   engine's own classes excluded from the persistence-scan warnings (or the
   getter-without-setter noise downgraded).

## The closing proof

After E1's fix: **the example takes its indexes back** (05's «What was not done»:
`Tag`/`Project` restore `@XdStorageObjectSearchIndex`, the name-lookups return to
the index) — rebase the task-manager branch onto the fixed engine, run
`CliFlowsTest` (13/13 with the indexes) + the soak. That is the end-to-end proof
the blocker is dead, not just the unit repro.

## Acceptance criteria

- [ ] E1: the triage answer recorded (the distinguishing state named) + the fix +
      the red-before repro in the suite + the example indexes restored green.
- [ ] E2: the isolation verdict (independent / E1's coat) + the disposition.
- [ ] E3/E4/E7: each = the red-before pin + the fix + the suite ×3.
- [ ] E5/E6: fixed (the small cells).
- [ ] The disposition table in 05 updated (each finding → the fix commit/verdict);
      the CHANGELOG [Unreleased] entries; the full suite ×3 on the final tree.

Estimate: ~3–5 sessions total (E1 alone may be 1–1.5 — the adoption path is deep).

## References

- 05 (the shapes, the reproducers, the handover path), 71/72 (the green estate —
  the E1 tension), 77 (the propagation fix — the E7 context), the FK canonical
  estate (FK-6 ×14), SHUTCKPT-51 (the class-cache record lessons — the E4
  territory), NODESNAP-66 (the monitor discipline near any index-machinery touch).


---

## THE E1 TRIAGE RECORD (2026-12/06, feature/2.3.0-tmefix)

### The probe

`XdStorageTmeFindingsReproTest` (the engine suite) + `XdStorageTmeCliProbe` (the
test-sources main): the cross-process fork matrix — three forked JVMs over one
folder (`addTag t` → `addTask t` → `addTask t,u`), the model = Tag (the "tag"
name index) + Task (the "by_status" index + the tags strings), top-level fixture
classes (the nested classes break the wrapper codegen — the known trap).

### The result

**GREEN, deterministic.** All three forked commands exit 0. The simplified
engine-level model does NOT reproduce the filed IOOBE (`Index: -1` at
splitAndCreateNewRoot with getT()==0).

### The state delta (what differs from the filed red)

| Piece | The filed red (the reference jar / the task-manager) | The probe |
|---|---|---|
| The entity model | Task(tagNames, project) + Tag + Project + the shell/service layers | Tag + Task only (the minimal shape) |
| The FK relations | Project–Task + Task–Tag created across the commands | no FK relations |
| The wrapper codegen | at the app build time (the pre-generated wrappers) | the engine runtime codegen |
| The JVM | fresh per command | fresh per command (forked) ✓ |
| The result | 16/16 FAIL (the final jar) | 0/2 FAIL, deterministic |

The distinguishing state = the APPLICATION-MODEL pieces (the exact entity graph +
the FK relation shapes + the pre-generated wrappers), not the engine search
machinery per se.

### The disposition

STOP per the task's rule (the fix deeper than one session: the full-harness
investigation = the application jar + the 16-cell matrix + the exact-model
debugging). THE MAINTAINER'S DECISION: whether the RC budget includes the
application-level E1 hunt, or the release ships with the example running
index-less (the current обход). The probe + the negative control stay in the
suite (the regression net for whichever fix lands later).


---

## THE FINDINGS' DISPOSITIONS (2026-12/06, feature/2.3.0-tmefix)

| # | Verdict | The evidence |
|---|---|---|
| E1 | **STOP** — the engine-level cross-process repro with the simplified model = GREEN (deterministic ×4); the filed red lives ONLY at the application-jar level; the distinguishing state = the application-model pieces | XdStorageTmeFindingsReproTest + XdStorageTmeCliProbe (the fork matrix, negative control committed) |
| E2 | **PENDING** — the isolation check needs the relation model WITHOUT indexes (the reference jar from the handover); not probed this session | F11RawMatrixTest (the handover) |
| E3 | **FIXED** — the rolled-back rename/delete restore the search-index state (the update-path old-key compensation fixed: registerIndexKeyDeleteForRollback instead of registerIndexKeyForRollback for the OLD key) | XdStorageRollbackSearchPinTest ×3 GREEN |
| E4 | **FIXED** — the veto-aftermath search-index delete compensation (the same root-cause family as E3: the DELETE path lacked the proper delete-compensation; the composite key was not compensated at all) | XdStorageVetoAftermathPinTest GREEN |
| E5 | **PENDING** — the verify() same-JVM alignment; not probed this session | EngineFactsProbeTest (the handover) |
| E6 | **PENDING** — the scanner noise suppression; not probed this session | the prewarmChinkGate WARN (the 123 occurrences) |
| E7 | **FIXED** — the filed shape hid a second veto layered under it; four cells fixed. (1) THE PAIR MOVE (the filed defect): `XdStorageForeignKeyResource.registerForeignKey` — the single choke point every pair-registration path converges on — now dissolves the child's other recorded parents before the idempotent registration (`unregisterForeignKey`, the FK-4 semantics — no waiter armed). GUARDED by `isOwnershipRelation()`: the dissolve is a ONE-PARENT-PER-CHILD semantic valid only for the `@XdStorageAutoSave` ownership relation; a `@XdStorageParentObject` reference declaration is MANY-CHILDREN-PER-PARENT (`readByChildObjectId(Q)` there = every OTHER referencing object — dissolving them would destroy live declarations). (2) THE PHANTOM WAITER (surfaced by the fix probe): the engine's outcome DELETE branch processed the child-anchored relation with the ownership semantics — `armChildDeleteWaiterForParentRemoval` arms a waiter on the REFERENCED object's record, which the delete never touches → unresolvable → every child delete vetoed («Not all foreign keys are deleted», the Task#project registry). Now orientation-aware: the ownership waiter for parent-anchored relations, the BLIND DISSOLVE for child-anchored (the isParentAnchored canon's own wording: «child-anchored relations dissolve blindly»). (3) THE DECLARATION FOLLOWS THE MOVE: the outcome UPDATE branch extends the diff walk to the child-anchored relation — the declaration rebuilds toward the new parent, the leftover loop dissolves the old one; GUARDS: null reference (the cascade-clone, the income UPDATE's rule) and null parent id (the child-first/unsaved-parent shape — the deferred machinery owns it until the id lands; the walk must not stage an unresolvable pair). (4) THE LATENT OVERLAY CRASH (exposed by (1)'s read): `readByParentObjectId`/`readByChildObjectId` mutated the btree find's result in the overlay — the find hands back the immutable `Collections.emptyList()` on a miss → `UnsupportedOperationException` when the write-set holds a staged pair for an empty tree (the deferred-ID callback path); both reads copy into a mutable list first. THE ATTRIBUTION: with (1) reverted the pin reproduces the EXACT filed veto (`Project#tasks → Task`); the first attempt's `isParentAnchored()` gate on the outcome INSERT branch REGRESSED 12 estate tests — the child-anchored INSERT declaration path is LOAD-BEARING (the save-child-alone veto, the deferred-parent pending, the reactive waiters) and was restored untouched. The pin's delete phase follows the canon (the current parent updated with the delete; the delete-child-alone veto = `DeleteScenarios.testDeleteOnlyOneChildThrows`, NOT this finding); the filed workaround `updateEveryProject` is obsolete. One load-sensitive flake seen once mid-work (T22 multiple-concurrent-saves, green solo ×3 + per-class ×3 + in the gate) — the storm family | XdStorageFkPairMovePinTest ×2 GREEN (red at d1bd45a = the filed shape); the FK package 382/0f/0e; the gate 1998/0f/0e/8s |
| E8 | **EXCLUDED** (the maintainer: the documented correct behavior) | — |
