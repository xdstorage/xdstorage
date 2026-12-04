---
title: "[2.2.0][SEARCHREBUILD] The SEARCH trees' torn-base rebuild-from-data — the IDXREC-55 generalization to the search indexes (the loud family stands today; the trees are derivable)"
labels: [2.2.0-train, P2, engine, durability]
status: open (2026-12-04: filed from the IDXREC-55 closing round — the ID-INDEX rebuild landed; the search trees stayed the loud family BY SCOPE, recorded as the follow-up; the derivability is known, the machinery is missing)
---

## Summary

The IDXREC-55 rebuild-from-data (landed 2026-12-04) covers the **ID-INDEX only** (the
hash resource every entity's loads depend on). The **SEARCH indexes** (the B+tree pair
per index: the search tree keyed by the field value + the key tree keyed by the id)
keep the loud refusal on a torn base — the EMBEDDING power-loss matrix's row: «a SEARCH
tree torn … fails loudly at open/use». The trees ARE derivable from the data fragments
(the indexed field values extract from the same records the id-index rebuild reads) —
the 55 design note recorded this and cut the scope; this task owns the generalization.

## Why

- The recovery story's promise (the agent's self-service repair) is now TRUE for the
  record loads but FALSE for the search finds: a folder with a damaged search index
  opens and serves `load()`s while every `find()` over that index refuses — the
  half-repaired state is the wrongest possible agent story.
- The machinery is 80% shared: the 55 rebuild walks the data fragments through the
  engine's own data-resource machinery; the search rebuild adds the field-value
  extraction and the re-insertion through the trees' PUBLIC insert path.
- The upgrade limitation rides the same machinery: the EMBEDDING upgrade matrix
  records that an index over the five typed fields leaves an UNREADABLE search tree
  that `executeStructureUpdate` does not repair («remove the two tree files; the index
  answers empty from then on»). The rebuild-from-data would repair that state too —
  one design decision covers both.

## Scope

1. The design note (thin): the derivability per field type (the five-typed-index
   question — the type mix that broke the upgrade's tree — can the re-extraction
   re-type safely?); the rebuild trigger shape (the 55 pattern: the torn base + the
   journal carrying nothing → the rebuild); the public-insert path vs the
   tree-internals surgery (55's risk register: the public path preferred — the
   2.2.0/51-era leaf-walk discipline says the internals bite back).
2. The implementation on the search-index resource's open path: the torn base + the
   replay carrying nothing → the rebuild: walk `data/<Class>/` (the 55 walk reused),
   extract the indexed field values per record (the type restoration via the BUG-C/E
   machinery), re-insert through the public insert path; the durable staging (the
   journaling the same way the normal inserts stage).
3. The pins (the 55 family's shape): the torn search tree + the emptied journal → the
   rebuild serves `find()`; the rebuild IS DURABLE across the reopen; the destroyed
   data side → the loud refusal (cause-chained); the both-trees-pair question (the
   search tree and the key tree rebuild TOGETHER — a half pair must not serve).
4. The upgrade-limitation decision: the five-typed index state repaired by the rebuild
   or explicitly out (the EMBEDDING upgrade row updated either way).
5. The EMBEDDING power-loss matrix row flips (the loud family → the repaired row); the
   task-55 file's follow-up note closes.

## Out of scope

The id-index rebuild (55 owns it — landed); the data-resource recovery (task 22);
the multi-index consistency ordering beyond the pair rule; the FK resources (their
rebuild = a separate question if it ever fails open — the FK trees carry no
independent data today).

## Acceptance criteria

- [ ] The design note with the per-type derivability table and the five-typed decision.
- [ ] The torn search tree + the emptied journal → `find()` serves (red-before: the
      loud refusal — the current contract pinned first).
- [ ] The rebuild durable across the reopen; the destroyed data → the loud refusal;
      the pair rule pinned (no half-pair serving).
- [ ] The EMBEDDING matrix row flipped; the upgrade row decided; the 55 follow-up
      note closed.
- [ ] The full suite ×3 green (the Maven lines).

Estimate: ~1–2 sessions (the walk and the staging are the 55 machinery; the new work =
the field extraction + the insert-path re-entry + the pair rule).

## References

- Task 55 IDXREC (the landed id-index rebuild; the walk, the staging, the pin shapes —
  the direct template).
- The EMBEDDING power-loss matrix (the search-tree row — flips here) and the upgrade
  matrix (the five-typed limitation — decided here).
- Task 51-era leaf-walk discipline (the keyed descent's materialization lesson — why
  the public-insert path is preferred over the tree surgery).
- The BUG-C/E key-type restore machinery (the field-value re-typing on the read path).
