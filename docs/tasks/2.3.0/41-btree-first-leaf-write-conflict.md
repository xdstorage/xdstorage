---
title: "[2.3.0][MVCC-F5][P0] REPRODUCED LIVE: после одного concurrent-modification отказа левый край by_slug-дерева отказывает КАЖДУЮ запись («concurrent modification XdStorageBTreeNode 202..210», id ползёт с каждой попыткой) — остальные регионы дерева живут"
labels: [2.3.0-train, engine, mvcc, p0, reproduced]
status: open (2026-12-15 ~03:25 — REPRODUCED BY ZCODE LIVE on the production memory
base during the board-note save; NOT a reported claim — the deterministic sequence below)

## Summary

REPRODUCED (the live sequence, 2026-12-15 03:05–03:20, the sidecar :18096 on
/home/evgeny/xdstore-memory):

1. A MemoryEntry save refuses: «concurrent modification one object of class
   XdStorageBTreeNode with id 202» (the commit-time first-committer-wins on the tree
   NODE record — INSIDE the single writer process; no second writer exists on this
   base).
2. Every retry refuses with the id CREEPING: 202 → 203 → 204 → … → 210 (each failed
   attempt consumes/allocates the next node).
3. The poisoning binds to the TREE REGION: the keys landing in the by_slug tree's
   LEFT-EDGE leaf ('a'-'b' slugs) refuse permanently (a fresh key 'aa-…' refuses; the
   same-slug tiny body refuses), while the other regions serve fine ('zz-…' → OK,
   'p…' → OK, 't…' → OK — the note landed as id 924).
4. The first-leaf territory = the TME9 shape («the tree-header/first-leaf shape after
   the growth transactions»).

THE SUSPICION: the failed attempt's rollback does not restore the node's conflict
bookkeeping (the commit-time/stage-time state stays advanced) — every subsequent
mutation of that leaf re-conflicts; the splits at the front creep the node ids.

## Acceptance

- [ ] The minimal deterministic repro (the seed sequence: the day's write history +
      one conflict trigger → the left-edge writes refuse) ported into the suite as
      the red pin.
- [ ] The root cause named (the rollback bookkeeping vs the checkpoint-vs-write
      internal race — the trigger was observed once, the poisoning persists after).
- [ ] The fix: the left-edge writes serve again; the conflict = either impossible
      inside one writer or retryable-transparently; the estate ×3 green.
- [ ] The unblocked writes for the production base /home/evgeny/xdstore-memory (the
      'a'-'b' slug region) — the recovery recipe if the fix needs the folder touch.

Estimate: triage+fix 1–2 sess.

## References

- the F-family: docs/tasks/2.3.0/{37,38,39,40}-*.md (the reported shapes; THIS one =
  the reproduced sibling);
- the TME9 first-leaf record: docs/tasks/2.3.0/07-tme-open-index-gap.md;
- the failure families: the commit-lock convoy / the first-committer-wins revalidation
  (.agents/skills/dbms-developer references/failure-families.md).
