---
title: "[2.3.0][TMEFIX] The task-manager example's engine findings E1–E7 — the fix round (E8 excluded: the documented correct behavior)"
labels: [2.3.0-train, P0, engine, search, transactions, foreign-keys]
status: DONE (2026-12/06, feature/2.3.0-tmefix, UNPUSHED: ac2b7c5 = the E1 triage probe; 6ae57f6 = E4; bf4632d = E3; d1bd45a+bcb7b0a+c60a04e = E7 (the pin, the fix, the soak follow-up); a324e4d+6692f13 = E2 (the guard + the E1/E2 unification); 29729ec = E5; 9ed390d = E6; the closing proof = feature/task-manager 2d034c4 (the indexes back, CliFlowsTest 13/13, the soak green, the suite 185/0f/0e); the final gate 2008/0f/0e × 3; E8 = EXCLUDED per the maintainer)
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

### EXECUTED (2026-12/06, feature/2.3.0-tmefix + feature/task-manager 2d034c4)

The fixed engine (the TMEFIX tip) installed into the local repo as 2.2.0 (the
version the example consumes); the example branch restored `Tag`'s `tag` index and
`Project`'s `proj` index (both on `name`). THE RESULT, on the real engine:

- the example suite **185 / 0f / 0e** — including
- **CliFlowsTest 13/13** (the four previously-red index cells green) and
- **the soak: 16 seeds × 250 random commands**, the folder reopened after every
  command, the mirror comparison after each — green.

