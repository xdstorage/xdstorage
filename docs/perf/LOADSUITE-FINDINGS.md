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
