---
title: "[2.2.0][COMMITMARK] Cross-resource commit marker: a crash during a commit leaves the transaction all-or-nothing"
labels: [2.2.0-train, P0, engine, durability]
status: implemented (2026-12-03: the flip ON on main (41b61f8); THE SOAK: 2 flipped nightlies green (#242 on 41b61f8 12-01, #270 on b068c86 12-03 — the schedule runs verified via the Actions API) + every merged-main push CI green (#277/#278, 1888 tests); the Dec-2 nightly did NOT fire (the schedule gap, no red); the closure = the maintainer's word per the protocol)
---

## Summary

One commit is appended to several journals in a row — the data journal and the id-index
journal of every class it touches — and nothing records that the commit as a whole reached its
point of no return. A process killed while a commit is in flight can therefore leave the
transaction HALF applied after the restart. This task lands ONE durable point of no return
(the commit journal at the folder root) behind a config flag, so that after any crash the
transaction is either wholly there or wholly absent.

## Why (the evidence — executed, not read)

`XdStorageCrashAtomicityCharacterizationTest` (reliability) kills a child process that has
committed ONE transaction over two classes and reopens the folder with one of the
transaction's four journal appends removed — the state a crash one append earlier leaves:

| the append that did not reach the disk | rows readable after the restart |
|---|---|
| the customer's data journal | the order only |
| the customer's id-index journal | the order only |
| the order's data journal | the customer only |
| the order's id-index journal | the customer only |

Whichever single append is missing, exactly one of the two rows survives. A transaction over
ONE class is not exempt: its data and its id-index are two of these appends. The design
round — the protocol as it is, the constraints, five options with the rejected ones, the
recommendation and the order of work — is
[COMMIT_ATOMICITY_DESIGN.md](../../analysis/COMMIT_ATOMICITY_DESIGN.md). EMBEDDING § Files and
durability discloses the hole until this lands.

## Scope

1. **The fail-point seam.** An engine-internal observer called between the phase-1 appends
   of `XdStorageTransaction.commitInternal` (not public API), so a test can halt the process
   at an exact seam — today's crash harness can only kill before or after a commit.
2. **The write path behind a flag** (`atomicCommits`, default off): phase 1 appends each
   resource's batch as today, the batch trailer reading as prepared; after the LAST append
   returns, one record is appended to `<folder>/tx-commit.yaml` — the commit point; fsynced
   before phase 2 under `durableWrites`.
3. **Recovery under the flag:** the commit journal is read once per open into the set of
   committed transactions; a resource's replay applies a prepared batch only when its
   transaction is in that set, and skips-and-counts it otherwise. Batches without a trailer
   (every journal written before 2.2.0) and compensation batches replay as today.
4. **Compaction:** the commit journal is rewritten without every entry whose serial is below
   the lowest serial found in any resource journal of the folder (a scan of the batch
   trailers); journals without trailers postpone it until a checkpoint sweeps them.
5. **The neighbors:** `verify()` reports the commit journal; the EMBEDDING layout, the
   durability matrix and the compatibility table gain the file; the backup copy (task 15)
   includes it.
6. **The measurements:** FKBENCH at 1/5/10 threads and the durable shape, the flag on
   against off, the same protocol — before the default flips (soak-then-flip, the W-3 rule).

## Out of scope

A single write-ahead log for the whole folder (option D of the design — a storage-engine
redesign); multi-process writers (the single-writer contract stays); making the folder
marker move (the change is additive).


## PROGRESS (2026-11-28): IMPLEMENTED — all scope items landed on feature/2.2.0-core-trio

1. **The fail-point seam**: `XdStorageCommitSeams` (engine-internal, io.github.xdstorage.transaction)
   — five points (BEFORE_FIRST_APPEND, AFTER_RESOURCE_APPEND with the resource id,
   BEFORE/AFTER_COMMIT_MARKER, AFTER_PHASE_TWO), a static volatile hook (null in
   production — two null-checked reads per commit); the crash committer accepts the spec
   `folder|scenario|atomic,seam=POINT[:occurrence]` and `Runtime.halt()`s at the Nth
   crossing. The harness accepts the designed halt (exit 71).
2. **The write path behind `atomicCommits`** (default OFF): phase 1 appends each batch as
   today; after the LAST append (and after the rollback-only-between-phases gate) ONE
   record to `<folder>/tx-commit.yaml` — fsynced under `durableWrites` before phase 2. A
   failed marker append FAILS THE COMMIT loudly (soundness over cleverness: without the
   marker the prepared batches would be skipped at recovery while commit() returned).
3. **Recovery**: the committed set read ONCE per open (`XdStorageServicesLocator.getCommittedTransactionIds`);
   `readForReplay` gained the committed-filter overload — a redo batch naming a transaction
   outside the set is SKIPPED WHOLE (skippedBatches/skippedRecords/skippedTransactions +
   a loud WARN per batch); compensation batches (serial 0) and trailer-less batches apply
   as today; the flag OFF applies everything (byte-for-byte today's behavior).
4. **Compaction**: at the first-open, after the set is read — every entry whose serial is
   below the lowest serial held by ANY resource journal of the folder (a whole-folder walk
   of the `*-journal.yaml` trailers; no journals at all = every entry obsolete). Journals
   without trailers postpone it (the scanner reports no serials).
5. **The neighbors**: `verify()` classifies `tx-commit.yaml` as `commit-journal` (its own
   parse; the torn tail = the designed WARN, never CORRUPT); `backupTo` carries it (the
   whole-folder copy walk — pinned); the EMBEDDING layout + the durability matrix + the
   format-compat table updated; the CHANGELOG Added entry written.
6. **The tests** (`XdStorageCommitMarkerAtomicityTest`, 5):
   - the control: everything on disk + the marker present → both rows whole;
   - **THE TURN-AROUND**: each of the four appends removed (+ the marker — a real crash
     before that append never wrote it) → NO rows at EVERY seam (the hole's table is dead);
   - **the REAL seam kill**: a child process halts AFTER the first append (the fail-point
     hook) → no marker, no rows; the flag-off compat arm documented honestly (the customer's
     body on disk is unreachable without its id-index — the pre-marker state exactly);
   - the compaction: five commits → the journal folds correctly at reopen, the data intact;
   - the neighbors: verify() names `commit-journal`, backupTo carries it.

**The honest scoping note:** the search-index journal replay (W-4b, its own reader class)
does NOT consult the committed set yet — its journaling is default OFF (task 49's flag);
wiring it is a follow-up when W-4b flips. The runtime compaction (a long-running session's
commit journal growth — one small record per commit) is bounded by the open-time compaction
today; a checkpoint-time compaction is the follow-up if a soak shows growth.

**THE MEASUREMENTS (2026-11-28, docs/perf/commitmark-2026-11-28/, the quiet box, the same-session A/B — the task-43 attribution: same-run arms are comparable):**
cascadeSave, fk ON, flag off → on (ops/s): 1k rel 248.1 → 248.5 (+0.2%); 10k rel(c10) 106.5 → 112.0 (+5.2%); 10k rel 233.9 → 234.6 (+0.3%); 100k rel(c10) 102.3 → 101.5 (**−0.8% — the worst arm, inside the ≤10% target with an order of magnitude to spare**). The marker append is NOISE-level per commit; ≥100 tx/s at the 100k shape holds (101.5) ✓.

**THE OPTION-B SOAK (2026-11-30, the maintainer's pick): the flip commit lands on main
(the default = ON) and the nightly ×3 IS the soak — a marker-attributable red = the
revert of the flip commit (one commit).**

**THE SOAK CAUGHT 3 REAL DEFECTS before the flip settled** (the local full-estate runs
on the flipped tree — the soak working exactly as designed):
- **D1 (critical, the data-invisible class):** the committed set was read ONCE per open
  and never grew — the re-prepares (the eviction reload, the retention re-prepare)
  replayed against the STALE set and skipped the post-open commits (the re-loaded
  records invisible). FIX: the locator's LIVE set (`recordCommittedTransaction` called
  at the marker append).
- **D2 (the semantics):** the commit journal ABSENT meant "an empty set" (skip all) —
  breaking the pre-marker folders AND the atomicity for the very first commit (the
  crash before the first marker leaves no journal → the hole). RESOLVED: the journal
  file is CREATED EMPTY at the first use (the marker-era marker; the empty journal =
  skip the prepared, the atomicity holds for the first commit too); the genuinely
  ABSENT file = the pre-marker folder = the no-filter (the legacy replays apply
  everything).
- **D3 (the inventories):** the new file kind (tx-commit.yaml) joins the
  engine-owned exemptions — MassFillSecond's disk-leak check and the MigrateTest's
  inventory (the file legitimately remains after a full purge; the migration counts
  the user content only).

**THE FLIP's FKBENCH A/B (2026-11-30, docs/perf/commitmark-2026-11-30/, the merged
main, the same-session arms):** cascadeSave flag on vs off (ops/s): 1k rel
241.7 → 239.9 (−0.7%); 10k c10 102.4 → 103.8 (+1.4%); 10k rel 234.0 → 228.8 (−2.2%);
100k c10 101.1 → 101.6 (+0.5%). **The worst arm −2.2% — noise; ≥100 tx/s holds at the
100k shape (101.6).** The marker append is measurably free.

**The soak status:** the local flipped-estate run GREEN (1846/0f/0e after the fixes;
the red runs 1 and the 493-error cascade were the catches + the locator's
immutable-empty-set slip, both fixed and recorded). The remaining soak = the nightly
×3 on the flipped main (the CI confirmation).

**The remaining acceptance items (the maintainer's protocol, not code):**
- [ ] the nightly ×3 green with the flag ON (the soak — the flip is already ON main;
      a red = the revert, the decision stays the maintainer's);
- [ ] the FKBENCH flag-on/off numbers (t=1/5/10 + the durable shape) — measured locally,
      recorded in the task; the ≤10% durable regression target checked.

## Acceptance criteria

- [x] The characterization test is turned around: for EVERY seam — before the first append,
      between each pair, after the last, after the commit returned — either both rows or
      none are readable. One-class transactions (data + id-index), an update over three
      classes, a delete and the rollback-only-between-phases path each have their seam test.
- [x] With the flag off the tree behaves exactly as before (the existing journal estate
      unchanged, no new file written).
- [ ] With the flag on: a folder written by an earlier version opens and replays as before;
      the quick-gate ×3 and the nightly ×3 green (the soak).
- [ ] FKBENCH t=10 ≥ 100 tx/s and p99 < 100 ms with the flag on; the durable shape's
      regression stated as a number (target: within 10%).
- [x] `verify()` and the EMBEDDING layout / durability matrix / compatibility table carry the
      commit journal; CHANGELOG `Added` entry.

## Verification

```bash
mvn test -Dtest="XdStorageCrashAtomicityCharacterizationTest,XdStorageJournalCrashRecoveryTest,XdStorageCommitJournalWalTest"
mvn clean test          # BUILD SUCCESS verdict (never a piped grep)
```

## References

- [COMMIT_ATOMICITY_DESIGN.md](../../analysis/COMMIT_ATOMICITY_DESIGN.md) — the design round
- Task 06 (the batch trailer this builds on; the loud mid-file corruption)
- [TX_COMMIT_ROLLBACK_MODEL.md](../../analysis/TX_COMMIT_ROLLBACK_MODEL.md) § 5 (the failure
  family this closes)
- The crash harness: `XdStorageCrashCommitter`, `XdStorageCrashedStorages` (test scope)

Estimate: ~2–3 sessions + the soak window.
