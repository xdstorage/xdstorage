---
title: "[2.2.0][IDXREC] The INDEX resources have no torn-base recovery — a power loss at the wrong moment leaves the folder's id-index unopenable"
labels: [2.2.0-train, P2, engine, durability]
status: done (2026-12-04: the rebuild-from-data LANDED by the maintainer's word («правим и доделываем все новые находки»); the pins flipped; the FLAKY row closed; **the search trees follow-up CLOSED 2026-12-05 (task 62 SEARCHREBUILD: the torn-IO trigger rebuilds the pair from the data fragments at the first find — see docs/tasks/2.2.0/62-search-tree-rebuild.md)**)
---

## Summary

The torn-base-over-journal recovery (READSNAP, task 22) covers the **DATA resources
only**. The **INDEX resources** (the id-index and the search trees) have the same
journal-over-base machinery — but a torn BASE file refuses loudly by design today (the
S-1 posture: the index journals replay only over a readable base). Proven by the W1
journal test's while-open copy shape: the crash proxy catches `indexes/<Class>/index.yaml`
mid-write → the torn base → the reopen refuses. **A power loss at that moment = the
folder's id-index unopenable until a manual repair** — the data survives, the index does
not, and the agent/app story (the self-service recovery) breaks exactly where task 19's
recipes point.

## Why

- The asymmetry is accidental, not designed: the READSNAP recovery was built on the
  data path (the torn-base + the intact journal = replay and win) and the index path
  inherited only the loud refusal.
- The scenario is the RECOVERY story's core cell: «power loss mid-write → reopen» —
  the exactly-proven test shape (the W1 torn-tail family; the local 4/4 red,
  branch-independent).
- The agent-line sharpened the stake: the recovery recipe (task 19) promises the
  self-service path; «delete indexes/<Class>/ and rebuild» is the current manual
  recipe — automatable by the engine itself.

## Scope

1. The design note (thin): the recovery semantics for the index resources — the
   torn base + the intact journal = the same replay the data side does (the index
   journals replay the upsert/delete stream; the base carries the materialized tree);
   the torn base + the missing/short journal = the REBUILD-from-data story (the
   id-index is derivable from the data fragments — the BUG-E restoration machinery
   exists; verify the search trees' derivability separately); the loud refusal stays
   only for «nothing recoverable» (the task-06 posture).
2. The implementation on the index resources' open path (the READSNAP machinery
   generalized); the S-1 refusal narrows to the truly-unrecoverable state.
3. The pins: the W1 torn-tail shape flips to the recovery (the test's premise
   «the copy replays clean» becomes true for the INDEX path — the FLAKY row closes);
   the rebuild-from-data pin; the nothing-recoverable loud pin.
4. The task-19 recipe updated (the index case automated); the FLAKY row closed.
5. The docs: EMBEDDING's recovery matrix cell.

## Out of scope

The search-tree rebuild question if the derivability fails (the design note records
it and spins); the data-resource recovery (task 22 owns it — landed); the binary
format (FP-9, parked).

## Acceptance criteria

- [x] The design note with the recovery matrix (torn base × journal states × the outcome) — below.
- [x] The W1 torn-tail shape green through the RECOVERY (red-before: the loud refusal —
      pinned 2026-12-03, flipped 2026-12-04).
- [x] The rebuild-from-data pin green; the nothing-recoverable state still loud.
- [x] The FLAKY row closed; EMBEDDING's matrix updated (the task-19 recipe = the
      open-path recovery needs no recipe step — the folder opens repaired; the verify's
      index findings unchanged).
- [x] The full suite ×3 green (the Maven lines).

Estimate: ~1–2 sessions.

## References

