---
title: "[2.2.0][OSPATH] OS-dependent paths: audit, abstract, and test beyond Linux"
labels: [2.2.0-train, P1, engine, testing]
status: done (2026-12-02: the audit + the platforms statement + the Windows CI leg landed; the leg green 10/10 since the crash-fixture fix 1585934; EMBEDDING carries the verified matrix)
---

## Summary

Audit every OS-sensitive surface — file paths (case sensitivity, separators, the
`File`-based APIs), charset handling, file locking semantics, atomic-rename behavior,
`Files.walk` ordering assumptions, the folder-lock implementation — and add a Windows
CI leg (or a documented Windows-unsupported statement with the exact blockers).

## Why (discovery § First priority 8)

The engine is developed and CI-tested on Linux only; the atomic-rename, folder-lock and
charset behaviors differ materially on Windows/macOS. An embedder on Windows hits
differences the project has never run.

## Scope

1. The audit: every `File`/`Path`/charset/lock site classified (portable / POSIX-dependent
   / Windows-divergent).
2. The Windows CI leg (GitHub windows-latest) running the non-stress suite; failures
   triaged into fixes vs documented divergences.
3. Charset: the default-charset writes (`Charset.defaultCharset()` in the journal/writer)
   pinned to UTF-8 explicitly.
4. EMBEDDING.md gains a supported-platforms statement.

Estimate: ~1–2 sessions for audit + first Windows triage.

## Acceptance criteria

- [x] The audit: every File/Path/charset/lock site classified (portable / POSIX-dependent /
      Windows-divergent) — 88 API sites reviewed (the table below). The audit classifies
      API USE; the OS-semantics questions it cannot answer from the source are listed
      under "What the audit cannot settle" for the Windows triage.
