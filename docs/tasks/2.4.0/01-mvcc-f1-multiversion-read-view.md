---
title: "[2.4.0][MVCC][F1] The multi-version read view — a snapshot reader sees one consistent state across records"
labels: [2.4.0-train, engine, mvcc, critical]
status: DONE (2026-12-24) — the version chain landed and the F1 cell is green 9/0 on all arms; the full estate gate 2356/0 (see the resolution at the bottom; the push awaits the owner's click)
---

## The defect (confirmed 2026-12-22, 3/3 with the disabled deactivated)

A reader whose snapshot predates two commits of DIFFERENT records is
served a mixed state (x=990 y=1000 z=1000) — no committed transaction
ever produced it. The record keeps ONE prevObject: the second commit
overwrites the version the live snapshot needs.
The pin: `XdStorageSnapshotIsolationPinTest#snapshotReaderSeesOneConsistentState`
(@Disabled with the reference).

## Why critical for the agent memory

An agent reads a PACK of records in one transaction and must never see a
«memory» that never existed. This is the difference vs the Markdown files
— the product's own promise.

## The design round first

- store the versions the LIVE snapshot needs (the per-tx version chain),
  vs the loud refusal («the snapshot is stale — re-read»);
- the memory contract note either way (GUIDE + LIMITATIONS.md);
- the deterministic green pin = the ONLY closing criterion.

## The acceptance — ALL MET (2026-12-24)

- [x] the design note → the owner's approval (docs/SNAPSHOT-CONTRACT.md; the owner's
      decisions 2026-12-23 recorded below);
- [x] the fix, the contract documented (the version chain + the storage-level registry);
- [x] the pin green 9/0 on all arms, without the deactivation hacks;
- [x] the full estate green (the full gate: 2356 tests, 0 failures, 0 errors — 2026-12-24).

## THE DESIGN ROUND (2026-12-23; the implementation was attempted and honestly reverted)

### The mechanism (read off the code, the lines verified)
A transaction's snapshot = ONE long `snapshotSerial` (a global commit counter read at
begin, XdStorageTransaction ~:65,205). A record keeps a version depth of EXACTLY 1:
`object` + `prevObject` (XdStorageCacheRecord:60), overwritten by every
markUpdate/markDelete/commit (:671/:716/:972). The `servesCommittedVersion` gate
(:1190–1202) answers a single question — "is the reader older than the LAST commit?" —
and serves `prevObject` = one step back from the head, NOT the reader's version. Two
foreign commits after begin destroy the reader's version → the «middle» state
(x=990 y=1000 z=1000). The disk stores one version (base + redo); all
multi-versioning lives in the heap.

### The validated approach (built and working on the F1 pin, 9/0 on all arms)
1. **The version chain on the R-45 serial grid**: a node {commitSerial, object,
   commitTimeNano, writerTimestart}; the append happens ONLY in commit() (the staging
   and the rollback are untouched — their contracts are pinned). A reader resolves the
   newest node ≤ snapshotSerial = ITS version; a miss on a non-empty chain = the record
   was born after the snapshot = invisible (the F1b insert side).
2. **The base node** (the pre-commit state; serial = its own / 0 = the disk base).
3. **GC**: the shelf = the minimum active snapshotSerial (the active-reader registry in
   XdStorageTransaction: registered in the constructor, released in markFinished — the
   single terminal point). Keep the head + the ANCHOR (the newest node at/below the
   shelf); strictly older than the anchor = garbage.
4. **The evidence stamp in one bundle**: a reader served from a node is stamped with
   THAT version's commit moment; the head node = a fresh readMoment; the base node
   (nano 0) = the head's commitTimeNano - 1 (the old prevObject semantics). IMPORTANT:
   a base node with nano=0 must NEVER receive a fresh readMoment — that is an FCW hole
   (a lost update in the write cell).

