# LOADSUITE findings — independent load tests through the public facade (2026-12-08)

An outside suite (`src/main/test/io/github/xdstorage/loadsuite/`), written against the
documented contract only (GUIDE, EMBEDDING, SEARCH-GUIDE), never against the internals. Every
worker uses the documented client pattern: one transaction per thread, a fresh transaction per
attempt, any refusal of the engine → rollback → retry with fresh reads; only commits that
RETURNED are counted. Nothing is swallowed: a non-engine exception fails the test at once.

## The tests

| Test | Shape | Invariant |
|---|---|---|
| `XdStorageBankTransferStressTest` | 12 accounts, 6 writers × 60 two-account transfers (ascending latch order), 3 readers summing all accounts per transaction; 3 policies × SNAPSHOT/READ_COMMITTED + journal off | SNAPSHOT readers: every sum = 12000; final balances = initial + replay of exactly the committed transfers; the same after a reopen; verify OK |
| `XdStorageLostUpdateCounterStressTest` | 1 record, 8 threads × 40 read-modify-write increments, half of the attempts pause 0–2 ms between begin and the read | final value = number of returned commits (320), after a reopen too |
| `XdStorageIndexDataConsistencyStressTest` | 48 records, 6 writers keep moving records between the 6 keys of a search index, 2 readers query | after quiescence: per key, index answer = the records whose loaded field holds the key, `count` agrees, nothing lost/doubled; again after a reopen |
| `XdStorageSnapshotIsolationPinTest` | deterministic two-thread schedules (latches, no timing) | see F1; the lost-update schedules with 1 and 2 foreign commits |
| `reliability/XdStorageCrashUnderLoadStressTest` | a child JVM runs 6 transfer workers (two accounts + a transfer record per commit, a ledger line after each RETURNED commit); `kill -9` in the MIDDLE of the load, 3 rounds on one folder; plus a no-kill control on the same load | after every kill: verify not CORRUPT, reopen, sum = 16000, every acknowledged commit stored, balances = replay of the stored transfers (atomicity); after the last round verify OK |
| `XdStorageForeignKeyChurnStressTest` | the `@XdStorageAutoSave` + `@XdStorageParentObject` relation under 6 workers doing attach/detach/move/delete-parent/create (documented legal sequences only); a delete-parent vs attach race (50 rounds); readers loading a parent and then every listed child | settled state: every child listed by exactly one existing parent with a matching back-reference, no orphan/dangling/shared child, ids = an exact existence model, the legal purge never vetoed, verify OK — also after a reopen; the readers' SNAPSHOT view consistent |

## Findings (3 × 3 runs, every one reproduced in every run)

| # | Finding | Where | Evidence |
|---|---|---|---|
| F1 | **SNAPSHOT reads are not a consistent snapshot.** A reader that began before two commits sees a record at the INTERMEDIATE version (after the first of two commits that changed it) and its neighbours at the snapshot version — a state that never existed | all policies | `XdStorageSnapshotIsolationPinTest.snapshotReaderSeesOneConsistentState`: reader begins; x→y 10 commits; x→z 5 commits; the reader sees `x=990 y=1000 z=1000` (sum 2990 ≠ 3000) — deterministic, 3/3 arms. Under load: 61–2117 of 3.5k–35k snapshot reads see the bank total ≠ 12000 |
| F2 | **SNAPSHOT (the default) loses committed updates.** Every commit returned, yet the counter ends below the commit count | all policies, SNAPSHOT only (READ_COMMITTED exact) | 313–318 instead of 320, every run. NOT reproduced by the deterministic schedules with 1 or 2 foreign commits between begin and read (those pass) — the mechanism needs the contended path. The crash-under-load test catches it independently (about 1 run in 6, the no-kill control too): the loser BEGINS 0.5–0.7 ms before the winner's commit returns, reads the pre-commit value, commits ~1 ms after — neither `update` nor `commitTransaction` refuses it (child log: `a14:1260->1210` committed, then `a14:1260->1280` committed on the same read) |
| F3 | **READ_COMMITTED + B+tree id index creates money.** After the storm, with every writer quiet, the account balances no longer equal the replay of the committed transfers and the total is not conserved | `StoreAsClassObjects` + `@XdStorageObjectIdIndexType(BTree)`, READ_COMMITTED (Hash id index and the single-object policy are exact) | final total 12093–12162 instead of 12000, every run |
| F4 | **SNAPSHOT shows a deleted child through a parent that still lists it.** A transaction reads a parent, a foreign commit deletes one of its children, the transaction then loads that child: `null` — the parent from the same transaction still lists it. The delete-shaped twin of F1 | default SNAPSHOT, the FK relation | `readerNeverSeesAListedChildMissing`: 156–191 of ~5.4k reader views per run, red 9/9 (green without the 0–3 ms linger between the two reads — the transaction must span the foreign commit); in the churn the workers' own documented operations hit it 1–4 times per red run (6/25). Transient: nothing wrong is persisted |