The soak ALSO earned its keep as the fix round's own net: it caught the E7
follow-up (the stale child-anchored declaration vetoing removeProject after a
move-to-none edit — fixed in the same round, the disposition table's E7 cell (5)).
The end-to-end proof stands: the blocker is dead, the indexes are back.

## Acceptance criteria

- [x] E1: the triage answer recorded (the distinguishing state named) + the fix +
      the red-before repro in the suite + the example indexes restored green.
      (THE CORRECTION: E1 = E2, one defect — the triage record above; the
      engine-level probe + the negative control in the suite; the closing proof
      executed: the indexes are back, CliFlowsTest 13/13, the soak green.)
- [x] E2: the isolation verdict (E1's COAT — one defect) + the disposition +
      the engine-level matrix (the reference model minus the indexes) in the suite.
- [x] E3/E4/E7: each = the red-before pin + the fix + the suite ×3.
- [x] E5/E6: fixed (the small cells, each with its pin).
- [x] The disposition table in 05 updated (each finding → the verdict); the
      CHANGELOG [Unreleased] entry; the full suite ×3 on the final tree
      (2008/0f/0e × 3).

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

### THE CORRECTION (2026-12/06, the E2 round — supersedes the triage above)

The E2 isolation probe reproduced the E1 signature (`IndexOutOfBoundsException:
Index: -1` at `splitAndCreateNewRoot` with the uninitialized tree) at the engine
level WITHOUT indexes and WITHOUT the application model: the root = the canonical
registry poisoning by the parser's tree stubs (see the E2 row — the full chain).
E1 and E2 = ONE defect. The original triage's conclusion («the distinguishing
state = the application-model pieces, not the engine machinery») was WRONG — the
real distinguishing state = a tree create-save in a later session/command (the
poisoning window); the E1 probe was green because its second session created no
trees. The fix (the registry admission guard, one check) lands with the E2
commit; the E1 STOP decision is superseded by the evidence — the final verdict
on the FILED E1 red = the closing proof (the example takes its indexes back,
CliFlowsTest 13/13, the soak).


---

## THE FINDINGS' DISPOSITIONS (2026-12/06, feature/2.3.0-tmefix)

| # | Verdict | The evidence |
|---|---|---|
| E1 | **STOP** — the engine-level cross-process repro with the simplified model = GREEN (deterministic ×4); the filed red lives ONLY at the application-jar level; the distinguishing state = the application-model pieces | XdStorageTmeFindingsReproTest + XdStorageTmeCliProbe (the fork matrix, negative control committed) |
| E2 | **FIXED — THE ISOLATION VERDICT: E1's COAT** (one root defect behind both). The engine-level probe of the filed model MINUS the indexes (E2Tag/E2Task/E2Project = the exact reference-tags shapes: the AutoSave tag collection + the parent reference on Task, the AutoSave task list on Project; no search index) reproduces the filed crash cell T7 (the attach-in-project after a reopen): `IndexOutOfBoundsException: Index: -1` at `XdStorageBTreeNode.splitAndCreateNewRoot:1053` — **the E1 signature verbatim**. ROOT (proven by the probe stack): the canonical-instance registry poisoning — the references resource's prepare parses references.yaml into parser stubs (`readReference` = the no-arg constructor + the id only → a t=0 tree); the R-53 stub guard checks `IXdStorageReferenceMarked`, which **XdStorageBTree does not implement** (only the node does), so every tree stub passes; `adoptOrRegister` registers the t=0 stub as THE canonical instance for that tree id; any later cache-record restore hands the stub out; the commit's overlay apply inserts into it; the first split computes `keys.get(t-1)` == `get(-1)`. The on-disk files stay complete and correct the whole time (verified: the tree records carry t=500) — pure in-memory poisoning. THE TRIGGER ORDER in the repro: session 2's legitimate create-save of the project-relation trees → the shared XdStorageBTree references-prepare → the whole references.yaml re-parse → the tags trees' stubs registered → the post-poisoning loads return the stubs. THE E1 UNIFICATION: the filed E1 (the search-index red) is the SAME vector — the search-index trees are B+trees; the app's FK-tree create-saves trigger the poisoning session-wide, and the crash lands on whichever tree (an index tree included) gets its insert applied to a stub. The original E1 engine-level probe was GREEN because its second session created NO trees (no poisoning window) — the triage's «the distinguishing state = the application-model pieces» is hereby CORRECTED to: the distinguishing state = A TREE CREATE-SAVE IN A LATER SESSION/COMMAND (any flow whose first tree save happens while references.yaml already lists another tree). THE FIX: the registry admission guard — an instance violating its class's own construction invariant is not a live/full instance (a real tree always has t ≥ 2; the constructor itself forbids t ≤ 1), so the stub cannot displace or precede a live registration. The E1 STOP disposition (the maintainer's call) is superseded by this evidence: the engine-level fix exists; whether the FILED application-jar red (16/16) heals = THE CLOSING PROOF (the example takes its indexes back + CliFlowsTest) | XdStorageTmeE2TagMatrixTest ×8 GREEN (T7 red before the guard, on the pre-E7 base too — the defect predates TMEFIX); the FK package 390/0f/0e |
| E3 | **FIXED** — the rolled-back rename/delete restore the search-index state (the update-path old-key compensation fixed: registerIndexKeyDeleteForRollback instead of registerIndexKeyForRollback for the OLD key) | XdStorageRollbackSearchPinTest ×3 GREEN |
| E4 | **FIXED** — the veto-aftermath search-index delete compensation (the same root-cause family as E3: the DELETE path lacked the proper delete-compensation; the composite key was not compensated at all) | XdStorageVetoAftermathPinTest GREEN |
| E5 | **FIXED** — the same-JVM holder names itself: `probeFolderLock` distinguishes the holder kinds (none / another process / THIS JVM — the `OverlappingFileLockException` signature), and the verifier's finding for the same-JVM holder now says so: «IN USE (this JVM): a live storage of THIS process holds the folder — the results are a mid-write snapshot, not the committed state; shut the storage down and verify again for the final answer» (the filed shape read the bland shared «IN USE … WARNINGS» as «the folder has warnings» — records 0 / estimatedRecords 1). The severity model unchanged (the results ARE unreliable → WARNINGS); the cross-process text now says ANOTHER process explicitly. The verdict enum (the public surface) untouched | XdStorageVerifySameJvmOpenPinTest GREEN (the open verify = in-use + the this-JVM finding; the shutdown verify = OK — the filed R1) |
| E6 | **FIXED** — the scanner's loud «data loss on reload» warning now fires only for DATA-shaped getter-less fields; a LIVE-WIRING shape (an interface-typed reference or a volatile field — the filed `volatile Runnable prewarmChinkGate` = both) takes the quiet debug path. The discriminator = the field's own shape, NOT the declaring namespace (the first attempt's io.github.xdstorage prefix check would have silenced the estate's own test fixtures — the tests live under the engine's package and must keep warning). The scan results are byte-identical (the field was already dropped from persistence; only the logging changed) | XdStorageReflectionFieldScannerNoisePinTest GREEN (the engine internals scan quiet + the setter-less entity field still fires exactly one loud warning) |
| E7 | **FIXED + THE SOAK FOLLOW-UP** — the filed shape hid a second veto layered under it; five cells fixed. (1) THE PAIR MOVE (the filed defect): `XdStorageForeignKeyResource.registerForeignKey` — the single choke point every pair-registration path converges on — now dissolves the child's other recorded parents before the idempotent registration (`unregisterForeignKey`, the FK-4 semantics — no waiter armed). GUARDED by `isOwnershipRelation()`: the dissolve is a ONE-PARENT-PER-CHILD semantic valid only for the `@XdStorageAutoSave` ownership relation; a `@XdStorageParentObject` reference declaration is MANY-CHILDREN-PER-PARENT (`readByChildObjectId(Q)` there = every OTHER referencing object — dissolving them would destroy live declarations). (2) THE PHANTOM WAITER (surfaced by the fix probe): the engine's outcome DELETE branch processed the child-anchored relation with the ownership semantics — `armChildDeleteWaiterForParentRemoval` arms a waiter on the REFERENCED object's record, which the delete never touches → unresolvable → every child delete vetoed («Not all foreign keys are deleted», the Task#project registry). Now orientation-aware: the ownership waiter for parent-anchored relations, the BLIND DISSOLVE for child-anchored (the isParentAnchored canon's own wording: «child-anchored relations dissolve blindly»). (3) THE DECLARATION FOLLOWS THE MOVE: the outcome UPDATE branch extends the diff walk to the child-anchored relation — the declaration rebuilds toward the new parent, the leftover loop dissolves the old one; GUARDS: null reference (the cascade-clone, the income UPDATE's rule) and null parent id (the child-first/unsaved-parent shape — the deferred machinery owns it until the id lands). (4) THE LATENT OVERLAY CRASH (exposed by (1)'s read): `readByParentObjectId`/`readByChildObjectId` mutated the btree find's immutable empty-list result in the overlay → `UnsupportedOperationException` (the deferred-ID callback path); both reads copy into a mutable list first. (5) THE STALE-DECLARATION SELF-HEAL (the task-manager SOAK caught it — 16 seeds × 250 commands, the folder reopened per command): the move-to-none edit leaves the old declaration in place BY DESIGN (the UPDATE walk's null-ref guard cannot distinguish the real detach from the cascade rewrite's clone), so the REFERENCED object's delete now CHECKS the declaring child's CURRENT reference before arming the waiter: stale → dissolve (the self-heal); live → the waiter (the delete-referenced-project canon). THE ATTRIBUTION: with (1) reverted the pin reproduces the EXACT filed veto (`Project#tasks → Task`); the first attempt's `isParentAnchored()` gate on the outcome INSERT branch REGRESSED 12 estate tests — the child-anchored INSERT declaration path is LOAD-BEARING (the save-child-alone veto, the deferred-parent pending, the reactive waiters) and was restored untouched; the soak red = ONLY on the post-(1)-(3) engine (the pre-E7 base is green — the declarations never followed the moves there). The pin's delete phase follows the canon (the delete-child-alone veto = `DeleteScenarios.testDeleteOnlyOneChildThrows`, NOT this finding); the filed workaround `updateEveryProject` is obsolete. One load-sensitive flake seen once mid-work (T22, green solo ×3 + per-class ×3 + in the gates) — the storm family | XdStorageFkPairMovePinTest ×2 GREEN (red at d1bd45a = the filed shape); the FK package 390/0f/0e; the example suite 185/0f/0e WITH the indexes; the gates 1998/2006/2008 all 0f/0e |
| E8 | **EXCLUDED** (the maintainer: the documented correct behavior) | — |