### The three traps found by the implementation (already in the history — do not repeat)
- **The GC direction**: the list is newest-first; the anchor is searched FROM THE FRONT
  (the newest node below the shelf), the cleanup takes strictly OLDER-than-anchor. The
  first version swept from the tail and KILLED THE NEWEST versions.
- **The hash index's record cache**: created with the ENTITY class and forced RC —
  indistinguishable from a domain cache by both gates (non-infra, SNAPSHOT) → the
  XdStorageHashIndexRecord nodes mirrored into the registry under (entityClass, id) →
  a reader CCE. The mirror/chain gate = isolation != READ_COMMITTED (+ non-infra).
- **The fragment lifecycle**: the delete scar and the version history live in the
  FRAGMENT's cache and die with its release/re-anchor/checkpoint — a per-record local
  chain is NOT enough for F4. A STORAGE-LEVEL REGISTRY (class, id) → nodes is required
  (XdStorageSnapshotVersionRegistry exists in the session history — rework: the append
  in commit with the "SNAPSHOT domain cache" gate, readVisible, hasEntry, truncateBelow,
  sweep/64).

### NOT SOLVED (why the revert; the next pass starts here)
Enabling the registry + the readInternal fallback regressed the write cells
(writeAfterForeignCommits: LOST UPDATE + TimeoutException) — the cause NOT understood
at the time: synchronized(transaction) added (a deadlock suspect, removed), the stamps
fixed, the hash-cache gate fixed — the LOST UPDATE stayed. The next pass's protocol:
(1) jstack the forked JVM AT the hang (the surefire pid, not the maven pid);
(2) systemPropertyVariables in the pom for the diagnostic flags (-DargLine does not
reach the fork); (3) start with the registry DISABLED + the resolver fallback only,
measuring the write cells at every step; (4) python replacements WITH occurrence-count
asserts (two silent no-ops cost an hour).

### The revert (2026-12-23, clean)
The engine = HEAD (2.3.0). Kept: the deterministic F4 repro
(XdStorageF4DeterministicProbeTest, @Disabled — red-by-design), the reference prints
removed, the F1/F4 pins @Disabled with the references. The F1 pin WENT GREEN 9/0 at the
intermediate state — the chain on the serial grid WORKS; only the write paths remain.

## THE OWNER'S DESIGN DECISIONS (2026-12-23, approved by word)
1. **THE COMMIT ARCHITECTURE: "clone + sync the live record"** — the workspace holds a
   CLONE of the record; commit() publishes on the clone; the live record is synced
   separately. CONSEQUENCE: a version chain appended in the clone's commit() reaches
   the live record only if the sync copies it (fill() copies — verify the exact sync
   path; the doubled f4-commit prints = the clone + the live on one publication).
2. **THE INSERT SEMANTICS: STRICT** — a record born after a SNAPSHOT reader's begin is
   INVISIBLE to it (by-id null/invisible, a quiet skip in the parent). A deliberate
   behavior change (today the inserts are visible); the estate will surface the tests
   relying on the leniency — honest fixes, not regressions.
3. **THE VERSION RETENTION: THE ACTIVE-READERS SHELF** (no hard cap) — the versions live
   while an active reader needs them (the head + the anchor below the shelf); the loud
   refusal only for the pruned-on-re-anchor (documented boundary). Memory: the bound =
   the longest transaction × the record's commit rate — the accepted trade-off.

## THE SECOND ATTEMPT (2026-12-23 night): the 9/0 state restored; a diagnostic run — THE NEW KEY FACT
The whole chain restored (the transaction registry, the nodes, the resolver, the stamp,
the truncate, the fill — compile green, invariants 23/0, write cells 6/0). A diagnostic
F1 run (printing the x/y/z decision; the flag via systemPropertyVariables in the pom —
it reaches the fork) exposed:

