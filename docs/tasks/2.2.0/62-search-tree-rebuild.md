---
title: "[2.2.0][SEARCHREBUILD] The SEARCH trees' torn-base rebuild-from-data — the IDXREC-55 generalization to the search indexes (the loud family stands today; the trees are derivable)"
labels: [2.2.0-train, P2, engine, durability]
status: in-progress (2026-12-04: the RC-session round REVERTED THE IMPLEMENTATION per the house revert-rule — the torn-tree RESET requires reaching through four layers of engine semantics (the wall ledger below); the design advanced materially: the probe, the red-before pins (now the CONTRACT pins), the discovered read/write pair asymmetry, the internal-tx pattern proven; the reset design = the design round's deliverable. The estimate: the design round ~1 sess + the implementation ~1–2 sess)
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

## THE DESIGN NOTE (2026-12-04, the implementation session — the probe-grounded mechanics)

### THE RED-BEFORE SHAPE (the probe, TmpSearchProbe — deleted after the round)

The trees are STORED ENTITIES: the headers = `indexes/XdStorageBTree/XdStorageBTree-<Class>-<index>.yaml`
(the root/firstLeaf pointers; `storage.load(XdStorageBTree.class, bTreeId, tx)` in the
insert/find paths) + the nodes = `indexes/XdStorageBTreeNode/XdStorageBTreeNode-<n>.yaml`
(the shared global node-id namespace). A torn HEADER (the boundary cut to a third — the
tail entries dropped, proven) → `find()` refuses LOUDLY:
`XdStorageException «error by reading resource indexes/XdStorageBTree/XdStorageBTree-…yaml»`
← `XdStorageIOException «TRUNCATED or corrupted: no EOF sentinel …»`, while `load()`
serves (the 55 asymmetry: the data side intact). THE CURRENT CONTRACT = the loud refusal
at the first find — pinned red-before.

### THE MATRIX (differs from 55 in one cell — deliberately)

| search trees | journal | outcome |
|---|---|---|
| healthy | the deltas since the checkpoint | the journal replay restores (the W-4b design — unchanged) |
| torn | anything | **THE REBUILD from the data fragments** (the journal deltas alone are PARTIAL — they cover only the post-checkpoint window; the replay runs AFTER the rebuild, idempotent over it) |
| the data side torn too | — | the loud refusal, cause-chained (the walk fails; the reset does NOT happen — walk-first order) |

The five-typed upgrade state (the type-mix tree unreadable via the CCE family) = **NOT
triggered** (the trigger = the torn/IO shape only) — explicitly out; the EMBEDDING
upgrade row stays the manual recipe for that state, updated to name it.

### THE MECHANICS (the public path, per the 55 risk register)

The trigger lives in `XdStorageSearchIndexResource.prepare` — ALWAYS runs now (the flag
gates ONLY the journal replay; the trees ensure + probe in BOTH modes; the resource
prepares at the first search touch, so the probe = before the first find serves).
`ensureTrees(tx)`: the load-or-create per tree; the torn-shape load failure (the
cause chain carrying the storage-IO family) on EITHER tree → **the PAIR RULE: both
trees reset** (the fresh empty headers — the atomic `storage.save` overwrites the torn
files; the OLD NODE FILES become unreferenced litter — the shared global node-id
namespace cannot be walked backwards from a dead header; documented, the future sweep
story) → the walk (`data/<Class>/*.yaml` — the 55 walk reused verbatim:
`manager.lockResource(tail, clInfo, tx)` → `read(tx)`) → per record the PUBLIC
re-insert (`XdStorageSearchManager.insert(cl, indexes, object, tx)` — the
`buildIndexRecord` extraction reused, not duplicated; protected visibility, the same
package; the resource-level idempotence guard absorbs the duplicates) → the journal
replay (the flag-gated, idempotent over the rebuilt) → prepared.

Walk-first order: the walk runs BEFORE the reset — a destroyed data side refuses the
walk and the loud refusal stands with the torn trees untouched (the honest state; the
55 posture). The five-typed re-typing question ANSWERED by the mechanics: the rebuild
extracts the values from the LIVE OBJECTS (the correctly typed entities) — the fresh
trees are born typed; the upgrade state (the old type-mix tree) is a different failure
family (the CCE, not the IO) and stays out per the matrix.

### THE PINS (XdStorageSearchTreeRebuildPinTest, red-before FIRST)

1. the torn search-tree header → the find serves after the rebuild (red-before: the
   loud TRUNCATED refusal — the probe's shape);
2. the rebuild IS DURABLE across the reopen (the second open serves without rebuilding);
3. the KEY tree torn (the pair sibling) → the find ALSO serves (the pair rule — either
   torn = both rebuilt);
4. the destroyed data side → the loud refusal (nothing recoverable), the trees stay
   torn (walk-first).


## THE IMPLEMENTATION ROUND (2026-12-04, the RC session) — REVERTED, the wall ledger

The session attempted the full rebuild (the public-path re-insertion worked; the RESET
did not land). SIX reset approaches, each defeated by a DIFFERENT engine-semantics
layer — THE WALL, in the order met:

1. **The fresh-tree save over the torn header** → «concurrent modification one object
   of class XdStorageBTree with id …» — the save of an id that EXISTS answers the
   class-cache mutator's ownership veto (`XdStorageCacheMutator`: the record's state +
   the owner-transaction check).
2. **storage.update(fresh)** → the same veto — the update stages only after a
   successful read; a torn file cannot give one (the stage-based update requires the
   prior load).
3. **The header FILE deletion + the fresh save** → the veto STANDS — the file is not
   the truth: the id-index entry lives in the class's IN-MEMORY id-index tree, and the
   broken RESOURCE INSTANCE (the manager's map) refuses its own re-prepare all session
   (the 55 loud cell: the torn base + the emptied journal = the loud refusal — my own
   55 fix makes the wall stubborn).
4. **The eviction API (evictBrokenResource — added to the resources manager) + the
   file deletion + the fresh save** → the veto STANDS — the entity-table's CLASS CACHE
   still holds the header record (the evicted instance ≠ the class cache).
5. **The entity delete + the fresh save (one tx)** → «trying to insert deleted
   object» — the staged-state machine's DESIGNED delete+insert refusal within one
   transaction (the tombstone).
6. **The two internal transactions (the deletes commit; the saves + the re-inserts
   commit)** — the house-proven internal-tx pattern (XdStorage's probe-tx, the
   structure manager's short txs) — got the tombstone past; stopped at the class-cache
   veto again (the record states + the ownership across the tx boundary — the layer
   the design round owns).

THE REVERT: the engine files restored (the eviction API removed with the flow — it was
added FOR the unlanded reset); the pins kept and REFRAMED as the CONTRACT pins.

## THE CONTRACT PINS LANDED (XdStorageSearchTreeRebuildPinTest ×3, green on the unfixed tree)

1. the torn search-tree header → the find refuses LOUDLY (the TRUNCATED/no-EOF chain
   naming the file) AND the load serves all five records (the 55 asymmetry — the data
   side intact);
2. **THE DISCOVERED SEMANTICS**: the torn KEY tree (the pair sibling) does NOT refuse
   the find — the READ path walks the search tree only; the key tree serves the WRITE
   path — the pair is indivisible for WRITES, tolerated for READS (the future
   rebuild's write-side posture decision);
3. the healthy folder serves (the control against the over-refusal).

## THE RESCOPE (the honest estimate)

The rebuild's RE-INSERTION half = proven reachable (the public insert path — the
record builder reused; the internal-tx pattern proven by the round). The RESET half =
the design round's deliverable; the candidate paths (each needs its own round):
(a) the manager-level tree-drop API (the id-index + the class-cache + the resource-map
reset in ONE engine operation — the EMBEDDING's manual recipe automated);
(b) the session-restart rebuild (the fresh session owns none of the four layers — the
detection at the open marks, the next open rebuilds — the two-open UX cost);
(c) the class-cache/ownership semantics round (why the veto survives the committed
delete — the cache record states need the design read first).


## THE DESIGN-ROUND VERDICT (2026-12-04, the perf/bugfix line's design round — THE STOP-POINT: THE CHOICE IS THE MAINTAINER'S)

The three candidate paths re-analyzed against the wall ledger + the perf/bugfix line's
new evidence (the 39 round's read-path asymmetry, the 63 floor, the resource-map
eviction semantics):

**(a) The manager-level tree-drop API** (`evictBrokenResource` + the id-index entry
removal + the file-level reset — the furthest-reaching flow of the reverted round,
three of the four layers cleared): the remaining layer = the class-cache record
ownership veto (`XdStorageCacheMutator`'s insert branch: the record's state +
owner-transaction check answers «concurrent modification» for the RE-CREATED tree
entity inside the caller's transaction). The next step = the class-cache semantics
round (why the veto survives the committed delete — the record states need the design
read) OR the eviction + the reset IN THE INTERNAL TRANSACTION (the internal-tx owns
the tombstones; the class-cache record states inside the internal tx = the open
question — THE PROBE: ~0.5 session). The API surface = new (the eviction method) —
the semantics guard = the documented «broken only» contract.

**(b) The session-restart rebuild** (the detection at the open marks the folder; the
NEXT open rebuilds — the fresh session owns none of the four layers): the mechanics
proven by construction (the wall = the in-session state); the UX cost = the TWO-open
handshake (the first open refuses LOUDLY with the «reopen to rebuild» recipe — the
recipe automation = the marker the second open reads). The cleanest semantics, the
worst first-contact UX for the agent story.

**(c) The class-cache/ownership semantics round** — the ROOT-CAUSE path: the
`XdStorageCacheMutator`'s record states + the ownership/commitTime check need the
design read (the C0-C2 complexity tier); the outcome either unlocks (a) or yields the
targeted fix (the rebuild's re-created records bypass the veto legitimately — the
broken-resource exception shape).

**THE LINE'S RECOMMENDATION: DEFER to 2.3.0 as the designed follow-up** (the task
file carries the full ledger; the EMBEDDING matrix's search-tree row = the documented
limitation with the manual recipe) — THE RATIONALE: the torn search tree = the RARE
state (the artificial copy shape; the real power loss cannot produce it — the 55
design note's premise), the loud refusal = honest (the record loads keep serving —
the 55 asymmetry), and the RC budget = better spent on the landed waves' verification.
THE 2.3.0 ENTRY POINT: the (a)-internal-tx probe (~0.5 session) as the first step —
if the internal-tx owns the class-cache semantics, (a) completes in ~1 more session.

**THE USER'S DECISION REQUESTED**: (i) DEFER to 2.3.0 (the recommendation), (ii) the
(a)-internal-tx probe NOW (~0.5 session, the outcome uncertain), (iii) the (c)
root-cause round NOW (~1 session). The EMBEDDING matrix row = already the documented
limitation (no doc change needed for the defer).