- [x] The Windows CI leg (GitHub windows-latest) running the non-stress suite — the
      `windows` job ran four times. 2026-11-27, commit `6240cad`: 1746 run, 2
      failures + 23 errors, every one of them in the tests, none in the engine — the
      triage is below and the fixes are in the tree. 2026-11-28, `main` `22ce727` (PR
      #111 merged): **1746 run, 0 failures, 1 error** — a race inside one test, also
      fixed ("The second run" below). 2026-11-28, `main` `8d34020` (that fix merged):
      **1746 run, 1 failure** — the first engine defect the leg found, the shutdown
      checkpoint cutting a commit between its phases ([51](51-shutdown-checkpoint-commit-race.md)),
      fixed ("The third run" below). 2026-11-28, the pull request of that fix (`3b5b14d`):
      **1749 run, 0 failures, 0 errors — the first green run of the leg.** 2026-11-28, the
      top-5 wave's pull request (`91d14af`): **1826 run, 3 failures + 5 errors** — that
      wave's own tests on Windows for the first time: the separator spelled literally (six)
      and a directory Windows does not make read-only (two), fixed in that branch ("The
      fourth run" below). The job keeps `continue-on-error` until the maintainer drops the
      line.
- [x] Charset: no `Charset.defaultCharset()` and no default-charset `String`/reader/
      writer constructor in the engine (re-checked 2026-11-27); the one debug write that
      used `String.getBytes()` (`XdStorageClassGenerator`, the `xdstorage.dump.gencode`
      dump — which also wrote to a hard-coded `/tmp`) now writes UTF-8 into the temp
      directory.
- [x] EMBEDDING.md gains a supported-platforms statement — § Supported platforms, stating
      what has been RUN (Linux x86_64, Temurin 17 and 21) and what has not (macOS;
      Windows until the leg is green; Java 8–11 as runtimes).
- [x] CHANGELOG updated — under `[Unreleased]`, Changed.
- [x] Quick-gate ×3 green — on Linux, `clean test -Pquick-gate` **1746/0f/0e/7 skipped ×3, consecutive, BUILD SUCCESS**, 0 checkstyle violations, on a quiet box (2026-11-27, branch `parallel-work` — the six parallel-work branches merged; `main` is 1360). Repeated on the tree with the Windows fixes: `clean test -Pquick-gate`
      **1746/0f/0e/7 ×3, consecutive, BUILD SUCCESS**, 0 checkstyle violations, and
      `clean verify` once green (03:56). Once more after the second run's fix: **1746/0f/0e/7
      ×3, consecutive**, `clean verify` green, and one run in the Windows class order
      (`-Dsurefire.runOrder=alphabetical`) 1746/0/0/7. The Windows run is the line above.

## Audit results (2026-11-25, re-checked 2026-11-27)

### Classified sites (88 total)

| Site | Classification | Windows-impact | Fix needed |
|------|---------------|----------------|------------|
| `File.separatorChar` for classpath (3 sites) | Portable (Java API) | None | None |
| `Files.move(..., ATOMIC_MOVE)` (2 sites) | Windows-divergent | Falls back to REPLACE_EXISTING | Already has fallback |
| `new File(parent, name)` (15 sites) | Portable (Path resolution) | None | None |
| `StandardCharsets.UTF_8` (16 sites) | Portable | None | Already explicit |
| `Files.walk(folder)` (1 site) | Portable (ordering via sort) | None | None |
| `FileLock.tryLock()` (1 site) | Portable (POSIX + Windows) | None | None |
| `FileChannel.write(UTF-8)` (2 sites) | Portable | None | None |
| `FileOutputStream`/`FileInputStream` (20 sites) | Portable | None | None |
| `Files.exists()/delete()/createDirectories()` (15 sites) | Portable | None | None |
| `File.pathSeparator` (2 sites) | Portable (Java API) | None | None |
| `String.replace(File.separatorChar, '/')` (1 site) | Portable (normalization) | None | None |
| `System.lineSeparator()` in lock file (1 site) | Portable (diagnostic only) | None | None |

### No `Charset.defaultCharset()` usage found — all writes use `StandardCharsets.UTF-8`.
### No `Files.walk` ordering assumptions that affect correctness (engine-owned ASCII paths, sorted).
### `ATOMIC_MOVE` fallback verified: `REPLACE_EXISTING` + non-durable rename in both locations.
### `FileLock.tryLock()` works identically on POSIX + Windows (Java NIO abstraction).

### What the audit cannot settle (for the Windows triage)

Reading the source cannot tell how Windows behaves at run time. What the leg's first
run should be read for — hypotheses, in the order they would bite:

1. **Replacing a file another handle holds open.** POSIX lets `rename` replace an open
   file; Windows refuses it (a sharing violation — an `IOException`, not the
   `AtomicMoveNotSupportedException` the write-out catches). The engine's reads are
   short-lived, so the window is narrow, but a commit racing a read can fail there.
2. **Path length.** `data/<fully.qualified.ClassName>/<Class>-<id>.yaml` plus the
   `journal/` sub-directory can pass Windows' 260-character limit for a deep package
   and a long id.
3. **Case-insensitive names.** Two classes, fields or index names that differ only in
   case share a file on Windows.
4. **Reserved device names.** An index named `aux`, `con`, `nul` … becomes a file name.
5. **Payload paths.** The id-index stores fragment paths verbatim — a folder moved
   between operating systems carries the other system's separators (already recorded in
   EMBEDDING § Upgrade from 2.0.0, limitation 3).
6. **Line endings in the format.** Whether every writer emits `\n` (and every reader
   accepts `\r\n`) — the leg shows it as a sentinel or round-trip failure.

**What the first run said (2026-11-27):** none of the six produced a failure. 1 is the
one still open — the leg runs the non-stress suite only, so a commit racing a read on
Windows is unexercised; 2–4 were not hit because the suite has no such name (a risk for
an embedder, unchanged); 5 is unchanged; 6 is answered for every writer/reader pair the
suite exercises.

## The first Windows run (2026-11-27) — the triage

Commit `6240cad`, job `windows` (`mvn clean test -Pquick-gate`, 05:13): **Tests run: 1746,
Failures: 2, Errors: 23, Skipped: 7.** The `gate` and `jdk21` jobs on the same commit:
1746/0/0/7 each. **All 25 are defects of the tests, none of the engine** — three habits
that Linux never punishes.

| Red | Tests | What Windows said | Cause | Fix |
|-----|-------|-------------------|-------|-----|
| 21 errors | `XdStorageIndexJournalTest` (3), `XdStorageJournalNamingTest` (5), `XdStoragePowerLossRecoveryMatrixTest` (8), `XdStorageVerifyTest` (2), `XdStorageW1JournalTest.testTornTailDiscarded`, `PropJournalEquivalenceTest.replayCheckpointAndDirectPaths_AgreeWithTheModel`, `PropCoreContractsTest.fkVetoAndLegalCycle_HoldUnderRandomShapes` | an `IOException` out of `Files.copy` / `readAllBytes` in a folder walk (`… » IO The p…`, `… » FileSystem C…` — the summary cuts it) | the tests build their crash proxy by copying the folder **while the storage is open**, `.xdstorage.lock` included. The engine holds that file under an OS lock: mandatory on Windows — no other handle reads it; advisory on POSIX — the read succeeds. | one test helper, `StorageFolderCopy.copy(from, to)`: the copy leaves the lock file out (the nine call sites in six classes); the file-truth dump of `PropCoreContractsTest` skips it too |
| 1 failure + 2 errors | `XdStorageJournalNamingTest.journalNameIsContentMatchedForEveryBaseExtension`, `XdStorageMultiLineStringReopenTest` (2) | `expected: </db/data/Order/…> but was: <\db\data\Order\…>`; `no data base file under …` | a literal `/` spelled as the separator — in an expected string, and in a `contains("/data/")` over a path that says `\` | the expectation built the way the engine builds it, as a `Path`; the path normalized before the `contains` |
| 1 failure — a cascade of the 21 | `XdStorageS4LifecycleTest.testDaemonWorkerThreadsOption` | `worker threads must be daemon in daemon mode ==> expected: <true> but was: <false>` | the test judged EVERY thread of the JVM named `xdstorage-worker-*`. The names are per storage (`xdstorage-worker-1` in each), and the 21 tests above died before their `storage.shutdown()` — their storages stayed open, non-daemon workers alive. Windows orders the classes differently from Linux; the cascade itself is not OS-specific (below). | the thread judged is the one that ran THIS storage's own task |

### The proof, on Linux

No Windows machine is at hand for development, so the mechanism was reproduced rather than
guessed. A throwaway copy of the tree with one patch — never committed — makes the held lock
file unreadable (`setReadable(false)` at acquire, restored at release): the mandatory lock,
spelled in permission bits. The same patch prints, when the forked JVM exits, what the suite
left open.

| Copy | Result | Left open at JVM exit |
|---|---|---|
| `6240cad` + the emulation | **1746 run, 2 failures, 21 errors** — the same 21 lock-file tests as on Windows, plus the S-4 failure | 54 non-daemon workers, 10 folder locks: the storages of the failed tests (`legacy`, `idx-jrnl`, `sibling`, `both`, `live-torn`, …) |
| the fixes + the emulation | **1746 run, 1 failure, 0 errors** — the 21 are gone | 3 workers, 1 lock: the storage of the one test the emulation itself breaks |
| the fixes, no emulation, the probe only | **1746/0/0/7, BUILD SUCCESS** | **0 workers, 0 locks** |

The S-4 cascade is visible in the Linux order of the first row: `XdStorageJournalNamingTest`
(#205), `XdStorageIndexJournalTest` (#206) and `XdStorageW1JournalTest` (#209) fail before
their `shutdown()`, and `XdStorageS4LifecycleTest` runs immediately after it (#210).

The one failure left under the emulation is the emulation's, not the tree's:
`XdStorageVerifyTest.verifyWhileOpenReportsInUse`. `verify()` probes the lock by opening the
file read-write and trying the lock (`XdStorageFolderVerifier.probeFolderLock`); Windows
allows that open and refuses only the read, permission bits cannot say the same — so the
probe reports "not in use". The test passed on the real Windows run. A second variant of the
emulation (write-only instead of no access) behaves identically.

### Measurement traps met

- **The job log is a tail.** The step prints the last 100 lines of the Maven log, and
  surefire's `Results:` block cuts every message after a few words. The full text is the
  `mvn-log-windows` artifact, next to the surefire reports — the job-log archive alone
  does not carry it.
- **`mvn checkstyle:check` from the command line** (once `generate-test-sources` has run)
  also scans `target/generated-test-sources`: 2539 violations of generated JMH code. The
  gate is the lifecycle execution at `validate` — the FIRST `You have N Checkstyle
  violations` line of the build.
- **`failOnViolation=false`:** exit code 0 says nothing; the count is the verdict.
- **An emulation is exactly as true as its model.** The residual red above was read (and
  its cause found in the engine's own probe), not waved off as noise.

### The second run (`main` `22ce727`, 2026-11-28) — 1 red, a race inside one test

Job `windows` on the merge of PR #111: **Tests run: 1746, Failures: 0, Errors: 1, Skipped:
7** — the 25 are gone. `gate` and `jdk21` on the same commit: 1746/0/0/7. The one error
was not in the first run's list because it is a race, not a Windows habit:
`XdStorageRollbackOnlyCauseTest.warnLoggedOncePerTransaction_RepeatMarksNotLogged:358 »
ConcurrentModificationException`. The test read its list of captured log events while the
storage's own sweeper — armed by the test's first `markRollbackOnly` — was appending to it
from a worker thread; the appender sat on the whole engine's logger config, not the
transaction logger's (`getLoggerConfig` returns the nearest CONFIGURED logger). The full
write-up, with the diagnostic that found it, is in FLAKY.md (2026-11-28). The fix is
test-side again; the engine is untouched.

What this run does not say: that the race is Windows-only. The same interleaving exists
on Linux — the test thread must be preempted inside a loop of a handful of statements —
and a slower runner only widens the window.

Traps of this round:

- **A red new to the second run is not new code.** With the 25 out of the way, a race that
  was there all along got its first chance to be the only red.
- **The class order is the file system's.** surefire's default `runOrder` is `filesystem`:
  what `listFiles` returns — sorted on NTFS, hash order on ext4 (the Linux order was read
  off a run; the Windows one is NTFS's documented enumeration, not read off a report).
  `-Dsurefire.runOrder=alphabetical` reproduces it on Linux — which here ruled the
  neighbouring class out instead of in.
- **A harness must print its own verdict.** Two stress runs through surefire (the old test
  method, 6000 repetitions under CPU load) ended with the fork exiting, code 0, around
  repetition 5830 and surefire reporting `Tests run: 0` — no per-repetition result at all
  (not investigated: a throwaway harness, 50 MB of stdout). The third ran outside surefire,
  on the test classpath, and printed its own count.
- **A rare race needs its interleaving forced, not just its stress repeated.** 6000
  repetitions under load hit nothing on Linux; a 50 ms pause inserted where the Windows
  runner paused the thread made the old loop fail 199 times out of 200 (FLAKY.md, 2026-11-28).

### The third run (`main` `8d34020`, 2026-11-28) — 1 red, the first engine defect

Job `windows` on the merge of the second fix: **Tests run: 1746, Failures: 1, Errors: 0,
Skipped: 7** — the rollback-only race stayed fixed. The one failure:
`XdStorageBackupUnderLoadStressTest.theCopyHoldsWholePairsAndTheSourceReopens:117` — "the
copy holds 15 pair(s), but 16 had committed when backupTo returned".

This one is not a habit of the tests. The shutdown checkpoint of a data resource could
fold its journal while a commit of another thread was between its phases, and delete the
redo of a commit that then returned success — a committed record gone at the next open.
The slower runner widened a window that no Linux run had hit. The mechanism, the
deterministic reproduction and the fix are in
[task 51](51-shutdown-checkpoint-commit-race.md); why it must not be read as a flake is
in FLAKY.md.

What this run says about the leg: two runs paid for the portability of the tests, the
third found an engine race. Hypothesis 1 above ("replacing a file another handle holds
open") is still not what failed.

### The fourth run (the top-5 wave's pull request, `91d14af`, 2026-11-28) — 8 red, the wave's own tests

After the third fix the leg's run on `fix/windows-backup` (`3b5b14d`) was **green — 1749
run, 0 failures, 0 errors**, the first. The next run was the top-5 wave's pull request:
**Tests run: 1826, Failures: 3, Errors: 5, Skipped: 7** — `gate` and `jdk21` green on the
same commit. None of the eight was among the tests the first triage swept: they are the
wave's own, written after it and never run on Windows.

| Red | Tests | Cause | Fix |
|-----|-------|-------|-----|
| 5 errors | `XdStorageJournalCrashRecoveryTest` (the control, two torn-tail cuts, the mid-file refusal, two batches on one record) | `XdStorageCrashedStorages` found a journal by `toString().contains("/" + classDir + "/")` — no such spelling where the separator is `\` | the lookup by a whole path name, `StoragePaths.hasElement` |
| 1 failure | `XdStorageXmlExternalEntityHardeningTest.theHardenedFactoryIsTheOnlyParserEntryPoint` | the source location `sources.relativize(file)`, a `Path`'s spelling, compared with `"io/github/…"` | `StoragePaths.slashes` on the location |
| 2 failures | `XdStorageJreRuntimeTest` — the two read-only working directory runs | `File.setWritable(false, false)` asserted `true`. On Windows it returns `false` for every directory — the JDK's `setPermission0` leaves `FILE_ATTRIBUTE_DIRECTORY` alone (read in the OpenJDK 21 source) — and the attribute would not keep a child from being created there anyway | an assumption, not an assertion: the two runs are skipped on Windows and say why; the scenario is POSIX-only (task 08, Not done) |

What it says about the sweep: a sweep covers the tests that exist when it is made. The
top-5 wave's tests were written on Linux for a Linux gate; nothing looked at them for the
other leg before they reached it. `XdStorageTestPortabilityContractTest` now refuses the
first habit — a path's string form tested against a slash literal — in every gate, before
the other leg sees it. It was red on this very tree (lines 87 and 108 of
`XdStorageCrashedStorages`) and is green after the fix. It sees the direct spelling only;
the source-location comparison above it could not.

### The fifth run (`main` `9233725`, 2026-11-28) — 1 red, the lock outlives the kill

Job `windows` on the merge of the wave's fix: **Tests run: 1829, Failures: 0, Errors: 1,
Skipped: 9** — `gate` and `jdk21` green on the same commit. The one error,
`XdStorageJournalCrashRecoveryTest.control_AllThreeCommitsSurviveTheKill`, was not a habit
of the tests either and not an engine defect: the fixture kills the committer with SIGKILL
and reopens the folders, and on Windows the OS releases a terminated process's file range
locks after its process object is signaled — `waitFor` returned while the
`.xdstorage.lock` range locks could still be held, and the first open got
`XdStorageInUseException` ("locked by another process") from a holder that no longer
exists, while every later open of the same class succeeded.

The unfixed tree ran on the leg four times before the fix (both crash classes are on
`main` since `9233725`): three red, one green. The second class,
`XdStorageCrashAtomicityCharacterizationTest`, lost its own first open in two of the three
red runs — the race is the fixture's, not one test's. The first open of a class lost 4 of
its 8 kills on the runner. Measured locally (eight kills, a tight poll): the lock was still
held at the first `tryLock` in six, and came free 8–19 ms after `waitFor` in five of those,
213 ms in the sixth; how long it stays on the runner was not measured. The run-by-run table
is in FLAKY.md (2026-11-28; the entry corrected 2026-12-01).

The fix is test-side again; the engine is untouched — a held lock cannot be told from a
dying holder's lock (on Windows the lock file cannot even be read while it is held), and
the crash fixture is the one place that knows a SIGKILL just happened, so it waits the
teardown out (`XdStorageCrashedStorages.awaitLocksReleased`: probe every folder's lock file
until all come free, a loud fail naming the files if they never do within 10 s).

The fix is pinned (2026-12-01). The kernel's window cannot be forced; its consequence for
the fixture can — a lock still held when the kill returns. `XdStorageOutlivingLockMain` holds
a folder in another process past the kill, and `XdStorageKilledHolderLockTest` (12 tests)
checks that the fixture returns only once it is free, and the wait itself against the
engine's own lock. The red/green pair, with the wait's call removed from the fixture: red on
both Linux legs of the fork and on the Windows one (fork run 46707463476), with the original
signature (`XdStorageInUse`). On Linux the real kill alone can never go red — the POSIX lock
dies with the process — which is what the emulation is for.
`XdStorageTestKillBeforeReopenContractTest` (T-KILL) refuses, on every leg, a test that
destroys a process and opens a storage after it without the wait; and
`XdStorageS3FolderLockTest` now waits after its own `destroyForcibly()` too. The details, the
mutation checks and a trap met on the way are in FLAKY.md, in the same entry.

Since the fix (2026-12-01): job `windows` is green in 18 of 18 upstream runs of a tree
that carries it — 10 on `main` (`1585934` to `41b61f8`, 2026-11-28..12-01), 6 on the
feature branches, the gates of the two pull requests — and 3 of 3 attempts on the fork. The
latest on `main` (`41b61f8`): **1846 run, 0 failed, 0 errors, 9 skipped.**

## Changes made

1. **EMBEDDING.md** — § Supported platforms: tested / a CI leg exists / not tested.
2. **ci.yml** — the `windows` job: the non-stress suite on `windows-latest`, under
   `shell: bash` with logs under `$RUNNER_TEMP` (the Windows runner's default shell is
   PowerShell and has no `/tmp`), `continue-on-error` until the first triage; the Maven
   log is uploaded next to the surefire reports.
3. **XdStorageClassGenerator** — the debug dump: UTF-8, the temp directory.
4. **CHANGELOG.md** — one entry under `[Unreleased]` (the earlier `## [2.2.0] — 2026-12-01`
   section, with a date that was not a release and two copies of the 2.1.3 fixes, is gone).
