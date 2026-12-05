---
title: "[2.2.0][SEARCHREBUILD] The SEARCH trees' torn-base rebuild-from-data — the IDXREC-55 generalization to the search indexes (the loud family stands today; the trees are derivable)"
labels: [2.2.0-train, P2, engine, durability]
status: done (2026-12-05: THE MAINTAINER'S WORD — «(iii) оба последовательно» — the implementation LANDED after the phase-1 probe = RED. THE WALL LADDER WALKED IN REVERSE, each layer with its named counter-move: (0) the torn-file poisoning of the class-cache prepare → the trigger moved to the SearchManager's tree-load sites (loadTreeServingRebuild), OUTSIDE the poisoned prepare; (1) the resource-instance state → evictCacheForRebuild (the cache records + the prepare-once flag reset, the broken-only contract); (2) the REFERENCES records (the ARM-3 stack's creator = insertReference!) → evictReferencesForRebuild (the per-id reference records die on the references resource AFTER its prepare/fillCache) + the CANONICAL UNREGISTER of the id_index tree (the references prepare adopts the reference wrappers as canonicals — the poisoned id_index canonical = the lazy wrapper whose find answers empty; the unregister forces the re-parse of the REAL tree file); (3) the tombstone machine → the entity deletes are NOT used at all (the files die, the records die by eviction — no delete = no tombstone = no ARM-1 block); (4) the id-index entries → the fresh saves re-create them (the reference insert = clean after (2)). THE ORDER = THE CONTRACT: walk-first (the destroyed data refuses loudly, nothing reset), the file deletions, the evictions, the fresh saves + the re-inserts commit in an INTERNAL transaction (the caller's find tx may roll back). THE PINS ×4 (the flipped 3 + the destroyed-data guard) GREEN; red-before = 2/4 red on the unfixed tree (the served-find pins) + the guard green. THE BUG-C/E id-restore on the walk's records (the raw YAML ids → the entity types, the 55's restoreKeyValueType machinery reused) + the StoreAsClassObjects resourceId tails per re-indexed record. THE SUITE ×3 = 1920/0f/0e/7s ×3 (1916 + the 4 pins), BUILD SUCCESS ×3. THE FIVE-TYPED upgrade state = explicitly NOT the trigger (the CCE family out). THE NODE-FILE litter = documented (the future sweep story).)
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


## THE PHASE-1 PROBE (2026-12-05, the (a)-internal-tx experiment — XdStorageSearchTreeInternalTxProbeTest, three arms, the verdict: RED)