Positive findings: the index-vs-data test is GREEN on every arm (the search trees follow
concurrent key moves and survive the reopen); the FK relation's SETTLED state is whole in
34/34 churn runs and 34×50 delete-parent vs attach races (no orphan, dangling, shared child or
false veto); **the crash contract held in every one of 44
crash-under-load runs** — no CORRUPT verdict, no acknowledged commit missing, the commit cut by
the kill skipped whole, the folder verify-OK after the reopen. Its rare red is F2, not recovery.

## Suspects (read, not proven — for the owner of the MVCC/latch layer)

- **F1:** a record keeps ONE previous version (`XdStorageCacheRecord.prevObject`); a reader
  whose snapshot predates two commits is served the newer of the two old versions. Either keep
  the versions a live snapshot still needs, or refuse the stale read loudly (a snapshot-too-old
  error) — never serve a mixed state.
- **F2:** `XdStorageCacheRecord.canBeChangedByTransaction(tx, readTs)` returns `true` as soon
  as the record's owner transaction is no longer alive (`!isOwnerTxAlive`), before any version
  comparison; the commit-time first-committer-wins check
  (`XdStorageBTreeInvariants`, `commitTimeNano > readTs`) compares with the READ moment, which
  under SNAPSHOT can postdate the foreign commit while the value read is the pre-commit one.
- **F3:** only the B+tree id-index arm under READ_COMMITTED; start from the id-index record
  path of the commit (the B+tree index is always read-committed — `XdStorageCacheRecord`
  ~1133–1145).

Side observation (not asserted): under the FK churn with a 20 s transaction timeout,
contended transactions end with `should be rolled back by timeout … is locked for
update/delete` and a 6 s storm took 60 s for 39 commits — detach (parent, then child) and
the documented parent delete (children, then parent) take the record latches in opposite
orders and wait on each other until the timeout. The test runs with a 2 s timeout.

## Reproduce

    mvn test -Dtest='io/github/xdstorage/loadsuite/*Test'     # ~15 s
    mvn test -Dtest=XdStorageSnapshotIsolationPinTest        # F1, deterministic, < 1 s

The red tests are intentional: they assert the documented contract (a consistent snapshot,
first-committer-wins, conserved state). They go green with the fixes, not with tolerances.

## F2 and F3 pinned deterministically (`XdStorageMvccRacePinTest`, latches only, ~1 s, red 5/5)

Both mechanisms were read off `-Dxdstorage.diag=true` runs (the `UPDATE gate` / `markUpdate` /
`commit` lines) and need NO commit-window race: the stale write is accepted long after the
winner's commit has returned. What both need is the BEGIN ORDER — the loser begins after the
winner begins. A loser that began BEFORE the winner is refused (`concurrent modification one
object`) by the timestart comparison, `XdStorageCacheRecord.canBeChangedByTransaction(tx)`
line 319 (`transaction.getTimestart() > timestamp`, the stamp being the WINNER'S START time,
`performCommit` line 950) — which is why the 1- and 2-foreign-commit schedules of
`XdStorageSnapshotIsolationPinTest` pass.

### F2 — `loserBegunInsideTheWinnersTransactionLosesNoUpdate` (SNAPSHOT, 3/3 arms)

    W begins
                      L begins     L.timestart > W.timestart; L.snapshotSerial < W's commit serial
    W reads 0, writes 1, commits
                      L reads      served the PREVIOUS version (0); readTs = now
                      L writes 1   accepted
                      L commits    accepted            -> 2 commits returned, the counter holds 1

