---
title: "[2.4.0][ENGINE] W-4b completion: the search-index journal flip — the index-tx FCW conflicts"
labels: [2.4.0-train, engine, search, W-4b, durability]
status: ✅ DONE (2027-01-01) — the blocker = fixed (the reload-aware creation in the prepare), the journal = ON (the flipped default), the crash pin = green on the real SIGKILL shape, the senior-java live = the write → kill -9 → restart → the by_slug FOUND, and the C3 ritual = complete: the ecosystem-level soak N=20 = 20/20 cycles passed, the inspect parity = ok (the task 17's harness, on the restored-from-snapshot copy, the fresh jar with the failed-tx index atomicity fix)
---

## The goal

Flip the search-index journal ON (the W-4b machinery = fully implemented: the
journal writes per insert/update/delete, the replay-at-prepare, the
size-threshold checkpoint) — and close THE VANISHED-WRITE CLASS: the search
index inserts = lost on the writer death (the in-memory only today; the
senior-java live finding: the writes ok:true → the by_slug misses after the
restarts; the rebuild-index = the interim remedy).

## The blocker (the task 17 C3 flip attempt, 2cc08118)

With `searchIndexJournalWrites = true` the index inserts = **the
XdStorageBTree FCW conflicts between the transactions**: «concurrent
modification one object of class io.github.xdstorage.btree.XdStorageBTree
with id <X>-key_<index>» — **19 errors across 8 suites** (the child-join
matrix, the deferred-save, the search coverage, the W2 reopen, the journal
naming, the guide examples, the derived-registry pin...). The flip reverted
honestly (the config comment = the blocker recorded; the flip pin =
@Disabled with the exact reason).

## The repro

One line: `XdStorageConfig.Builder.searchIndexJournalWrites(true)` + any
save of a search-indexed entity with ≥ 2 index-bearing writes across the
transactions. The pin (ready): `XdStorageSearchIndexJournalFlipPinTest`
(the writes → the crash reopen → the by_slug seeks; gated until this task).

## The analysis (the hypotheses, not bisected)

The insert path = `storage.load(XdStorageBTree.class, treeId, tx)` per
insert (the tx-scoped load of the WHOLE-TREE object) + the mutations + the
commit = the tree resource = persisted WHOLE per commit. The SECOND tx with
the insert = the tree = modified AGAIN → the commit gate = the FCW vs the
first tx's tree state — the same-object optimistic veto. THE SHAPE: the
search index = one WHOLE-tree object written by EVERY index-bearing
transaction = the collision is structural.

## The fix directions (the candidates)

1. **THE JOURNAL-FIRST SEEK** (the W-4b's original spirit): the insert = the
   journal ONLY (no BTree write at all); the seek = the tree + the journal
   applied in-memory (the fold = the journal absorbed into the tree at the
   checkpoint). The BTree writes = the checkpoint-time only. The FCW =
   impossible (no per-tx tree writes); the crash-safety = the journal
   replay ✓ (the W-4b machinery = already there).
2. **THE PER-INSERT BATCH COMMIT**: each index insert = its own micro-tx
   (the tree = the one mutation per commit = the FCW-free; the write
   amplification = the tree rewrite per insert — the size tradeoff).
3. **THE TX-MERGE**: the BTree resources = excluded from the FCW (the
   merge = the id-keyed entries = the commutative inserts) = the deepest
   but the cleanest long-term.

The owner's direction = the eager fold (the insert = the tree + the
journal); the candidates 1–3 = the implementations of it in ascending
depth.

## The acceptance

- [x] The journal ON (the flipped default) + the FULL engine suite green —
      2366/0/0/16 (the first flip run = 19 errors = THE BLOCKER; the fix =
      the reload-aware creation; the re-run = clean).
- [x] The flip pin = GREEN on the REAL SIGKILL shape — the pin redesign: the
      in-JVM reopen = impossible (the same-JVM lock registry), the REAL
      fixture = the spawned child (the saves → SIGKILL → the reopen): the
      by_slug seeks answer (XdStorageSearchIndexCrashPinTest).
- [x] The senior-java live verification: the write (the id 401) → kill -9 →
      the restart → the by_slug FOUND ✓; the search-index journal = populated
      (indexes/DocumentEntry/journal/).
- [ ] The soak N=20 = the task 17 C3's harness (the ritual after the core).
      **⚠ THE SOAK REVEALED THE LAYERED STATE (the live 2026-12-29 night)**:
      (1) THE META-SERIAL PARSER BUG = FIXED — the compaction retention read
      the serial only from the EOF line, but the writer stamps it in the META
      line («# xdstorage-meta serial=N») — the EOF = the bare sentinel → the
      parser = MAX_VALUE → the compaction DROPPED ALL THE COMMIT MARKERS →
      the replay skipped the journaled records (the vanished-write class, the
      deeper layer). Pinned: XdStorageCommitJournalMetaSerialPinTest 3/0 (the
      meta form + the legacy form + the mixed files). (2) THE LIVE STATE AFTER
      THE FIX: the pre-flip record (the id 401) = stable through 5+ kill -9
      cycles; THE POST-FLIP WRITE (the id 301) = still lost after 2 cycles =
      **THE DEEPER LAYER = the estate accumulated wound** (the id-index
      divergence 48 vs 47 = the COUNT MISMATCH finding) — the investigation =
      the next session's first item (the id-index journal files on disk? the
      replay scope? the divergence = who is the 47th?).
      **⚠ THE SOAK RAN (the 5-cycle launch on the copy) AND CAUGHT THE DEEPER
      LAYER**: the cycle 1 = the write ok:true → kill -9 → the restart →
      **NOT FOUND** — the journals = all on disk (DocumentEntry-301…901 =
      the per-cycle Hi-Lo blocks ✓), the LAST-cycle write = found, THE
      EARLIER = not replayed. THE RECOVERY = replays not-all journal files
      (the last-session-only hypothesis = the evidence preserved:
      /tmp/soak-base + the logs). THE NEXT = the recovery-replay trace with
      the full logging (the first soak attempt ran the NOP logger = the
      silent = the logging trap burned twice) → THE FIX → the soak re-run.

- [ ] The journal ON (the flipped default) + the FULL engine suite green
      (the 19 conflicts = gone).
- [ ] The flip pin un-gated and green (the writes → the crash reopen → the
      by_slug seeks = found).
- [ ] The senior-java live verification: the writes → the restart → the
      by_slug = found (the vanished-write class = closed; the rebuild-index
      = retired from the runbook).
- [ ] The soak: N=20 the writer kills with the divergence scans = clean.

## The links

- The task 17 C3 = the investigation log (the findings 1–2, the forensics).
- The W-4b original: docs/tasks/2.2.0/49 (the journal = the design; the
  default OFF = the deliberate staging — the soak = revealed the blocker).
- The pin: XdStorageSearchIndexJournalFlipPinTest (the @Disabled = the
  un-disable target).