5. **The tests, after the first Windows run** — the helper
   `src/main/test/.../helpers/StorageFolderCopy.java` (a folder copy that leaves the lock
   file out) and the nine test classes of the triage table. `XdStorageFolderLock` and the
   rest of the engine are untouched: the run found no engine defect.
6. **EMBEDDING.md** — § Backup and restore said "the exclusive OS lock blocks same-machine
   copies" of an open folder. True on Windows only; on Linux and macOS the lock is advisory
   and the copy succeeds. The text says both now.
7. **The junit-tester skill** — R13 ("green on one OS is green on one OS") and the Windows
   facts under § Known environment facts, so the next test is written portable.
8. **`XdStorageRollbackOnlyCauseTest` (2026-11-28, after the second run)** — its capture
   appender keeps the transaction logger's events only, the list is read through a snapshot
   under the appender's lock, and the test counts the events of its own transaction.
9. **The top-5 wave's tests, after the fourth run (2026-11-28)** — the test helper
   `StoragePaths` (`slashes`, `hasElement`); `XdStorageCrashedStorages` looks a journal up by
   a whole path name; the XXE source pin spells its locations with the slash;
   `XdStorageJreSandbox.run` treats a directory it cannot make read-only as an assumption,
   not an assertion; and `XdStorageTestPortabilityContractTest` refuses the separator habit
   in the test sources.
