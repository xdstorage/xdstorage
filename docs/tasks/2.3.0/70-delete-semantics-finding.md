---
title: "[2.3.0][FKDEL] The direct child delete = the NONDETERMINISTIC semantics — the uniform deterministic contract"
labels: [2.3.0-train, engine, foreignkey, bug, real-user]
status: done (FIXED, 2026-12-20) — THE UNIFORM CONTRACT IMPLEMENTED; the finding CONFIRMED then FIXED same-day (the diagnosis journey in the tail)
---
## THE FIX (2026-12-20, same day)

- **THE ROOT CAUSE (the precise one)**: the FK resource's `delete()` carries the
  `registerRelationIfAbsent` guard = the INSERT-path idempotence (the re-save
  dedupe). The engine's DELETE flow calls `resource.delete(null, parentId, child,
  childId, tx)` — the pair exists BY DEFINITION → the guard's early return fires
  → **the parent-delete waiter NEVER arms on the child-alone delete** → the
  counter = 0 → the commit passes → the silent orphan. The armed-shape veto = the
  arm from the SAVE tx surviving to the delete tx's commit (the A/B variance =
  the pair-registration ledger state, NOT the run randomness — my «nondeterminism»
  label = the diagnosis journey's own error, the label corrected here).
- **THE UNIFORM CONTRACT IMPLEMENTED**:
  1. **the public `armParentDeleteWaiter`** (the FK resource): the parent-delete
     waiter arming for the engine's DELETE flow;
  2. **the engine's DELETE branch**: per the live pair — the arm BEFORE the
     dissolution loop (the guard no longer starves it);
  3. **THE COMMIT-TIME SEMANTIC GATE** (the FK resource's phase-1, before the
     counter checks): per the armed pair — the child deleted + the parent deleted
     = the legal both-delete (resolve); the child deleted + the parent ALIVE =
     the honest veto naming the parent; the child alive = the pair pending;
  4. the veto type = the unchecked `XdStorageRuntimeException` (the FK veto family).
- **THE ESTATE**: the mixed pin (c) = the strict commit-veto assert (the tolerant
  observation replaced); `XdStorageForeignKeyDeletionTest` 3/0 (the ChildAlone =
  the commit-veto contract reaffirmed; the ParentAlone = the honest refusal type
  fixed; the BothInOneTransaction = the legal flow PRESERVED — my first early-veto
  attempt broke it, the commit-time design restores it); the FTS family unaffected.

## THE DIAGNOSIS JOURNEY (the honest record)

1. «the mixed-key CCE» (the old memory) → REFUTED (no CCE; the mixed = the same-key mirror);
2. «the stem-vs-stem distance» (the first 70 hypothesis) → REFUTED by the probe (the dist = 1);
3. «the hash lottery of the typo scan» → NOT the delete shape (the 67 round's own fix);
4. «the nondeterminism» (the A/B runs) → CONFIRMED as the OBSERVATION, then REFINED:
   the flow-dependence (the pair-registration state), not the run randomness;
5. THE FINAL: the guard misfires for the delete flow → the arm fix + the semantic gate.

The layered refutations = the honest engineering record; each layer caught by the
probes/pins, not by the armchair analysis.
