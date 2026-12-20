---
title: "[2.3.0][FKDEL] The direct child delete = the NONDETERMINISTIC semantics — the armed shape vetoes, the post-update shape silently orphans; the uniform delete contract = the FK engine design round"
labels: [2.3.0-train, engine, foreignkey, finding]
priority: P1 — the FK engine design round (the uniform contract + the message honesty)
status: open (filed 2026-12-20 from the A2.3 mixed-key pin exercise)
---

## The finding (the A2.3 mixed-key pin exercise, 2026-12-20)

The DIRECT child delete (`storage.delete(child)` while the parent's collection still
references it) = **NONDETERMINISTIC between two shapes**:

1. **THE ARMED SHAPE** (the delete right after the cascade save, the parent's
   collection unrevised): the delete-waiter armed at the save stays unresolved →
   **the veto at the commit** («Not all foreign keys are deleted…» + the change
   registry's log line).
2. **THE POST-UPDATE SHAPE** (the parent update dissolved the sibling pairs): the
   delete **PASSES SILENTLY** — the record gone, the parent's collection keeps the
   stale reference (the orphaned reference in the parent's own field).

Both observed in one pin's runs; the sweep's per-pair resolution order decides which.
The same-key control probe = the IDENTICAL behaviour — **the type independence
confirmed** (the original A2.3 «mixed-key CCE» hypothesis = REFUTED: no CCE exists;
the mixed shape = identical to the same-key in every verified flow).

## The fix candidates (the FK engine design round)

- **THE UNIFORM VETO**: the direct delete always vetoes with the HONEST message
  («the child is referenced by Parent#field — remove it from the parent's collection
  and save the parent, or delete the parent (the cascade)») — the integrity-first
  contract, the DX message names the flow;
- **THE UNIFORM DISSOLVE**: the direct delete always dissolves the pair + removes the
  child (the two-step contract collapses to one step) — the convenience-first, the
  parent's collection stale-reference risk = the engine cleans the parent's field too;
- either way: **the sweep determinism** (the per-pair resolution must not depend on
  the internal iteration order).

## The related

- the pinned `DeleteChildAlone` test documents the update-dissolution contract;
- the two-step removal contract verified for the mixed keys in
  `XdStorageMixedKeyFkPinTest` (the collection removal + the parent update → the
  orphan record = the app's explicit delete);
- the QWEN #10-adjacent: the error message honesty = the DX round material.