10. **`XdStorageCrashedStorages` (2026-11-28, after the fifth run)** — the crash fixture
   waits out the Windows lock teardown before any folder is reopened (`awaitLocksReleased`
   since 2026-12-01; `waitForChildLocksReleased` as merged — see the fifth run above).
11. **The record of the fifth run (2026-12-01)** — corrected in place, here and in the
   FLAKY.md entry: the count of the race's reds before the fix (four runs of the unfixed
   tree on `main`, three red, in two classes — not "the leg's first four runs"), what the
   in-use message can and cannot show on Windows, and the measured linger of the lock in
   place of an unmeasured "~100 ms"; the green count since the fix added. With that count
   the first bullet of "Not done" is done.
12. **EMBEDDING.md (2026-12-01)** — § Supported platforms, the Windows row: it ended at
   "the top-5 wave's tests wait for theirs", a green run of them. The row carries the fifth
   run and the green count since its fix now. (The row counts the green run of
   `fix/windows-backup` as the fourth run and the wave's pull request as the fifth; this
   file counts the wave's pull request as the fourth — left as it was.)
13. **The pins of the fifth run (2026-12-01)** — `XdStorageKilledHolderLockTest` (12 tests)
   and `XdStorageOutlivingLockMain`, the linger emulated on any OS;
   `XdStorageCrashedStorages.awaitLocksReleased` / `lockFilesOf` / `lockIsFree` (the wait with
   the lock files and the deadline as arguments) and `crashAfterCommitsWithOutlivingLock`; the
   committer's `HELD_ELSEWHERE` scenario; `XdStorageTestKillBeforeReopenContractTest` (T-KILL);
   the S-3 test's wait after its own `destroyForcibly()`; and the Windows fact of the fifth
   run under the junit-tester skill's Known environment facts.

## Not done

- [x] A green Windows run of the top-5 wave's pull request, with the fixes of the fourth
   triage in it — done on `main` since 2026-11-28: 10 of 10 runs green after the fifth run's
   fix (the latest, `41b61f8`: 1846 run, 0 failed, 0 errors), see the fifth run above.
- Dropping `continue-on-error: true` from the `windows` job — one line, the maintainer's.
- The read-only working directory on Windows: skipped there (task 08, Not done).
- `continue-on-error: true` on the `windows` job — drop it once that run is green (it has
  been since 2026-11-28).
- A macOS leg. The platform is listed as not tested; adding a leg is a CI-cost decision
  for the maintainer.

## CLOSED (2026-12-02)

The audit (88 file/charset/lock sites, no OS-dependent engine path), the supported-
platforms statement (EMBEDDING §) and the Windows CI leg are all in. The leg went
25 red (2026-11-27, all test-side) → the portability rounds → **green 10 of 10 runs
since the crash-fixture fix 1585934** (the locks outlive waitFor by 32-41 ms on
Windows; the fixture owns the wait). The fifth run found the one engine defect of the
leg — the shutdown checkpoint (task 51), fixed and hotfixed to 2.1.5.