**THE SNAPSHOT READER (A, the old-snapshot holder) NEVER REACHES THE CHAIN RESOLVER AT ALL.**
The decision log contains ONLY the writer threads' entries (B: move1 reads x,y at its
own snapshot — correct; move2 reads x,z — correct). Thread A — ZERO prints: its x/y/z
loads are served BYPASSING getObjectForTransaction (all three: x=990, y=1000, z=1000 —
the exact prevObject-branch combination of the old code). 100 of the 159 churn misses =
the same population (the reader after the deletion); 59 = before the birth (the parent
newer) — the mirror case of the same bypass.

The hypotheses for the next pass (check in this order):
1. Reader A is queued/memoized in readObjects: its first load hit materialized != null.
2. The serial collision: the reader's begin stamp (COMMIT_SEQUENCE.get()) == the foreign
   commit's reserved serial — the boundary reader is classified by the head, not by its
   version.
3. The resolver branches: the isChangedByTransaction / the R-45 committing-serial barrier
   fires BEFORE the chain for the records in the commit phase — a reader in the foreign
   commit's [reserve, publish] window gets newObject/prevObject via the barrier, bypassing
   the chain (the mixed state inside the staging window: x armed, y not yet).

State: the engine reverted to HEAD a second time (clean; the touched suites 12/0 + 3
skips — verified). The red-before pins stay @Disabled.

## THE OWNER'S ANSWERS (2026-12-23 night, by word)
1. **"The committed clone is what the live record serves on a dirty read"**: the
   substitution IS the commit publication itself — on a dirty read the reader sees the
   COMMITTED CLONE. Consequence: the version chain must ride ON THE CLONE through the
   publication (the append in commit() on the committing instance — as implemented); the
   next pass verifies the commit and the read use ONE record instance (the suspicion: at
   churn the z-record's commit landed on one instance and the read on another with an
   old chain = 100 of the 159 "reader after deletion" misses).
2. **The strict insert invisibility — CONFIRMED again** (decision 2 stands).

## THE THIRD ATTEMPT (the night's finale): THE F1 CELL GREEN (9/0 — the servesCommittedVersion
## interceptor REMOVED: it sat BEFORE the chain and intercepted the old readers); the whole
## MVCC contour green (the F1 cell 9/0, the stamps 5/0, the invariants 23/0, the pins 6/0,
## the probe 1/0); the full estate 2354/0 — EXCEPT two red JournalCrashRecovery cells (a
## torn tail): MY REGRESSION.

### The journal regression's mechanism (the hypothesis, with the owner's pointer)
"The committed clone is what the live record serves": the doubled commit() (the clone +
the live) in the churn diagnostics — a doubled phase-1 → the redo is written into the
index journal TWICE → a torn tail (the test cuts the journal to the last batch's
trailer) cuts one copy, the other resurrects the lost commit (expected 2, got 3; on the
pre-F1 state 6/0 — verified via git stash). The next pass: find the dirty-read
substitution (what re-runs the commit/phase-1 on a read inside the commit window) and
remove the double write WITHOUT breaking the clone architecture.

### The state (2026-12-23 finale)
The engine = the local commit (d67b0875 → amend), NOT for main until the six green pins
(the F1 cell ×3 + the churn + the probe + the contract pins) and JournalCrashRecovery 6/0.
The contract pins stay @Disabled until the same conditions.

## THE RESOLUTION (2026-12-24) — DONE

The journal regression was resolved in the 9385e218 scope (the strict delete-scar
reader + the base-guarded chain GC + the journal append idempotence guard — the torn
tail cannot resurrect a committed version anymore; JournalCrashRecovery 6/0).

The F1 cell is green 9/0 on all arms; the MVCC battery green; the resolver chain gates
landed (delete/insert/update route real SNAPSHOT readers through the chain — the legacy
timestart gate removed); the full estate gate: **2356 tests, 0 failures, 0 errors**
(2026-12-24, the final gate of the round; see 02 round 5 for the F4 closure).

Deliberately reverted along the way (the recipes recorded): the publication watermark,
the PoJo cloner parent-link preservation, the chain-node body freeze — see 02 round 4.
The push awaits the owner's click.
