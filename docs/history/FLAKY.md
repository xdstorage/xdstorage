# Known flaky test families (quarantine ledger)

> **FROZEN 2026-12-08** — the working document of the flaky-test investigation ledger. The resolved investigations; a new flaky = a new investigation, not an edit here.
> Kept under `docs/history/` for the provenance; the content below is not maintained.


The full suite is the default gate (`mvn clean test`). The families below are **documented,
rare flakes under peak load** — each has been A/B-verified as pre-existing and characterized in
[OPTIMIZATION-PLAN.md](OPTIMIZATION-PLAN.md) (R-54..R-58 session, 2026-10-19). They are NOT quarantined from
the default run; `-Pquick-gate` excludes them for a fast low-noise gate, and the nightly CI job
tracks their flake rate (full suite ×3).

## Session 2026-10-19 (Track A): the facade-storm family is FIXED

The `XdStorageFacadeStressTest` "рассинхрон структуры" family (formerly ~1/2 isolated, A/B-proven
pre-existing) is **closed**: the R-32 validator was made sample-consistent (structureVersion /
activeMutations sampling, R-56), the resource-eviction parse churn was eliminated (R-55), the
find retry budget became time-based (R-54), the YAML writer got the missing CME snapshots, and
the rollback paths got compensating index-key deletion (R-57) plus the committed-record rollback
guard (R-58). Verified: 13+ consecutive isolated greens, and a 10/10 green gate of ALL stress
tests (20 classes × 10 consecutive surefire passes, 2026-10-19 night).

| Test class | Family / signature | Rate | Evidence | Status |
|------------|--------------------|------|----------|--------|
| `XdStorageGraphPhantomReadStressTest` | readers crashed on references their snapshot legitimately excluded: `readByReferenceInternal` hydrated with `View.SCAN` (live state), so snapshot readers walked collections containing not-yet-visible phantoms | ~1/11 isolated (fixed) | R-45 → R-58 (View.BY_ID hydration + invisible-reference skip in the generated collection hydration and `XdStorage.load(Collection, tx)`) | **FIXED** (5/5 + gate 10/10) |
| `XdStorageFacadeStressTest` | "рассинхрон структуры" validator divergence / find-budget deaths / CME on write-out | ~1/2 isolated (fixed) | R-54, R-55, R-56, R-57, R-58; OPTIMIZATION-PLAN §5 | **FIXED** (13+ isolated greens; gate 10/10) |
| `XdStorageBTreeStressTest` | merge/split-storm anomalies under FULL-SUITE load: RW-lock hold-and-wait stalls (writeCount=2 holder starved 5s; R-56 diagnostics also captured a mutator inside the mutation section while another thread held the tree write lock) | ~1 per full-suite run; 0 in isolated 10× gate | R-29 lock family (wait-rescheduling approaches exhausted, see R-26/R-28/R-29); R-56 diagnostics | **RESOLVED 2026-11-21 — the TREEOVERLAY program (task 53)**: the root cause was an ACQUISITION DEADLOCK (the INDEX-band tie order arbitrary per tx), fixed by the total acquisition order; the concurrent per-tx overlay staging fixed the phantoms (0 vs the stash-verified HEAD baseline 24810); green ×3 in the final gate. The LATENT remainder (the R-56 multi-scan walk race — the latch-held-walk experiment failed and reverted; the fix = the version-validated retry / snapshot-leaf chain) folds into 2.2.0 tasks 01/03 as a pinning target (MASTER-PLAN item 20) |
| `XdStoragePhantomReadIsolationStressTest` | read-lock contention under full-suite load | flaky in-suite only | R-13, R-18, R-58c | known family, stable green in the 10× gate |
| `XmlDataStorageMultithreadsTest` | concurrent purge vs rolled-back tx in afterEach | flaky ~1/3 in-suite (fixed) | R-18, R-21, R-31, R-57, R-58 | **FIXED** (5/5 + gate 10/10) |

## Under contention watch (2026-10-23, post-FK commits)

