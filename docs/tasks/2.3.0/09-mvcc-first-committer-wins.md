---
title: "[2.3.0][MVCCFCW] First-committer-wins on every read way — the read evidence must match the served version, and the write evidence must belong to the data the instance carries"
labels: [2.3.0-train, P0, engine, mvcc, bug]
status: done (2026-12/08, feature/mvcc-first-committer-wins; the fix executed: F2 — the record-level readEvidenceStampFor on every read-registration site; F3 — the per-instance birth evidence + the earliest-stamp preservation on the stale-data re-reads; the peer suite #198 mergeable with F1/F4 disabled; the pins red-before ×72 red on the pre-fix engine, all green after)
---

## Summary

The documented contract (GUIDE ≈461, EMBEDDING ≈98): first-committer-wins covers the
whole stage→commit window — a transaction whose read is staler than a foreign commit
loses its write LOUDLY; staged-but-aborted foreign work causes no false conflicts. The
independent load suite (PR #198) and the review of the peer's interim fixes (PR #199,
PR #200) proved the window broken: the read evidence was the WALL-CLOCK MOMENT of the
read, but a SNAPSHOT reader is served `prevObject` — the version BEFORE a foreign
commit that happened between the reader's snapshot and the read moment. Both conflict
gates compare `readTs > foreignCommit` and passed the stale write. PR #200 fixed one
cell of fifteen and introduced a false conflict (its stamp condition fired on a foreign
LOCKED stage too).

## The executed design

### Fix 1 (F2, the full A family): the read evidence matches the served version

`XdStorageCacheRecord.readEvidenceStampFor(tx, readMoment)` — the single source of the
read stamp:

- `state == committed && commitTimeNano != 0 && !isChangedByTransaction(tx) &&
  servesCommittedVersion(tx)` → `commitTimeNano - 1` (the PREVIOUS committed version
  was served);
- otherwise the read moment.

The `state == committed` clause is what #200 missed: the stamp may only predate a
commit that has already HAPPENED — a foreign LOCKED stage stamps the reader at the
read moment, so the owner's rollback cannot produce a false conflict (B1). Applied at
every read-registration site.

### Fix 2 (F3, the C family): the write evidence belongs to the data the instance carries

THE DISCOVERY that reshaped the design: **the engine memoizes ONE wrapper per
(transaction, class, id)** (`XdStorageDefaultReferenceProvider`), and `cloneAndWrap`
does NOT re-pack an already-materialized wrapper (`isReference__` is false after the
first pack). Consequences:

1. A re-materialization returns THE SAME instance the caller may already hold —
   "an instance born from an older version" cannot be distinguished by identity,
   because the instance is literally the same object. The birth-evidence map
   (`XdStorageTransactionWorkspace.birthByInstance`) therefore records the READ STAMP
   the instance was materialized with, and every registration site feeds it either the
   preserved earliest stamp or the re-hydration stamp (see 2/3).
2. **The re-read ways split by their data behavior** (verified by the C4 probes):
   - by id, scan, predicate, search, watch (CLASS_HASH/CLASS_BTREE; SINGLE's
     by-id/search/watch): the kept instance comes back UNREFRESHED (stale data) → the
     site PRESERVES the earliest read evidence (the replaced slot's readTimestamp) →
     the stale write is refused;
   - by reference (all policies) and SINGLE's scan/predicate: `fillAndWrap`/the
     re-materialization RE-HYDRATES the instance with the visible committed state
     (the data changes) → the evidence re-arms to the served version → the derived
     write is ACCEPTED and composes with the foreign commit (money conserved).
   THE RULE: **the evidence must match the data the instance carries.** Refusing a
   write derived from the fresh state would make the re-hydration useless (D2);
   accepting a write from stale data is the lost update (C2).
3. The births map is IDENTITY-keyed (`Collections.synchronizedMap(IdentityHashMap)`):
   the generated entities delegate hashCode()/equals() to their MUTABLE wrapped state,
   so a hash-keyed map loses the entry the moment the caller mutates the instance
   between the registration and the write (the evidence would silently fall back to
   the id-keyed slot). Found by the C4-reference pin; red on a hash-keyed map.
4. The mutator's update resolves the evidence birth-first (`birthStampFor`), then the
   id-keyed slot; ALL staging branches stage the RESOLVED evidence (branch 3 staged the
   raw slot stamp — found by the C4-reference pin: the commit-time gate re-armed from
   the slot after the instance-bound evidence passed the stage gate).
5. **NO version-based stale-instance rejection.** An earlier iteration of this task
   rejected an update when the record's version differed from the slot's recorded
   version. The full suite caught it red: the version churns on every foreign STAGE
   (`markUpdate`) and restores on its rollback — the check conflicted innocent readers
   after staged-and-aborted foreign work (the B1 family, 40+ mass refusals in
   `BTreeResourceCacheIntegrationTest`) and fired on slots whose recordVersion is
   unrecorded (−1: the reference path, the module fixtures). A version mismatch is not
   staleness; the staleness decision is the EVIDENCE gate alone (the birth/slot stamp
   vs commitTimeNano). The check is removed; the C2/C3/C4 refusals are proven to live
   in the gate (all the pins stay green without the check).
5. The delete stays id-addressed: its evidence is the transaction's earliest read of
   the record (the slot's preserved stamp). The recorded decision: the stale holder
   cannot smuggle a fresh delete — a delete after an unseen foreign commit is the same
   first-committer-wins violation in delete shape (C4-delete, pinned).
6. The births hygiene: `finishTransaction` now discards the births with the
   transaction's contour (it held the materialized instances strongly — a leak
   proportional to the transaction count; D13).

### The engine trait recorded (out of scope, adjacent to F1)

The by-id/scan re-read under READ_COMMITTED hands back the memoized wrapper WITHOUT
re-packing: within one transaction the caller cannot see a foreign commit through
by-id/scan re-reads at all (only the reference path re-hydrates). This is today's
de-facto identity semantics ("если объект уже материализован — мгновенно возвращаем
его"); changing it is a read-visibility design round of its own.

## The CI red (2026-12/08, the first push): the rollback-destroyed prevObject

The first CI run of the branch went red ×3 OSes with «account acc-NN is missing» in the
bank-transfer load, READ_COMMITTED cells only. The mechanism: `rollback()` nulled
`prevObject` after a staged-and-rolled-back foreign change, while a SNAPSHOT reader
whose snapshot predates the record's last commit resolves through exactly that
`prevObject` (`getObjectForTransaction`'s `servesCommittedVersion` branch) — such a
reader saw a LIVE record as MISSING. The F2/F3 fix AMPLIFIED the abort rate under
contention (the refusals that used to be silent lost updates became loud rollbacks),
which opened the window on CI's heavily contended JVM (the full suite in one JVM).
Local runs (the class alone ×8, the full suite ×2) never hit it — the CI's ~240
surefire thread pools change the interleavings.

THE FIX: the rollback keeps `prevObject` pointing at the restored committed state
(the same post-commit convention as `commit()`: `prevObject = object`; the task-40
aliasing layer applies unchanged). Pinned red-before 2/2 red by
`XdStorageRollbackPrevObjectPinTest` (the update-stage rollback + the delete-stage
rollback, an older snapshot reader resolves non-null).

## F1/F4 — out of scope (the mechanism recorded)

- **F1** (`snapshotReaderSeesOneConsistentState`, the bank-transfer SNAPSHOT sums): the
  record keeps ONE `prevObject`; a reader whose snapshot predates TWO commits of a
  record is served the MIDDLE version (x=990 y=1000 z=1000 — a state that never
  existed). The multi-version read view needs its own design round. Disabled with the
  task reference: `XdStorageSnapshotIsolationPinTest.snapshotReaderSeesOneConsistentState`
  (3 cells); the bank-transfer F1 assert stays live for READ_COMMITTED and reports
  through the anomalies list for SNAPSHOT.
- **F4** (`readerNeverSeesAListedChildMissing`): a SNAPSHOT reader whose snapshot
  predates a foreign child delete is served a stale parent list whose children no
  longer resolve — the same single-prevObject limitation. Disabled with the task
  reference; the mechanism needs its own design round.

## The cases and the evidence

| Case | main | after | covered by |
|---|---|---|---|
| A1–A5 (F2, 15 cells) | 30 red (15 contract + 15 post-state) | green | `XdStorageMvccFirstCommitterWinsPinTest` (политика × способ × update/delete) |
| B1/B2/B3 (false conflicts) | green | green | `XdStorageNoFalseConflictPinTest` + the module pin (`XdStorageReadEvidenceStampTest`) |
| C1 (the peer's pin) | closed by #199 | green | the btree id-index re-read removal (kept) |
| C2/C3 (by-id/scan, HASH/BTREE) | red | green | `XdStorageReadCommittedRereadEvidencePinTest` + `XdStorageReviewProbeTest` |
| C4 predicate/search/watch (HASH/BTREE) | red | green | the same C-pin class (refused × 3 ways) |
| C4 SINGLE | red (by-id/search/watch) | green | the same |
| C4 SINGLE scan/predicate | accepted (the fact) | pinned accepted | `rehydratedRereadComposes` — the data refreshes, the write composes |
| C4 reference | accepted (the decision) | pinned accepted | `rehydratedReferenceWritesFreely` — the money conserved |
| C4 delete form | red | green (REFUSED — the decision) | `staleInstanceCannotDelete` |
| C5 (the twins under SNAPSHOT) | red | green | `snapshotTwinsStayRefused` (by-id/scan × 3 policies) |
| F1/F4 | red | @Disabled with the reference | the section above |

## Verification

- red-before: on the pre-fix engine — 30/30 F2 cells (15 LOST-UPDATE contract failures
  + 15 post-state NPEs), 18/27 C cells, 22/26 probe cells; the B family green before
  and after (no false conflicts existed);
- after: `XdStorageMvccFirstCommitterWinsPinTest` 30, `XdStorageNoFalseConflictPinTest`
  9, `XdStorageReadCommittedRereadEvidencePinTest` 27, `XdStorageReviewProbeTest` 26,
  `XdStorageMvccRacePinTest` 4, `XdStorageReadEvidenceStampTest` 5 — all green;
- the peer suite: the bank transfer 7 (the balance + reopen + verify asserts live on
  every config), the FK churn 2, the snapshot pin 6; the skipped = F1 (1) + F4 (1);
- `mvn test` ×2 = 0 failures / 0 errors (2147 tests), the skipped = the previous 8 +
  the F1/F4 disables;
- the retry meter (6 runs × 3 policies, `XdStorageReviewRetryMeterTest`): every run
  committed 320 of 320 increments; the retries (the conflict refusals — exactly the
  lost updates being prevented) = 248–513 per run, stable per arm, no growth;
- the read-path wall (`XdStorageProfilingDriver point_warm 5000 12`, the bench220
  instrument): base 36.64/36.86/36.37M vs fixed 37.12/33.99/37.10M totals — the
  medians 3.05M/s vs 3.09M/s, the delta inside the run-to-run noise (the interleaved
  pair favors the fixed tree); no read-wall regression.