- The finding: 74a098e (the FLAKY row + task 19's tail), the W1 test shape.
- Task 22 READSNAP (the data-side recovery machinery to generalize).
- Task 19 recovery-recipe (the consumer of the automated case).
- The task-23 matrix family (the recovery scenarios).

## THE DESIGN NOTE (2026-12-03 — the investigation corrected the premise; the rebuild = the maintainer's word)

### THE PREMISE CORRECTION (the verification first)

**The REAL power loss cannot tear the index base.** The index bases write through
`XdStorageAtomicFile.writeReplacing` — the temp file + the ATOMIC rename: a power loss
leaves the OLD complete base or the NEW complete base; the partial temp is `.tmp` litter
(the next open sweeps it). THE W1 SHAPE (the while-open copy catching
`indexes/<Class>/index.yaml` mid-write) is the ARTIFICIAL artifact — the copy walks the
folder during the write window and snapshots a non-atomic half-file. The real
power-loss flow is already safe for the index bases.

**What the torn index base IS then:** the corrupted-by-other-means state (the hand-made
copies — the W1/golden-fixture family, the agent workflows copying live folders against
the documented contract, the partial restores). The recovery's value = the SELF-SERVICE
story (the agent/app repairs without the manual recipe) — still real, but the urgency
reframed: not "the power loss breaks the folder" but "the broken copy is repairable".

### THE RECOVERY MATRIX

| torn base × journal state | outcome |
|---|---|
| btree id-index torn + NO journal (the full-rewrite resource — the W1 shape, BenchmarkEntity = the default BTree) | **THE REBUILD from the data fragments**: walk `data/<Class>/*.yaml`, each record's id + its fragment file = the tree pairs (THE FRAGMENT FILES ARE THE TRUTH — no packing re-derivation needed: the records live where they live); the torn base + the node files deleted; the fresh tree inserted per record |
| hash id-index torn + the W4a journal intact | **THE JOURNAL REPLAY** (the READSNAP pattern — the hash resource HAS the journal; the base failure tolerated, the replay restores, the refusal re-thrown when the journal carries nothing) |
| search tree torn + the search journal intact (the flag on) | the journal replay (the same pattern; the search trees are derivable from the data records regardless) |
| nothing recoverable | the loud refusal stays (the task-06 posture; the recipe points at the restore) |

### THE IMPLEMENTATION PLAN (the next session, after the maintainer's word)

The rebuild-on-open CHANGES THE DEFAULT (the loud refusal → the rebuild) — per the
house rule that default change = the maintainer's word, so this session lands the
design + the pins pinning the CURRENT contract (the red-before preserved), and the
implementation follows the word. The rebuild mechanics: the fragment-files-are-the-truth
walk (the insight above removes the packing re-derivation complexity the estimate
feared); the tree-internals surgery (the fresh head + the leaf construction vs the
public-insert path) = the risk register item — the public-insert path preferred.

### THE PINS LANDED THIS SESSION (the current contract, red-before for the future flip)

`XdStorageIndexRecoveryGapPinTest`: (1) the W1 shape (the truncated id-index base) →
the open refuses LOUDLY naming the truncation — the CURRENT contract pinned as the
red-before for the future rebuild; (2) THE ASYMMETRY pin: the data resource reads fine
while the index refuses (the data survives, the index does not — the task's core
statement, pinned).

## THE PINS + THE REFINED MATRIX (2026-12-03, the pins session — XdStorageIndexRecoveryGapPinTest 3/3)

**THE CRAFT CORRECTIONS (the shapes are subtler than the filing):**
1. **The while-open copy = the JOURNALS-ONLY artifact** — the index BASE is not written
   before the checkpoint (the W1 test itself asserts it for the data file; the index
   side mirrors it). The while-open copy carries `data/<Class>/journal/index-journal.yaml`
   — **and the pre-existing journal replay ALREADY restores the index from it** (the
   pin: the journals-only copy serves both records — green on the main tree too). THE
   while-open power-loss shape is COVERED — the filing's headline scenario was already
   safe.
2. **THE REAL GAP = the checkpointed torn base + the checkpoint-emptied journal**: the
   clean shutdown checkpoints (the bases written, the journals emptied) — then ANY
   corruption of the index base (the partial copy, the disk fault, the hand edit) has
   NOTHING to replay: the boundary cut parses as an EMPTY tree (the records VANISH
   silently — the quiet wrong-result class!), the mid-sentinel cut refuses loudly.
   The rebuild-from-data (the fragment-files-are-the-truth design above) is the fix —
   **the default change (the refusal → the rebuild) = the maintainer's word, per the
   house rule.**
3. BenchmarkEntity = **the HASH index** (the default index type; the W4a journal) —
   the earlier "the btree = the no-journal rebuild case" framing corrected: the hash
   and the btree id-indexes both need the rebuild for the checkpointed-torn cell.

**THE PINS (XdStorageIndexRecoveryGapPinTest 3/3):** the journals-only replay guard
(both records serve — never degrade); the checkpointed mid-sentinel torn base = the
loud refusal (the current contract, the red-before for the rebuild); the boundary cut =
the data fragments carry both records (the rebuild source exists — the asymmetry data).

**THE FLAKY ROW**: stays open until the rebuild lands (the boundary-cut quiet vanish =
the silent wrong-result class the rebuild closes; the mid-sentinel loud = the current
contract).


## THE IMPLEMENTATION LANDED (2026-12-04 — the maintainer's word; the commit «AGELIFE-57 FIX #3 + IDXREC 55»)

**THE SCOPE NOTE (honest):** the rebuild covers the ID-INDEX (the hash resource — the
index EVERY entity depends on for its loads). The search trees are DERIVABLE from the
data records (the indexed field values extract from the same fragments) but their
rebuild = a separate machinery (the field extraction + the tree insert path + the
key-tree pairing) — **FILED AS task 62 SEARCHREBUILD**
([62](62-search-tree-rebuild.md)), not silently dropped. The search journal
replay (the flag on) already covers the while-open shapes for the trees.

**THE IMPLEMENTATION (XdStorageHashIndexResource.prepare → rebuildFromDataFragments):**
the torn base + the journal replay = 0 → the rebuild: walk `data/<Class>/*.yaml`, read
each fragment THROUGH THE ENGINE'S OWN DATA-RESOURCE MACHINERY
(`manager.lockResource(tail, clInfo, tx)` → `read(tx)`) — so the data side's OWN
torn-base recovery applies first, and a destroyed data side refuses the rebuild loudly
instead of producing a silently partial index; every record's id → the fragment's
storage-relative tail (the exact recorded resourceId spelling, PORTREL); the entries
stage through the normal cache insert → the transaction's commit journals them — THE
REBUILD IS DURABLE (pinned: the second reopen serves without rebuilding).

**THE PIN MATRIX (XdStorageIndexRecoveryGapPinTest ×5, all green):**
1. the journals-only copy (W1) → the journal replay restores (the regression guard);
2. the checkpointed torn base (mid-sentinel) + the emptied journal → THE REBUILD serves
   both records (RED-BEFORE 2026-12-03: the loud refusal — flipped same-day as the
   word landed);
3. the rebuild IS DURABLE: the boundary-torn base (the truncation PROVEN to drop the
   tail record — a cut keeping both records would make the pins vacuous) → the rebuild
   → the SECOND reopen serves;
4. the asymmetry pin: the data fragments survive the index damage (the rebuild source
   exists);
5. the data side destroyed too → the LOUD refusal («cannot rebuild from the data
   fragments»), cause-chained — the task-06 posture stands where truly nothing is
   recoverable.

**THE REFUSAL NARROWING (the matrix cell the old contract got WRONG):** the torn
index base of a class that never held records (the empty data dir) now rebuilds to
the HEALTHY EMPTY index — the old contract refused loudly a folder whose class had no
records at all.

**THE CORRECTED PREMISE STANDS:** the real power loss cannot tear the index base (the
atomic replace); the rebuild's value = the SELF-SERVICE repair of the broken copies —
the agent story: a corrupted folder opens repaired, no manual «delete indexes/».
