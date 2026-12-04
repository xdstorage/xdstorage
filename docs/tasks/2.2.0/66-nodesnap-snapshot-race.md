---
title: "[2.2.0][NODESNAP] The commit-phase snapshot race on the live B+tree node lists — the R-43 monitor discipline restored at every iterator mutation + the cloner"
labels: [2.2.0-train, P1, engine, concurrency]
status: done (2026-12-05: the CI red (run 128128350679, gate leg) reproduced 1/12 locally, A/B-proven PRE-EXISTING on main (3/12 — since the FKWRITE-21 leafscan round); the mechanism proven to the frame: the iterator-based node-list mutations (the leafscan insert cursor `keyIt.add`, the split transfers' and the deletes' `iterator.remove()`) mutate the RAW LinkedList WITHOUT the wrapper monitor, breaking the reader snapshots taken under it — the commit-phase YAML dump (`writeCollectionInline`) AND the MVCC cloner (`cloneCollection`, unmonitored even before); the fix = the monitor wrapped at ALL 14 iterator mutation sites (insert ×2, splits ×2, deletes ×2 blocks) + the cloner snapshot under the collection's monitor (the R-43 mirror); the pins `XdStorageNodeListSnapshotRacePinTest` ×3 RED-BEFORE (96 AIOOBE crashes in the dump leg, 1 in the split leg, the cloner leg red) → GREEN; the storm ×12 pre-fix 1/12 → post-fix 0/12; the writeattr branch (the CI red's tree) exonerated by the A/B)
---

## Summary

The 2.2.0 CI run 128128350679 reddened the gate leg
(`XdStorageNestedTransactionIsolationStressTest.testMVCC_ParallelNestedTransactions_
ShouldMaintainACID:191`, 1907/1f/0e/7s) while windows (1907/0f/0e/10s), jdk21
(1907/0f/0e/7s) and agent-lifecycle (ALL PHASES GREEN at `81b1fd2`) passed. The gate
log carries no worker stacks (the workflow tails only the last 100 maven lines), so the
triage went local: the 2-core-pinned hammer reproduced 1/12 with the full stack:

```
ArrayIndexOutOfBoundsException: Index 126 out of bounds for length 126
  at LinkedList.toArray → SynchronizedCollection.toArray
  at XdStorageYamlBlockContainersWriter.writeCollectionInline(:132)
  ... XdStorageResource.performFirstPhaseCommit → indexes/XdStorageBTreeNode/XdStorageBTreeNode-140.yaml
```

## The defect (proven to the frame)

- **The R-43 contract** (the node-list design since the CME round): the node lists
  (keys/objects/children) = `Collections.synchronizedList` wrappers; the SERIALIZER
  snapshots under the list monitor; every mutation must hold the same monitor so the
  snapshot is atomic.
- **The mutation-side violation (introduced by the FKWRITE-21 leafscan round, merged to
  main before this CI run):** the leafscan rewrite replaced the monitored
  `getKeys().add(index, key)` with the O(N) raw-iterator cursor — `keyIt.previous();
  keyIt.add(key)` mutates the RAW LinkedList without the monitor. The same violation
  lives in the split transfers (`keyListIterator.remove()` ×3 per split, two split
  variants) and the deletes (`deleteFromThisNode`, `deletePairFromThisNode`) — all
  pre-existing iterator paths that the R-43 snapshot discipline never covered.
- **The reader-side gap (pre-existing beyond the leafscan):** the MVCC cloner
  (`XdStorageCollectionCloner.cloneCollection:76`) walked `src.toArray(new Object[0])`
  with NO monitor at all — it raced even the pre-leafscan monitored adds (the plausible
  shape of the unexamined 2026-11-27 FLAKY red).
- **Why the node lock does not help:** the commit-phase dump and the cloner take NO node
  lock (R-27: the infra records skip the latch — the mutations are serialized among
  THEMSELVES by the node write lock, but a commit of an EARLIER mutator's transaction
  dumps the live node while a LATER mutator inserts). The list monitor is the ONLY
  dump-vs-mutation guard — and the iterator ops bypassed it.
- **The attribution:** the A/B on main (`981b835`, the same 2-core-pinned hammer) reddened
  3/12 with the identical stack — pre-existing on main; the CI run's tree
  (feature/2.2.0-writeattr-coldlock, whose only source diff = the emitter indent cache +
  the escape fast-path, per-write emitter instances, thread-safe by construction) is
  exonerated. The 2-vCPU runner descheduling widens the window (the storm's shape).

## The fix (one commit)

1. **The mutation sites (14 wraps):** every iterator mutation of the node lists now holds
   the list monitor — the leafscan insert cursor (`keyIt.add`/`objIt.add` ×2 pairs), both
   split transfer loops (`keyListIterator.remove()`/`objectListIterator.remove()` +
   the separator take-out), both delete paths. The monitor holds are tight (per-op); the
   lock order (node write lock → list monitor; the readers take ONLY the list monitor)
   stays acyclic — no new deadlock surface.
2. **The cloner:** `synchronized (src) { src.toArray(new Object[0]) }` — the R-43 mirror
   for the second snapshot reader; harmless for the plain user lists (the monitor nobody
   else takes).
3. **The torn-snapshot class closed too:** the iterator removes SHRINK the list mid-walk —
   the walk then ends early and emits the silent null tail (the torn node file, the
   reader-visible keys/objects divergence). The same monitor wraps exclude both the grow
   (AIOOBE) and the shrink (null tails) shapes.

## The pins

`XdStorageNodeListSnapshotRacePinTest` (io.github.xdstorage.btree) — the collision-dense
race harness, the REAL engine insert path against the EXACT reader idioms, bounded
join-based loops:

- `dumpVsInsert` — the writeCollectionInline snapshot idiom vs the leafscan inserts
  (descending payloads force every insert into the `keyIt.add` path): pre-fix **96 AIOOBE
  crashes** in one run → post-fix 0.
- `clonerVsInsert` — the real cloner vs the same storm: pre-fix red → post-fix 0.
- `dumpVsSplit` — the root snapshot vs the real splits (t=8, descending keys): pre-fix
  1 AIOOBE → post-fix 0; the parity net (all payloads present, sorted) holds in every leg.

RED-BEFORE: the surgical stash of the two fix files → the pins 3/3 red → restored →
3/3 green.

## The evidence

- The pre-fix storm ×12 (2-core pin): 1/12 red (run-2, the CI-identical stack).
- The main A/B ×12: 3/12 red (runs 3/8/10 — runs 3 and 10 = the same node-file dump
  shape, run 8 = the cloner shape ×2).
- The post-fix storm ×12: 0/12 (docs/perf evidence: this file + FLAKY).
- The flake economics: the CI exposure ≈ one red per several full-gate runs on the
  2-vCPU runners; the fix removes the class, not the instance.

## The scope notes

- The incremental readers of the node lists (the descent/walk `get(i)`/iterator reads)
  stay on the tolerated-retry families (the CME/stale-descent signals) — unchanged by
  this fix; the fix covers the SNAPSHOT class (the array-fill readers that crash).
- `lockedNodes` (the raw lock-bookkeeping list) is not serialized — out of scope.
- The writeattr round (64) and its indent cache are unrelated — cleared by the A/B.