| Test class | Signature | Status |
|------------|-----------|--------|
| `XdStorageBTreeTargetedDeleteStressTest` (@Tag stress) | targeted deletes under heavy concurrency collect lock-deadlock/structure-anomaly exceptions on a single hot B+Tree | **RESOLVED 2026-11-29 (the PR-gate red's probe — the mechanism CORRECTED)**: the failures (the PR gate 2026-11-29 + the local sweeps ~10%) were NOT the engine and NOT the stale "budget exhaustion" hypothesis of this row — the full-log capture caught the ACTUAL anomaly: `ArrayIndexOutOfBoundsException` at the TEST'S OWN line 95, the check-then-act race on the purge pool (`CopyOnWriteArrayList.isEmpty()` then `remove(0)` — two workers saw non-empty, one took the last value, the second threw; the message missed the transient-refusal filter). Fixed: the pool = a `ConcurrentLinkedDeque`, the take = the atomic `pollFirst()`. The 2026-11-01 `IllegalMonitorStateException` storm (R-33) stays fixed as recorded; the "REBALANCE_RETRY_BUDGET exhaustion" residual note was the UNVERIFIED hypothesis — disproven by the stack. Hardening rode the same sitting: the three delete/update retry loops moved from the attempt budget to the R-54 deadline+backoff (the task-33 insert port), so the engine's storm patience no longer depends on attempt counting. Gates: the targeted-delete test ×10 isolated green + the storm set ×10 BUILD SUCCESS (was 8/10 on the same box before the fix) **SECOND MECHANISM (2026-11-30, the PR-gate red №2 — the 2-core-pinned + JaCoCo-verify emulation caught it in 6 runs):** after the pollFirst fix the red persisted on the CI 2-vCPU gate — the full-log capture caught **144 529 NPEs** (`bTree is null` at the test's reader line): the fill's commit persists the tree head as its STAGE-TIME snapshot (the W-4d-adjacent overlay/staging interplay — the durable tree held only the first 4 of 51 pairs), the storm purged those 4, the tree COLLAPSED, and the readers' `load(treeId)` answered null under the storm conditions → NPE → the anomalies. FIXES: (1) the ENGINE: the reopened multi-tree find now materializes the next-leaf STABS in its leaf walk (the R-53 discipline — a FIXWAVE regression: the keyed descent replaced the full-scan that prewarmed the chain; the reopened find returned only the first leaf's pairs — the probe: the files hold the full 24-leaf chain, the engine answered 4; red-before 4 → green-after 51, pinned by XdStorageBTreeReopenedMultiFindTest); (2) the TEST: both worker roles tolerate the post-collapse `load == null` (the designed absence) and the purge-pool race is fixed (pollFirst); (3) the storm-gate instrument: the 2-core `taskset` + the JaCoCo-verify emulation reproduces the CI-conditions red in ~6 runs where the 24-thread box never does |
| `XdStorageBTreeTargetedDeleteStressTest.testTargetedDelete_UnderHeavyConcurrency_ShouldMaintainConsistency` | **THIRD occurrence (2026-12-04, the windows leg of the perf/bugfix branch's CI): TRIAGED the same day — the mvn-log-windows artifact delivered the exact stack. THE MECHANISM: the storm's READER (`bTree.find`, the tx timeout = 100 L ms — the test's own brutal budget) hit the cold-open refresh in `findPhysical:1508` — `lockWrite(tree)` failed after 100 ms (the holder = a mutator thread; the 2-vCPU windows box deschedules the writers past the budget) → the designed MVCC-isolation refusal («Нарушение изоляции MVCC…») → the worker's transient-refusal filter did NOT recognize it (the message ≠ `does not exists`/`concurrent modification`) → the anomaly list → the red. The refusal = the R-54 discipline working (the budget expiry = the retry signal, not a structural defect). NOT the 31-notifications regression (the refusal path predates it), NOT the engine damage (the storm continued, 327 218 snapshot reads served, the purge completed, the ACID check passed) | the CI-only, windows-only, 1 of the runs | R-54, R-37, the storm-gate instrument | **FIXED (the test's classification):** the worker's transient-refusal filter gained the lock-budget family («Нарушение изоляции MVCC», «устойчивая конкуренция», «retry budget exhausted») — the designed refusals the worker retries by continuing the loop; the structural anomalies stay counted. ×6 green after the fix. THE ENGINE-SIDE LEAD (not this task): the cold-open refresh in `findPhysical` takes the TREE-level write lock — the heavier lock than the node-level one the R-38 discipline uses elsewhere; the narrowing = the noted engine design item |

| `BTreeResourceCacheIntegrationTest.testIntegration_HeavyParallelLoad_NoDeadlocksOrTimeouts` (@Tag integration) | 15 workers on one index tree: retry-budget exhaustion + latch timeouts on the hot node (id 15) | open — same family; the failures are lock-contention backpressure, no structure corruption reported. **Green ×3 in the 2.1.0 RC protocol (2026-11-22, the full suite incl. this class)** — the row stays open as the load-specific watch, not a release blocker |
| `XdStorageBTreeTargetedDeleteStressTest.testTargetedDelete_UnderHeavyConcurrency_ShouldMaintainConsistency` | **FOURTH occurrence (2026-12-08, the windows leg of the MVCCFCW branch's CI — gate/jdk21 green on the SAME commit): TRIAGED the same day via the mvn-log-windows artifact. THE MECHANISM = the 2026-12-04 family again: the storm's reader (`bTree.find`, the 100 ms budget) lost the cold-open `findPhysical → lockWrite` race to the mutators on the 2-vCPU windows box → `XdStorageReadWriteLock:226` — «Конфликт блокировок MVCC: Ресурс монопольно занят на запись другим потоком. Превышен таймаут ожидания: 100 мс» → the worker's transient-refusal filter did NOT recognize the text (the 2026-12-04 fix added «Нарушение изоляции MVCC» — a DEAD literal: that text is thrown NOWHERE in src/main; the lock's real texts are «Конфликт блокировок MVCC» at lines 226/274) → the anomaly list → the red. The engine healthy: 525,306 snapshot reads served, the storm completed, the shutdown verify OK. The branch's abort-rate amplification (the F2/F3 refusals multiply the staged-and-rolled-back windows) widens the reader's lock-loss odds — the same amplification that surfaced the CI prevObject-null red the same week | the CI-only, windows-only, 1 of the runs | R-54, the storm-gate instrument | **FIXED (the classification, hardened):** the worker's inline filter EXTRACTED into `isTransientRefusal` (a testable static predicate) + the LIVE literal «Конфликт блокировок MVCC» added (the dead one kept for the historical compatibility). Pinned red-before 2/2 by `XdStorageTargetedDeleteTransientRefusalPinTest` (the EXACT artifact texts, the negative pins: a structural anomaly and a null-message throwable keep counting). Gates: the storm + the targeted-delete neighbors green; the local emulation (2-core taskset + quick-gate) ×8 never reproduced — the family stays CI-windows-only |
| `XdStorageBTreeDuplicateInvariantTest.testConcurrentDuplicateInsertAndTargetedDeleteIsThreadSafe` | the concurrent targeted delete of a VERIFIED-EXISTING duplicate pair threw `"does not exists"` (hot_0/payload_0_6) — the silent-wrong-result class under full parallelism (200 deletes / 4 hot keys) | 1 occurrence on the CI 2-vCPU runner (2026-11-23, the gate leg; **the jdk21 leg passed the identical 1358 suite simultaneously** — the race evidence); 0/3 locally on the 24-thread box | **RESOLVED by task 32 DUPRACE** (the sound retry predicate + the leaf-chain duplicate-SPAN walk landed fec923d; 4 consecutive green nightlies 2026-11-24; the row closes with the 2.2.0 release) |

## Excluded by decision (2026-10-26, maintainer) — RE-INCLUDED 2026-11-21

**Both classes run again in every suite — the default run, `-Pquick-gate` and the nightly —
since `59ff544` (TREEOVERLAY, task 53: "stress family 6/7 green") removed their `<exclude>`
entries from the pom.** The rows below keep the decision and what was known then; any text
elsewhere that still calls them excluded is stale. Observed on one machine on 2026-11-27,
full-suite runs: `XdStorageFacadeStressTest` 26/26 green;
`XdStorageNestedTransactionIsolationStressTest` 25 green, 1 red — in the one run that shared
the box with a second Maven build — and 10/10 isolated on `main`.

| Test class | Signature | Decision |
|------------|-----------|----------|
| `XdStorageNestedTransactionIsolationStressTest` (@Tag stress) | the nested commit/rollback machinery is critical under load (latch cascades, zombie sweeps) | excluded 2026-11-08 (2c43b8c) → **re-included 2026-11-21 (`59ff544`)**. 2.2.0 task 12 closed one more gap (a nested transaction running on another thread is swept after 5 s instead of holding its parent for the whole timeout); the feature's NOT RECOMMENDED status is the maintainer's call (EMBEDDING/GUIDE/CHANGELOG) |
| `XdStorageFacadeStressTest` (@Tag stress) | the facade load flow: the historical families (hot-node latches, retry budgets, validator divergence) | excluded 2026-11-08 (2c43b8c) → **re-included 2026-11-21 (`59ff544`)**; 2.2.0 task 13 stays the record of the load investigation. **2026-11-30 (the 2-core pin, ~9% of runs): the mass-parallel insert storm counts the DESIGNED first-committer-wins refusals on the shared id-index tree record as worker failures — the test now retries the refused insert (the rollback + the same-insert retry with the backoff, the driver/task-33 canon), keeping the "all N committed" + the purge-consistency asserts intact** |

## Conventions

- A run is judged by Maven's own `BUILD SUCCESS`/`Tests run: N, Failures: M` line — **never by a
  piped grep's exit code** (the R-52 gotcha: `mvn test | grep ERROR; echo $?` reports grep's status
  and a failed build masqueraded as success until launch).
- **T-2 grouping contract** (docs/tasks/2.1.0/05): a stress class is BOTH named per convention
  (`*StressTest`, or the legacy-named `XmlDataStorageMultithreadsTest`) AND carries
  `@Tag("stress")`; integration classes live in the `integration` package AND carry
  `@Tag("integration")`. The pairing is enforced in both directions by
  `XdStorageTestGroupingContractTest` in the default run; the `release` profile excludes by tag
  since 2.1.0 (filename patterns kept as a backstop until 3.0). The `quick-gate` profile stays
  name-based — its "documented flaky families only" contract cannot be expressed with the two
  structural tags.
- Storage name + directory must be **unique per test run** (R-50 stale-dir contamination):
  `File.delete` legally fails on IDE-held files → the storage parses stale disk state → confusing
  first-save failures. Never gate test logic on `deleteDir` success.
- JMH trials that fail are **silently skipped** — count the rows in the final table
  ([BENCHMARKS.md](../BENCHMARKS.md) gotcha #1; the nightly CI job asserts 9 rows).
- Un-quarantine a family only after its R-entry records a fix with A/B evidence.
- Track-A gate (2026-10-19): **10/10 green consecutive runs of all 20 stress tests** +
  the full suite green except the in-suite BTreeStress tail (Track B3).

## 2026-11-08: the saturated-storm envelope (R-STORM-ENVELOPE, task 47's residuals)

- **Signature:** the worker lock-conflict/commit-lock-timeout failures in
  `XdStorageFacadeStressTest` (25×400 = 10,000 commits, 5 s budgets) and
  `XdStorageNestedTransactionIsolationStressTest` (8 workers, 100 ms budgets, one shared
  planet fragment); 2 failures/run, stable across runs.
- **Root cause:** the THROUGHPUT ENVELOPE, not the correctness defects — the per-record
  YAML floor (~20–50 ms/commit serialized on the shared index resources) and the
  commit-lock queue depth × the hold vs the tx budgets. The correctness families behind
  the historical reds (the disarmed phases, the zombies, the sweeper races, the barging
  starvation, the acquisition cascades) are FIXED (task 47); `Illegal state of record to
  commit` = 0 across the suites; BTreeStress green ×3.
- **Policy:** the release profile excludes the stress tag (2.1.0) — these belong to the
  nightly/perf gate (2.2.0 task 10). The FacadeStress's scale additionally assumes the
  "shadow buffer/flush orchestrator" subsystem referenced in its comments but not
  present in the source — implement that subsystem or rescale the test before expecting
  green in the default run.

## 2026-11-08 (evening): the stale-descent family FIXED (the TargetedDelete red + the BTreeStress flake)

- **Signature:** `XdStorageBTreeNode id N was deleted this transaction` /
  `trying to double delete one object ... N` in `BTreeTargetedDeleteStress`
  (deterministic 3/3 red); `IndexOutOfBoundsException: Index: 0, Size: 0` at
  `insertIntoThisNode` behind `BTreeStress`'s anomaly counter (the ~1/3 suite flake).
- **Root cause:** the worker's OWN earlier targeted-delete merge tombstoned a node's
  cache record and unlinked it from the in-memory graph, but a descent that started
  before the merge still held the link — its node-record update/delete hit the
  transaction's own tombstone (the insert path had no retry wiring at all; the delete
  path's rebalance borrow/join peers and the merge record-cleanup had the same
  exposure), and the leaf key list mutated between the position scan and the mutation
  produced the IndexOutOfBounds.
- **Fix (task 47's stale-descent pattern, estate-wide):** the tombstone hit on a node's
  own-transaction record sets the descent's retry flag (the tree-level loop re-descends
  from the root — the merge already unlinked the node, so the fresh descent lands in
  the live sibling); the merge record-cleanup is idempotent for same-transaction
  tombstones (the in-memory unlink is what matters); the leaf-list race caught as the
  same stale-descent signal.
- **Gate policy (at the time):** `FacadeStress` and `NestedIsolation` were excluded from
  the gate/default run per the status decision 2c43b8c (the throughput envelope, R-STORM-
  ENVELOPE above); their correctness coverage lives in the invariant tests; the envelope
  belongs to 2.2.0 task 10. **Superseded 2026-11-21 (`59ff544`): both are back in every
  suite — see "Excluded by decision" above.**
- **Evidence:** BTreeTargetedDeleteStress 5/5 green; BTreeStress 8/8 green (isolated);
  the full gate (951 tests): **0 failures ×3 consecutive runs, BUILD SUCCESS ×3.**

## 2026-11-08 (evening): BTreeResourceCacheIntegrationTest — the hot-key budget vs its own spec (FIXED)

- **Signature (CI 425d7e6):** 8 workers failed with "transaction ... should be rolled
  back by timeout. Object with id 13 is locked for update" — the 12-wave collision on
  one key (`(workerId + j) % 100 == 12`) exhausting a **100 ms** lock budget on the 2-core
  runner.
- **Root cause:** the test's own budget/contract mismatch — the comment specifies
  "промышленный таймаут в 15 000 мс для стабильного прохождения пиковой ForkJoin
  нагрузки" while the code passed `100L`. The lazy timeout enforcement worked as
  designed.
- **Fix:** the budget corrected to the documented 15000 ms (the queue of a 12-deep
  hot-key collision plus the disk spikes fits comfortably). Green ×3 isolated,
  957/0/0 ×2 full suites.

## 2026-11-27: CrashAndPurge — one red in the top-5 wave's gate, NOT attributed (task 08)

- **Signature (quick-gate run 2 of 3 on the task-08 tree, a quiet box):**
  `XdStorageCrashAndPurgeStressTest.testScenario1_PowerLossAndSubsequentPurge` —
  "Утечка! Найдены остаточные XdGalaxy!" after a purge that skipped **84**
  subtrees/records as "crash residue"; every skip was
  `XdStorageException: cannot load by reference object of class …XdPlanet…SimpleWrapper
  with id N` — a dangling child reference left by the hard `shutdownNow()` cut (the
  mechanism of task 2.1.0/35). Runs 1 and 3 of the same gate skipped 3 and 0 and passed.
- **The residue is timing-dependent, and the failure sat at a level no other run
  reached:** in every other full-suite run of this wave the skip count was ≤ 28 (13 runs
  on the tree WITHOUT task 08: 0–28; 2 runs with it: 3 and 0); the failing run skipped
  84 in three purge rounds.
- **Not reproduced in isolation, on either tree:** 15/15 passes WITHOUT task 08
  (`850ab69`, skips 0–30) and 15/15 WITH it (0–22); pinned to one CPU core — more
  residue — 3/3 and 3/3 (skips up to 45 and 35).
- **Status — NOT A/B-proven pre-existing, and not shown to be a regression.** By code
  reading the purge path (the reference loads, the lazy-load rollback-only mark) is
  untouched by task 08, and the wrapper classes load and work in every run; the only
  evidence of a difference is that the single red fell inside 3 runs on the new tree
  against 0 in 13 on the old one — not significant at these counts. What would settle
  it: the nightly ×3 rate watch, or a reproduction of the ≥ 80-skip residue outside the
  full suite.
- **Not quarantined.** The scenario is the release-gate proof that a post-crash purge
  returns the folder to empty; a red here must be read (which class stayed, how many
  skips), not retried blind.
## 2026-11-28: XdStorageRollbackOnlyCauseTest — the capture list read while a worker appended (FIXED)

- **Signature (CI, `main` `22ce727` — the first run of the merged `parallel-work`, job
  `windows`):** `warnLoggedOncePerTransaction_RepeatMarksNotLogged:358 »
  ConcurrentModificationException` — 1 error in 1746; `gate` and `jdk21` green on the
  same commit. Never seen on Linux.
- **Root cause:** a race inside the one test, not between tests, and not OS-specific.
  The test iterated the appender's `ArrayList` with no lock, while the appender appends
  under one. And the appender is offered more than it is asked for:
  `config.getLoggerConfig("…transaction.XdStorageTransaction")` returns the nearest
  CONFIGURED logger — `io.github.xdstorage`, the whole engine — so every WARN of every
  thread reaches the list. One does, every time, from another thread: the first
  `markRollbackOnly` arms the asynchronous rollback sweeper
  (`XdStorageTransactionManager.registerRollbackOnlyTransaction`), whose WARN is logged
  from `xdstorage-worker-1` a moment after the mark. Measured in a diagnostic copy with
  the window widened to 1.5 s: event 0 — the mark, on the test thread; event 1 — the
  sweeper, on the worker, 12 ms later. The test's loop is a handful of statements; for
  that append to land inside it the test thread must be preempted right there — which the
  Windows runner did once. The neighbouring class
  was suspected first (Windows orders classes alphabetically) and ruled out by the same
  diagnostic: no foreign thread at the class boundary, no foreign event in the window.
- **Fix:** the appender keeps the transaction logger's events only; the list is read
  through `snapshot()` under the appender's lock; the test counts the events of ITS
  transaction (logger name + transaction id).

  **The proof.** The natural timing reproduces nothing on Linux — the OLD method, 6000
  repetitions under CPU load (48 spinning threads on 24 cores, `-Xint`), 0 hits — so the
  interleaving was forced: a diagnostic copy pauses the test thread for 50 ms right after
  the iterator over the captured events is created, the pause the Windows runner imposed
  once. Old loop: `ConcurrentModificationException` in **199 of 200** (in the 200th the
  cold first worker had not logged yet). Fixed loop, same pause: **0 of 200**. The red is
  the CI run itself; the pair shows the fix removes exactly that failure.

## 2026-11-28 (later): XdStorageBackupUnderLoadStressTest — NOT a flake, an engine defect (FIXED)

- **Signature (CI, `main` `8d34020` — the second fix merged, job `windows`):**
  `theCopyHoldsWholePairsAndTheSourceReopens:117` — "the copy holds 15 pair(s), but 16 had
  committed when backupTo returned"; 1 failure in 1746; `gate` and `jdk21` green on the
  same commit.
- **It is not a flake, and reading it as one would have hidden a data loss.** The
  shutdown checkpoint of a DATA resource folded its journal under the append lock only.
  A commit of another thread that was between its phases — the redo appended, nothing
  published — was in neither the base the fold wrote nor the journal it deleted: the
  commit returned success and the record was gone at the next open. `checkpoint()`,
  `shutdown()` and `backupTo` all run that fold. The window is the other resources'
  phase-1 appends of the same commit: I/O, so wider on the Windows runner.
- **Deterministic on Linux, with no seam in the engine:**
  `XdStorageShutdownCheckpointRaceTest` parks the committing thread inside its id-index
  append by holding that journal's monitor. Before the fix: the record gone after the
  reopen; `shutdown()` returned under the commit; `transaction.commit()` after the
  shutdown wrote 368 bytes into the journal of a shut storage. After: 3/3 green.
- **Fix:** task 51 — the data resource takes its commit lock before the fold (as the
  index resources always did), the shutdown refuses new writes and waits for the ones in
  flight, and the transaction's own `commit()` is refused after the shutdown too.

## 2026-11-28 (later): three stress reds in the SHUTCKPT gates — one race in the lock's own timeout message (FIXED), two ledgered families

- **Signature.** Two reds in 8 in-suite runs on the task-51 tree, in two ledgered
  contention families: `XdStorageBTreeTargetedDeleteStressTest` — "Конфликт блокировок MVCC:
  … Превышен таймаут ожидания: 100 мс" from a READER thread (`Write-lock acquisition failed
  after 103 ms (holder thread: null …)`); `XdStorageNestedTransactionIsolationStressTest` —
  "Крах транзакционного контракта вложенности" wrapping
  `NullPointerException: Cannot invoke "java.lang.Thread.getName()" because
  "this.writeLockThread" is null`, at `XdStorageReadWriteLock.describeLockState:239`.
- **The cause, found in the lock, not in task 51.** The holder field of
  `XdStorageReadWriteLock` is volatile. The timeout message read it TWICE — "not null? then
  `getName()`" — and the holder released the lock between the two reads: what should have
  been the lock conflict (`XdStorageRuntimeException`, which both storms classify as
  backpressure) left as a `NullPointerException`, which they classify as an anomaly. The
  same NPE, from the other message (`lockRead:224`), reddened a run of the top-5 wave on
  2026-11-24 (`t35-quickgate-1`, 1379/1f); the "holder thread: null" timeout line stands in
  green runs of every tree since the baseline `d1f36d1`. Task 51 touches no lock; in
  isolation the targeted-delete storm is 0/20 red on `main` and 0/20 on the task-51 tree.
- **Fix:** each message reads the holder once (`final Thread holder = writeLockThread;`).
  Not pinned: a check-then-act on a volatile field has no seam, and a probabilistic pin
  would be a flake by construction.
- **The third red, another ledgered family:**
  `XdStorageCrashAndPurgeStressTest.testScenario1_PowerLossAndSubsequentPurge` (run 2 of the
  final gate) — "Утечка! Найдены остаточные XdGalaxy!" after 74 skips as crash residue. The
  signature the top-5 wave ledgered (its section of 2026-11-27 above: one red with 84
  skips, every other run ≤ 28). Read across 22 in-suite runs of this
  session, old and new trees alike: the test takes 3 s plus 15 s per record-lock wait it
  times out, the same on every tree; the residue is 0–35 where it passes, 84 on the top-5
  tree and 74 on this one where it fails. The shutdown's new wait logged nothing — it never
  ran out. Not attributed; not quarantined.
- **The count, as it is:** three reds in 11 in-suite runs of the task-51 trees, in three
  families; 0 in 8 on the trees before it in this session; and in the older runs 2 in 11 —
  the NPE of `t35-quickgate-1` and the residue of `t08-quickgate-2`.
- **What remains is the ledgered family itself:** under a full suite the 100 ms MVCC budget
  of a hot record times out — backpressure, counted, not red. And read this before trusting
  the targeted-delete storm's green: in every run of this session, on every tree,
  "Успешных точечных удалений пар: 0" — each delete is refused as a concurrent modification
  and skipped, so the test is a readers' storm around one hot record.

## 2026-11-28 (later): XdStorageJournalCrashRecoveryTest — the lock outlives the kill (FIXED; the record corrected 2026-12-01)

- **Signature (CI, `main` `9233725` — the fourth fix merged, job `windows`):**
  `control_AllThreeCommitsSurviveTheKill:104->visibleIds:67` —
  `XdStorageFolderLock$XdStorageInUseException: storage folder …\control is locked by another
  process — opening it concurrently corrupts the database; close the other storage first`;
  **Tests run: 1829, Failures: 0, Errors: 1, Skipped: 9**; `gate` and `jdk21` green on the
  same commit.
- **The count before the fix, as it is.** Both crash classes are on `main` since `9233725`
  (the top-5 wave), and the unfixed tree ran on the leg four times — three red, one green:

  | job `windows` of | `XdStorageJournalCrashRecoveryTest` | `XdStorageCrashAtomicityCharacterizationTest` | leg |
  |---|---|---|---|
  | `9233725`, 09:01 UTC | first open lost (`control`, 0.011 s into the method) | first open won | 1 error |
  | `11b5c85`, 10:03 UTC | first open lost (`control`, 0.009 s) | first open lost (`aCrashBetweenAppends_LeavesTheTransactionHalfApplied`, 0.007 s) | 2 errors |
  | `11b5c85`, 11:28 UTC (`schedule`) | first open won | first open lost (the same method, 0.019 s) | 1 error |
  | `900f1a0`, 14:40 UTC | first open won | first open won | green |

  In every red case the open that lost was the first open of its class after the kill, and
  every later open of the same class succeeded: the first open of a class lost 4 of its 8
  kills on the runner.
- **The holder is dead, and the message cannot say so.** The child was gone: the fixture's
  `waitFor` had returned before the open (the class ran 4.9 s in total — not the 30 s
  timeout). The message carries no `(lock file says: pid=…)` suffix, and cannot while the
  lock is held: on Windows `holderDescription` cannot read the lock file — the range lock is
  mandatory — so a LIVE holder gets the same message. Checked 2026-12-01 against a running
  `FolderLockHolderMain`: the read of the lock file is refused (a portion of the file is
  locked by another process) and the refusal carries no suffix. The absent suffix is
  evidence of nothing.
- **The cause: Windows releases a terminated process's file range locks after its process
  object is signaled.** `waitFor` returns while the `.xdstorage.lock` range the dying child
  held can still be held, and `tryLock` in that window returns null — "locked by another
  process" with no process behind it. Measured here (Windows 11, JDK 17):
  - 2026-11-28, the fixture's own probe in 20 ms steps over six lock files, 3 runs: the
    first round, started at once, found a lock held in 3/3; all six were free by the second
    round, 32–41 ms after `waitFor` returned (37/41/32 ms).
  - 2026-12-01, one lock file, a tight poll, 8 kills: the first `tryLock` after `waitFor`
    found the lock held in 6; it came free 8–19 ms after `waitFor` in five of those and
    213 ms in the sixth; in the other two the first `tryLock` was already free.

  Not measured on the runner — only that the first open lost 4 of its 8 kills there.
- **Why the engine is untouched.** A held lock cannot be told from a dying holder's lock:
  `tryLock` offers no liveness, and the lock file cannot be read while the lock is held (the
  bullet above), so its pid is not at hand either — and the library bytecode stays
  release=8, where `ProcessHandle` is not available to test it. Retrying inside `acquire()`
  would delay the S-3 loud refusal of a genuinely open folder on every platform. The crash
  fixture is the one place that knows a SIGKILL just happened, so it waits the teardown out.
  The same window stands between any process death on Windows and the next open of that
  folder: an embedder whose supervisor reopens it within milliseconds would see the same
  refusal. Not reproduced outside the fixture; whether `acquire()` should wait there too is
  the maintainer's call.
- **Fix:** the crash fixture waits the locks out before any folder is reopened —
  `XdStorageCrashedStorages.awaitLocksReleased(lockFiles, timeoutMillis)`: it probes every
  lock file (open, `tryLock`, release, close) until all come free, and fails loudly, naming
  the files, at its deadline (`LOCK_RELEASE_TIMEOUT_MILLIS`, 10 s). The probe holds nothing.
  By the POSIX lock semantics the locks die with the process there, so the wait is expected
  to return on its first probe — not instrumented on the Linux runner. (As merged in #117 the
  wait was `waitForChildLocksReleased(root, specs)`; the pins below needed the lock files and
  the deadline as arguments.) `FolderLockHolderMain` (the S-3 test's child) is not affected:
  it releases its lock with the channel before exiting — and `XdStorageS3FolderLockTest` waits
  the same way after its own `destroyForcibly()`, which costs nothing when the holder exited
  by itself.
- **Pinned (2026-12-01) — `XdStorageKilledHolderLockTest`, 12 tests.** The kernel's window
  cannot be forced; what can is its consequence for the fixture: a lock still held when the
  kill returns. `XdStorageOutlivingLockMain` holds a folder in another process from before
  the committer starts until 1.5 s after the committer's ready marker, i.e. past the kill
  (`crashAfterCommitsWithOutlivingLock`), and the fixture must not return before that lock
  is free. **The red/green pair, with the wait's call removed from the fixture** (fork run
  46707463476): on both Linux legs — `gate`, JDK 17, and `jdk21`, JDK 21 — the one red is
  that pin, `XdStorageInUseException`, and the three crash classes stay green: by the POSIX
  lock semantics nothing is red there without the wait, which is why it needs the emulation.
  On the Windows leg both that pin and the real-kill pin
  (`afterTheRealKill_EveryFolderOpensAtOnce`) are red with the original signature; on the
  desktop (Windows 11) the same two. With the wait, 12/12. The other ten pin the wait
  against the engine's own lock: held — it fails at its deadline and names the lock; released
  mid-wait — it returns long before the deadline; free from the start — at once; a missing
  lock file — nothing to wait for; one held among free — only the held one is named; after
  the wait the folder opens in this JVM (the probe holds nothing); the probe sees the
  engine's lock in this JVM and in another process; `lockFilesOf` maps every spec; a stale
  lock file of a dead process does not block the open. Mutation checks on the desktop: the
  probe's catch narrowed to `IOException` (blind to this JVM's own locks) reddens four of
  them; `XdStorageS3FolderLockTest` without the wait reddens T-KILL (below).
  **A trap met on the way:** the first cut of the emulation destroyed the holder in a
  `finally` — on POSIX that released the lock before the caller could reopen the folder, and
  the pin stayed green on all three legs of the fork with the wait gone (run 46704805086);
  on the desktop it had gone red once, by the race itself. The holder is returned alive now,
  and the caller destroys it.
- **T-KILL — `XdStorageTestKillBeforeReopenContractTest`.** A test source that destroys a
  process and spells a storage open, a folder verify or a `tryLock` after that, with the wait
  nowhere in the source, is red on every leg — the way T-PORT refuses the separator habit.
  Red on this tree with the S-3 wait removed (it names `XdStorageS3FolderLockTest.java` and
  the two lines); green with it.
- **Not covered.** T-KILL cannot see an open spelled before the kill in the source but run
  after it, nor whether the killed process held a lock at all. The real-kill pin cannot go
  red on Linux. A helper's callers are not asked to wait if the helper does — and one that
  kills and reopens without the wait is itself red at T-KILL.
- **Since the fix (read off the Actions API, 2026-12-01):** job `windows` is green in
  18 of 18 upstream runs of a tree that carries it — 10 on `main` (`1585934` to `41b61f8`,
  2026-11-28..12-01, pushes and schedules alike), 6 on the feature branches, the gates of
  the two pull requests — and in 3 of 3 attempts on the fork. The latest, `main` `41b61f8`:
  1846 run, 0 failed, 0 errors, 9 skipped, with the three classes on the fixture green
  (`XdStorageJournalCrashRecoveryTest`, `XdStorageCrashAtomicityCharacterizationTest`, and
  `XdStorageCommitMarkerAtomicityTest`, added in `69d6791`).
- **Corrected 2026-12-01.** As merged in #117 this entry said things the data did not
  support. That the leg's "first four runs" (3 red, 1 green) were this race: two of the
  three were the two defects of the sections above, and at the time only one red of this
  race had been seen. That the control failed "0.011 s into the class": that is the first
  test method's own time. That the missing holder suffix showed the holder dead. That the
  runner's window was "~100 ms" and wider than the desktop's, and that the lock "can still
  be held for tens to hundreds of milliseconds": not measured. That a kill -9 restart loop
  "would hit the same window in production": an inference, not a reproduction.

## 2026-11-28 (the 2.1.4 tag push): the jdk21 quick-gate red — the runner storm, 0/1 local reproductions

- **Signature (CI, tag `v2.1.4` `6d0878a`, run 46157362693, job `jdk21`, the
  "Push/PR — quick-gate profile on 21" step):** red. gate green, **windows green for
  the first time on a push**, nightly skipped (schedule-only). The failing test's name
  is unrecorded — the job logs are maintainer-only and no jdk21 surefire artifact was
  uploaded for this run.
- **Not reproducible locally on the identical tree, the same profile, the same JDK:**
  `mvn test -Pquick-gate` on `6d0878a` with JDK 21.0.7 — 1727/0f/0e/7s, BUILD SUCCESS,
  zero failures. Every full-suite run of the release session (1727 ×2 on main, the
  release profile 1677/0f/0e/5s) also ran on the local JDK 21 default — the tree is
  JDK-21-green across the whole session.
- **Attribution:** the runner-side scheduling storm — the same class as the task-51
  PR's one-off jdk21 red (0/17 local reproductions, ledgered above). No release impact:
  the release workflow itself succeeded and 2.1.4 is verified on Central.
- **Action:** none for the artifact. The push-leg stress policy stays the open
  decision (task 10/47). "Re-run failed jobs" on the run is expected green.

## 2026-12-05 (later): the gate red with NO test phase — Maven Central's 429 (the infra blip, NOT a flake family)

- **Signature (CI run 128202484323, the writeattr branch `a4c103d`, the gate leg):**
  BUILD FAILURE with no `Tests run` line — `maven-jar-plugin:3.4.2` could not be
  resolved from Central: **HTTP 429 Too Many Requests**. The gate = the only leg that
  builds JARs (`mvn clean verify`; jdk21/windows run the test-scope profiles, so they
  never touch the jar plugin — that's why they passed on the same sources).
- **Reading:** the runners have no `~/.m2/repository` cache (the setup-java cache =
  the Maven distribution only), so every job re-downloads the plugin universe; one
  gate hit Central's rate limit mid-burst. The code and the tests are uninvolved.
- **Action:** re-run the failed job = expected green. The optional hardening = the
  `~/.m2/repository` actions/cache in ci.yml (cuts the 429 exposure and the wall) —
  the maintainer's call.

## 2026-12-05: the nested-tx storm red — the snapshot race on the live node lists (FIXED; task 66 NODESNAP)

- **Signature (CI run 128128350679, the writeattr branch `81b1fd2`, gate leg):**
  1907/1f/0e/7s — `XdStorageNestedTransactionIsolationStressTest
  .testMVCC_ParallelNestedTransactions_ShouldMaintainACID:191` («МВСС-ЯДРО СЛОМАЛОСЬ…»).
  windows (1907/0f/0e/10s), jdk21 (1907/0f/0e/7s) and agent-lifecycle (ALL PHASES GREEN)
  green on the same run. The gate log = the `tail -100` only — no worker stacks; the
  surefire artifact is auth-gated.
- **Reproduced locally on the identical tree:** the 2-core-pinned single-test hammer,
  1/12 red — `ArrayIndexOutOfBoundsException: Index 126 out of bounds for length 126` at
  `LinkedList.toArray → SynchronizedCollection.toArray →
  XdStorageYamlBlockContainersWriter.writeCollectionInline:132`, mid the commit-phase
  dump of `indexes/XdStorageBTreeNode/XdStorageBTreeNode-140.yaml`, surfaced through the
  worker as «Крах транзакционного контракта вложенности» → the anomaly (correctly: the
  commit FAILED, not a lock budget).
- **A/B on main (`981b835`, the same pin): 3/12 red** — pre-existing on main since the
  FKWRITE-21 leafscan round; the CI run's tree (the writeattr branch: the emitter indent
  cache + the escape fast-path only) exonerated. The probe round additionally caught the
  SECOND reader: `XdStorageCollectionCloner.cloneCollection:76` — the same AIOOBE at the
  commit-time clone, unmonitored even before the leafscan.
- **The mechanism (proven to the frame):** the R-43 contract = the node lists are
  synchronized wrappers, the readers snapshot under the list monitor, the mutations hold
  it. The leafscan's raw-iterator cursor (`keyIt.add` — the insert-before paths) and the
  pre-existing split/delete `iterator.remove()`s mutate the RAW LinkedList WITHOUT the
  monitor → the snapshot grows/shrinks mid-walk (the AIOOBE, or the silent null tail =
  the torn node file). The node write lock does not cover the pair: the dump takes no
  node lock (R-27 infra relaxation) — it serializes an EARLIER mutator's transaction
  while a LATER mutator inserts.
- **Fix (task 66):** the list monitor wrapped at ALL 14 iterator mutation sites
  (the leafscan adds ×2 pairs, both split transfers, both delete paths) + the cloner
  snapshot under the collection's monitor. Pins `XdStorageNodeListSnapshotRacePinTest`
  ×3: RED-BEFORE (the surgical stash → 96 AIOOBE crashes in the dump leg, the split leg
  red, the cloner leg red) → GREEN. The storm hammer pre-fix 1/12 → post-fix 0/12.

| `XdStorageW1JournalTest.testTornTailDiscarded` | the while-open copy (the crash proxy) catches the ID-INDEX base file mid-write → the torn `indexes/<Class>/index.yaml` → the loud S-1 refusal at the reopen | **CLOSED 2026-12-04 (IDXREC 55, the rebuild-from-data landed)**: the row was the FINDING, not the flake — the torn index base now RECOVERS (the journal replay, then the rebuild from the data fragments; the pins in `XdStorageIndexRecoveryGapPinTest`), so the W1 premise (the copy replays clean) holds for the INDEX path too | R-1, R-50 | The recovery matrix: the intact journal replays; the emptied journal + the torn base rebuilds from the data; the data destroyed = the loud refusal (nothing recoverable). |
| `XdStorageForeignKeyChurnStressTest.parentDeleteRacesChildAttach` | the Windows CI runner: the racers' engine-write retries under the delete/attach race exceeded the 120s `future.get` budget; `shutdownNow` interrupt does not stop the engine-op retry loops → «load workers did not stop» (the suite 2219/1f on 2026-12-12; the Linux green the same day) | ~1 isolated Windows run (fixed) | R-59 (the racer budget 120 → 240, the Windows-CI headroom aligned with the method-level @Timeout(240)) | **FIXED** (the local green 2.2s) |
| `XdStorageForeignKeyChurnStressTest.churnKeepsTheRelationWhole` | **TWO occurrences, one day (2026-12-15), two mechanisms, ONE disease.** (a) the LOCAL full-suite gate2-2: the sibling stress class's chronic wrapper-compile refusal amplified 3x in that one JVM (32k -> 102k javac-fail log lines, 2.6 -> 8.4 min of forked javac) starved the racers. (b) the CI **jdk21 leg** (the gate/windows legs green the same hour): the racers' OWN disease — the storm budget (STORM_BUDGET_MS = 6s) is checked only BETWEEN ops, while each op retries up to MAX_ATTEMPTS = 200 x (a full transaction bounded by TX_TIMEOUT_MS = 2s + the backoff sleep); under the 2-vCPU runner's descheduling the refusals multiply («UPDATE refused (read-version check)» x437, «record locked» x130 in the surefire XML) and a worker grinds ONE op far past every budget — the storm stays silent past its own window, runConcurrently's future.get(180s) and the JUnit @Timeout(240) all fire (elapsed 270s; the `[fk-churn] storm=` line never printed). The R-59 mechanism again («the engine-op retry loops ignore the interrupt»), now with the deadline-check hole: the R-59 fix raised the future.get budget but left the retry loops unbounded by the storm window | the local: 1 of 5 identical executions; the CI: 1 of the legs (the gate + windows green on the SAME commit) | the surefire XML's 713KB system-out (the refusal counts, the trickle timeline 11:57->12:00 at ~50 lines/min), the CI leg logs (the gate BUILD SUCCESS, the jdk21 11 min for 2250), the constants (6s budget vs 200 attempts x 2s tx) | **FIXED (the test's budget structure):** `rig.write` gained the deadline-aware overload — the retry loop yields the op at the storm deadline (nothing committed, the tx rolled back in the finally, the worker exits honestly); the storm call passes its deadline and breaks on the yielded op. The storm = <=6s + one 2s-bounded attempt even on a 5x slower box; the other callers keep the infinite-deadline form. The wrapper-storm amplification (mechanism (a)) keeps its own fix candidate: a negative cache in the generator for the refused nested entities |
| `XdStorageCrashUnderLoadStressTest.killUnderConcurrentCommitsKeepsAtomicityDurabilityAndConservation` | the Windows CI runner: the kill lottery landed inside the per-record journal write window (the journal appended, the base file not yet created) → the ORPHANED JOURNAL litter survives the reopen + the load + the shutdown → the verify verdict WARNINGS against the strict-OK assert (the suite 2240/1f on 2026-12-12; the Linux green the same day; the replayability + the invariants held — only the litter verdict failed) | ~1 isolated Windows run (the kill-point lottery; not reproducible on demand) | R-60 (the honest post-kill bar: the verdict never CORRUPT (asserted per round) and every finding = the ORPHANED JOURNAL family; the strict OK remains the no-kill control's contract; the DISCARD SWEEP that would clean the dead journals = the designed-open P2-1 recovery work — the durability map) | **ACCOMMODATED** (the engine clean; the strict-OK expectation = the over-strict kill-window contract until P2-1 lands) |

## The RC annotations

- **2.2.0 RC (2026-12/07, the commit tagged `v2.2.0`)**: the FULL suite ×3 consecutive
  green (2015/0f/0e each, `mvn clean test`); the ledger families did not fire in any of
  the three runs. The kill-9 recovery walk = the consistent replay (the exact committed
  count, 100% integrity; the id-counter's orphaned-journal WARNINGS = the replay-heals
  tolerance). The BTreeResourceCacheIntegrationTest row stays OPEN as the load-specific
  watch (not fired in the RC runs). The DUPRACE row = RESOLVED by task 32 (this release).
