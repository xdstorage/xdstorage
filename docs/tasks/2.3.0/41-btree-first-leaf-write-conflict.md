---
title: "[2.3.0][MVCC-F5][P0] FIXED+MERGED (3e820f84): отравление левого края by_slug-дерева после concurrent-modification отказа — root cause = rollbackFailedCommit оставлял unnamed staged записи locked навсегда; second pass restores; «concurrent modification XdStorageBTreeNode 202..210» больше не повторится"
labels: [2.3.0-train, engine, mvcc, p0, reproduced]
status: done (2026-12-15, 3e820f84 merged to main — the branch fix/mvcc-f5-poisoned-region): THE POISONING FIXED: the root …)
---

> done (2026-12-15, 3e820f84 merged to main — the branch fix/mvcc-f5-poisoned-region): THE POISONING
> FIXED: the root cause of the REGION-BINDING persistence named and patched — the failed commit's
> rollback drove from the collector's committed list and never unlocked the staged records it did
> not name (State.locked + the dead owner = never evicted = the permanent «concurrent modification»
> until the restart). The deadline-aware second pass restores the unnamed staged records; the red
> pin XdStorageRollbackFailedCommitCoverageTest (owner=t-f5-poisoner state=locked → free + the next
> tx serves); the rollback/commit family 30/30. THE FIRST-IN-CHAIN TRIGGER = the same bug in an
> EARLIER failed commit (the base survived many during the incident/restore/re-import burns); the
> full live sequence stays not-reproducible-in-process (the wall ledger stands); the
> DEBUG-recurrence watch = the optional confirmation only. [was: open (2026-12-15 ~03:25 —
> REPRODUCED BY ZCODE LIVE on the production memory base during the board-note save; NOT a reported
> claim — the deterministic sequence below)]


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

- [x] The red pin ported into the suite: XdStorageRollbackFailedCommitCoverageTest —
      the UNIT-level pin of the poisoning mechanism (the two-record tx, the partial
      committed list, the unnamed record locked by the dead tx → the next tx
      refuses/serves). The FULL live sequence stays in-process unreproducible (the
      wall ledger stands — the first-in-chain trigger tx is gone with its log).
- [x] The root cause named AND PATCHED: rollbackFailedCommit iterated the
      COLLECTOR's committed changes only — the workspace-held staged records absent
      from that list were never rollbacked/unlocked; State.locked pins them from the
      eviction forever (the read-your-own-read contract) → every later tx refuses.
      The creep 202→210 = each failed attempt staged MORE locked node records; the
      restart = the cache clear = the heal.
- [x] The fix: the failed commit is retryable-transparently — the second pass
      restores/unlocks EVERY staged record (the kind from the record's own flags:
      the insert = removed, the delete/update = the old record restored), the WARN
      names the unnamed count. The estate ×3 = the gate on the quiet machine.
- [x] The production base: the 'a'-'b' region = ALREADY unblocked (the restart
      healed it on 2026-12-15); the fix needs NO folder touch — the poisoning lived
      in the in-memory cache; the FUTURE failed commits no longer leak the ownership.

Estimate: triage+fix 1–2 sess.

## References

- the F-family: docs/tasks/2.3.0/{37,38,39,40}-*.md (the reported shapes; THIS one =
  the reproduced sibling);
- the TME9 first-leaf record: docs/tasks/2.3.0/07-tme-open-index-gap.md;
- the failure families: the commit-lock convoy / the first-committer-wins revalidation
  (.agents/skills/dbms-developer references/failure-families.md).


## THE REPRO WALL LEDGER (2026-12-15 ~05:00, the night dive — 5 approaches defeated)

The suite-repro hunt (XdStorageMvccF5FirstLeafConflictTest = the instrument, kept green):
1. The plain fresh-open + the left-edge inserts (the seed 120 'n'-region keys, the clean
   close, the reopen) — GREEN (the inserts serve).
2. + the read-only MOUNT reading lazily beside the writer (the live topology: the
   sidecar + the bridge child) — GREEN.
3. + the tiny journal threshold (64KB) so the commit-time folds fire during the
   left-edge phase — GREEN (the first attempt: the payload not attached — incomplete).
4. + the fat payloads attached (the 400-line bodies crossing the threshold) — GREEN.
5. (the earlier session) the coherent FULL rename of the entity — TOO coherent: the
   reads just worked.

THE CONCLUSION: the obvious ingredients (the fresh open, the left-edge splits, the
mount reads, the fold-during-writes) do NOT reproduce the conflict in-process. The
live trigger = the ingredient(s) specific to the production session. THE CANDIDATES
left: (a) the TRUE concurrency window (the async executor task — the checkpoint/the
identifier init — vs the user tx; the suite folds run INSIDE the commit flow, the
production trigger may have been the ASYNC arm); (b) the production tree's exact
history (the 363-note structure, the deletes, the accumulated splits); (c) the first
trigger itself remains unidentified (the poisoning AFTER the first conflict = the
separate mechanism, also unexplained).

THE INSTRUMENTATION PLAN (the next session, with the owner): the production sidecar's
logback to DEBUG (the checkpoint lines = the L-2 INFO lifecycle + the DEBUG folds,
timestamped) — the recurrence catches the actual interleave; plus the targeted reading
of the commit-revalidation path (canBeChangedByTransaction on the node records) vs
the checkpoint thread ownership. THE TEST = KEPT as the guard instrument: the
left-edge inserts after the fresh open = the pinned serving behavior (the regression
net for the eventual fix).