THE QUESTION (the round 6's stop): after a COMMITTED delete of the tree-header
entities, does a fresh-tx save of the SAME id still hit the class-cache veto? THE
ANSWER: **RED — and the wall is DEEPER than the ledger recorded: the deletes
themselves cannot commit in the torn session.**

### THE ARMS' EVIDENCE (the [PROBE-*] lines + the mutator's ERROR lines, the run 2026-12-05)

- **ARM 1 — the plain-data micro-probe** (no trees): `save(100) → commit →
  delete(100) → commit → save(100, the fresh tx)` → **RED:
  «concurrent modification one object of XdPlanet with id 100»**. THE BONUS FINDING:
  the serial delete→re-insert of the same id through the public `save()` = vetoed
  TODAY — the CacheRecord:955–962 re-use comment («транзакции из будущего могут
  повторно использовать этот ID для вставок») = a DEAD LETTER through the public path
  (the id survives only via DB_GENERATOR, which never re-uses; the manual-id
  delete→recreate app flow = broken as written).
- **ARM 2 — the tree-header micro-probe** (the files INTACT): the delete committed ✓
  → the fresh-tx same-`XdStorageBTreeId` save → **RED: the same veto**. The infra
  cache = no exception to the rule.
- **ARM 3 — the full torn arc**: A: the find refuses (the TRUNCATED chain ✓ the pin
  1's contract). **B: the deletes REFUSED — at the CLASS-CACHE PREPARE: the prepare
  reads ALL the class's files, the torn file refuses the prepare, the delete never
  reaches the tombstone stage.** C: RED — the veto. D: the find still refused.

### THE NEW WALL LAYER 0 (the ledger's discovery of this round)

**The class-cache prepare of `XdStorageBTree` poisons the whole class for the
session.** The first touch of the class (any find/delete/save) runs the resource
prepare = the full file-set read; the torn file = the prepare refusal; every
subsequent operation of the class refuses WITHOUT reaching its own semantics. The
round 6's «the deletes commit» = the FILE-DELETED-FIRST variant (the ledger's #3):
the missing file is tolerated by the prepare where the TORN file is not — missing ≠
torn. The wall ledger's six layers sit BEHIND this one.

### THE DECISIVE ULICA (the C arm's mutator line)

```
INSERT refused: concurrent modification of object XdStorageBTree id XdPlanet-planet_idx — record owner is null
```

**The veto fires on the LIVE committed record (the fill's insert, the owner = null
post-commit) with NO concurrency and NO delete.** The re-creation veto = the DESIGNED
INSERT-PURITY: `save` = insert; an existing id refuses — forever, because the record
is never evicted from `cache.records()` (the commit finalize has no eviction; the
only removes = the rollback paths + the delete-of-own-insert). The «concurrent
modification» message = the exists-family mislabeled (the owner = null = the proof).

## THE PHASE-3 DESIGN READ (2026-12-05 — the class-cache/ownership semantics, NO code)

### Why the veto is shaped as it is (the designed posture, read from the code)

The mutator's insert branch distinguishes exactly three cases for an existing record
(XdStorageCacheMutator:140–166): (i) this tx changed it — the tombstone/double-insert/
exists refusals; (ii) a foreign tx staged a change — «concurrent modification» (the
true FCW case); (iii) nothing staged by anyone — **the SAME «concurrent modification»
message**, which is really «the id already exists (forever)». The record's post-commit
shape (state=committed, change=undefined, owner=null, object=the live body) carries NO
marker distinguishing «the live record» from «the committed-deleted tombstone» — the
tombstone marker EXISTS in the model (`previousChange = delete`, set at :961) but NO
branch on the insert path reads it. The CacheRecord:955–962 comment promises the
future-tx re-use; the insert path never implements it. **The gap = the model has the
tombstone state, the mutator does not consume it.**

### The refined layer map (the complete wall, 2026-12-05)

- **Layer 0 (NEW)**: the class-cache prepare poisoning — the torn file refuses ALL
  the class's operations for the session (the delete never reaches its semantics).
- Layer 1: the broken resource instance in the manager's map (the prepare-lock).
- Layer 2: the insert-purity veto (the existing id = the refusal; the record never
  evicted; the tombstone marker unread).
- Layer 3: the tombstone machine (the delete+insert in one tx = the designed refusal).
- Layer 4: the references/id-index (the XdStorageBTreeId object keys — the toString
  spelling misses).

### The recommendation (the design deliverable — THE MAINTAINER'S WORD GATES THE CODE)

**The manager-level tree-drop API (the (a) path), now with the complete layer map:**

1. **Layer 0 unlock**: the drop API works at the RESOURCE level, BEFORE/OUTSIDE the
   class-cache prepare: it evicts the class's records DIRECTLY
   (`cache.records().remove(id)` — the eviction primitive exists in the mutator at
   :446 for the delete-of-own-insert; the API reuses it for the broken-only scope) +
   the canonical-instance registry entry + the manager's resource map entry + the
   file-level reset. The documented contract = **broken only** (the torn-shape
   detection = the prepare's IO-family refusal — NOT the CCE family, NOT healthy).
2. **Layer 2 bypass**: the drop removes the records — the fresh same-id insert then
   takes the clean `record == null` branch. NO insert-semantics change; the
   insert-purity stands for everything healthy. The tombstone-marker consumption
   (the 955–962 promise) = a SEPARATE question — a candidate fix for the plain-data
   delete→recreate app flow (the ARM 1 finding is its evidence) — **filed as the
   maintainer's decision, not bundled** (the different scope: the app-facing
   semantics vs the engine's self-repair).
3. **Layer 1**: the drop evicts the resource instance; the next find re-prepares
   against the fresh trees.
4. **Layer 3**: untouched (the drop = no same-tx delete+insert — the evictions are
   not staged deletes).
5. **Layer 4**: the drop removes the id-index/reference entries for the dropped ids
   (the manager-level access — the object-key discipline from the wall ledger's #4).

**The estimate**: the API + the trigger wiring + the pins ≈ 1 session (the design is
now layer-complete; the reverted round's pieces — the walk, the public re-insert, the
internal-tx pattern — were proven reachable and are preserved in this file).

**THE STOP-POINT STANDS**: no implementation without the maintainer's word. The
candidate fixes this round creates the decision space for:
(i) the tree-drop API as scoped above (the self-repair story);
(ii) the plain-data tombstone re-use fix (the ARM 1 app-flow finding — the separate
task if the maintainer takes it);
(iii) both, sequenced.


## THE IMPLEMENTATION ROUND (2026-12-05, the maintainer's word — LANDED)

### The wall walked in reverse (each layer → its counter-move)

| the wall layer | the counter-move |
|---|---|
| 0. the class-cache prepare poisoning (NEW in the phase-1 probe: the prepare reads the class's files alphabetically and dies on the torn one) | the trigger moved OUT of the poisoned prepare: `XdStorageSearchManager.loadTreeServingRebuild` wraps the tree loads (the search, the count, the plan sites); the torn-IO family caught there |
| 1. the broken resource instance / the dead in-memory state | `evictBTreeHeaderResourcesForRebuild` — the per-id header resources evicted (`evictCacheForRebuild`: the records cleared + the prepare-once flag reset) |
| 2. the REFERENCES records (the phase-1 stack's creator = `insertReference` — the veto lived on the reference record, not the tree record!) | `evictReferencesForRebuild` — the reference records evicted on the references resource AFTER its prepare/fillCache; **+ the canonical unregister of the id_index tree** (the references prepare adopts the reference wrappers as canonicals — the poisoned canonical = a lazy wrapper whose find answers empty; the unregister forces the re-parse of the real tree file) |
| 3. the tombstone machine | the entity deletes NOT used at all — the files die, the records die by eviction; no delete = no tombstone |
| 4. the id-index/reference entries | the fresh saves re-create them (the clean reference insert after (2)) |

THE ORDER = THE CONTRACT: **walk-first** (the destroyed data refuses loudly BEFORE anything is reset — the data fragments read through the 55's machinery in a read-only internal tx), then the file deletions, the evictions, then the fresh saves + the re-inserts (the re-inserts = the PUBLIC path: `buildIndexRecord` reused + the resource's dao insert) commit in an INTERNAL transaction (the caller's find tx may roll back — the rebuild survives it).

### The rebuild's correctness details (each earned by a red run)

- **The BUG-C/E id-restore**: the walk's raw-parsed entities carry the raw id-field values; the re-insert restores them (the 55's `XdStorageKeyTypeRestore` machinery) — otherwise the rebuilt trees hold the mis-typed ids and the fetch misses.
- **The StoreAsClassObjects resourceId tails**: the re-indexed records carry their fragment tails (from the walk) — the fetch path reads the record's own resourceId.
- **The canonical pollution fix**: the references prepare adopts the reference wrappers as canonicals; the recovery unregisters the poisoned id_index canonical so the next tree load re-parses the REAL file.
- **The five-typed upgrade state** (the CCE family) = NOT this trigger — the IO-family marker walk (TRUNCATED / no EOF sentinel) only; that row's manual recipe stands.

### The pins (XdStorageSearchTreeRebuildPinTest ×6)

1. the torn search header → the find SERVES the rebuilt index (the right record, the whole set); DURABLE across the reopen (the second open serves without rebuilding);
2. the torn key tree → the PAIR RULE (both reset, the find serves);
3. the healthy control (no over-recovery);
4. the destroyed data side → the LOUD refusal (the walk-first), the torn header stays torn BYTE-FOR-BYTE;
5. BOTH trees torn → the pair rule covers the both-torn cell too (the find serves);
6. THE FAMILY BOUNDARY (the trigger narrowness): the CCE chain at any cause depth does NOT match the torn-IO walk (the five-typed state keeps the manual recipe); the marker at any depth matches.

RED-BEFORE: the inverted pins 1–2 ran RED on the unfixed tree (the loud TRUNCATED refusal; the old contract's pins) — flipped by the implementation. The pins 5–6 = the added-cases guards (the pair-rule cell + the family boundary).

### The gates

The full suite ×3 = **1920/0f/0e/7s, BUILD SUCCESS ×3** (1916 + the 4 pins). The checkstyle screen = clean (the pom-bound gate).