Where the stale write is accepted, in order:

1. `XdStorageCacheRecord.servesCommittedVersion` line 1151 (`readerSerial < this.commitSerial`)
   serves `prevObject` — correct for a snapshot READ — but `XdStorageResourceCache.readInternal`
   line 1131 stamps that read with `System.nanoTime()`: the read moment, not the age of the
   version served.
2. The update gate, `XdStorageCacheMutator` line 305 →
   `XdStorageCacheRecord.canBeChangedByTransaction(tx, readTs)` line 374
   (`readTs > commitTimeNano`): true, the read happened after W's commit. Diag: `UPDATE gate
   id=counter tx=L readTs=…178567375 record[state=committed, ts=…073000791]`, no refusal.
3. `XdStorageCacheMutator` line 356 → `canBeChangedByTransaction(tx)` line 319: true, L started
   after W started (the stamp is W's timestart, not W's commit).
4. The commit-time revalidation, `XdStorageBTreeInvariants.simulateCommitTimeRevalidation`
   line 439 (`foreignCommit > myReadTs`): false for the same reason as 2.

Every check compares against the moment L READ; none asks whether the version L was SERVED is
the current one. The `!isOwnerTxAlive` suspect is not the path taken (the record is
`committed`, the last disjunct decides). Under load this is every transaction that begins
while another one is between its begin and its commit and reads after that commit — the
0.5–0.7 ms of the crash-test log.

### F3 — `staleReadCommittedWriteThroughTheBTreeIdIndexCreatesNoMoney` (READ_COMMITTED, B+tree id index)

    W begins
                      L begins
                      L reads a=1000, c=1000
    W moves 10 a->b, commits                 a=990 b=1010
                      L updates a=995, c=1005 (computed from the a it read before W's commit)
                      L commits              -> a=995 b=1010 c=1005, total 3010

The stale write is accepted because `XdStorageBTreeIndexResource.update` line 835 re-reads the
record (`Object oldObject = resource.read(objectId, transaction)` — the result is unused)
right before `resource.update`. Under READ_COMMITTED `XdStorageResourceCache.readInternal`
lines 1079–1081 drops L's read registration as outdated (the record's version moved with W's
mark) and line 1131 registers a new one stamped `System.nanoTime()` — after W's commit. The
gate (`XdStorageCacheMutator` line 305 → `XdStorageCacheRecord` line 374) then compares THAT
moment and passes, for the stale object the caller hands in; the commit-time revalidation
(line 439) inherits the same stamp. Diag of a stress run: the loser's `load` returned at
…756261833, the winner's commit returned at …759334500, the loser's `UPDATE gate id=acc-2
readTs=…761520208` — a read moment the caller never had. 44 of 360 committed transfers wrote
on such a refreshed stamp. The hash id index (`XdStorageAbstractHashIndexResource.update`, line 498) does not
re-read, SNAPSHOT keeps the first registration (the repeatable read), so both refuse the stale
write — which is exactly the F3 footprint.

---

## The fix state (2026-12/08, task [2.3.0/09 MVCCFCW](../tasks/2.3.0/09-mvcc-first-committer-wins.md))

- **F2 fixed**: the read stamp matches the SERVED version (`readEvidenceStampFor`); the
  lost updates are refused on every read way, update and delete. Pinned red-before ×30.
- **F3 fixed**: the B+tree id-index re-read removed (the same content as the
  maintainer's `5422bb5` on the main checkout; this branch carries the hunk itself —
  its base predates it — so a merge drops the duplicate cleanly), and the
  re-read sites no longer re-arm the evidence of an unrefreshed instance — the earliest
  read persists (by id/scan/predicate/search/watch); the re-hydrating reads (by
  reference, SINGLE's scan/predicate) refresh the data and legitimately re-arm. Pinned
  red-before ×18 + the review probes ×22.
- **F1, F4 open** (out of the task's scope): the single-`prevObject` read view — a
  reader whose snapshot predates two commits of a record is served the middle version;
  a stale parent list may list a deleted child. The cells are disabled in this suite
  with the task reference until the multi-version read view lands.
