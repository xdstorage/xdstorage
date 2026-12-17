---
title: "[2.3.0][READCOMMIT] The read-COMMIT mine: commitTransaction of a read-only tx silently corrupts touched resources at the next open (found live on the FTS probe-ledger; the FTS case closed by v2.1's one-document catalogue — the GENERAL mine is open, the diagnosis belongs to the 2PC/commit layer)"
labels: [2.3.0-train, engine, transactions, mvcc, reliability, p0]
status: done (PROBED-REFUTED) (2026-12-18, feature/readcommit-51): the repro ladder S1–S4 = ALL GREEN on the plain AutoSave graph (the parent + the lazy kids: the parent-only read-commit, the lazy-walk read-commit, the direct-children read-commit, the write-in-read-tx = the honest first-committer-wins refusal — the contract, pinned). THE MINE = NOT confirmed beyond the FTS-v2-era shape (the catalogue getOrCreate-write inside the read-tx = the closed v2.1 case). The ladder = the CONTRACT PINS landed (the regression guard: the read-commit must keep the lazy graphs intact — XdStorageReadCommitLazyGraphProbeTest 5/0). THE WATCH STAYS: the real kill-9-during-commit windows = the separate hardware-level drill (the 2.2.0 release protocol precedent «kill-9 380/380»); the fix directions A/B/C = on hold until a red shape appears. Filed 2026-12-17

## Summary

THE MINE (the live reproduction, 2026-12-17): a transaction that only READS but is
COMMITTED (instead of rolled back) leaves the storage in a state where resources
TOUCHED during that read (the lazy child loads, the overlay reads) come back WRONG
at the next open. The FTS graph case: save → shutdown → reopen → read-tx (the FTS
find) → commit → shutdown → reopen → find = **the index lost** (the probe:
`REOPEN A=1; commit; REOPEN-2 A=0`). The v2.1 one-document catalogue closed the FTS
case; the general case = open: ANY graph whose lazy/AutoSave children are read in a
committed read-tx may hit the same.

THE HYPOTHESIS (to verify, not assume): the commit path of a read-only tx performs
the 2PC bookkeeping over the tx's TOUCHED-RESOURCE set — a resource that was only
read (the lazy load marks it touched) gets its commit-state rewritten from the tx's
snapshot view, and the snapshot view of a freshly-opened store can be older/emptier
than the committed state. The alternative hypothesis: the shutdown checkpoint
interacts with the committed-read-tx's marks.

## THE PINS (the red-before discipline)

1. **`XdStorageReadOnlyCommitGraphTest`** — the NON-FTS repro: the parent + the
   AutoSave children → save → shutdown → reopen → read-tx (load the parent, walk
   the children) → **commit** → shutdown → reopen → the children load intact (the
   parity with the rollback twin). THE EXPECTED-RED candidate: if it fails, the
   mine = confirmed beyond FTS.
2. **The commit-vs-rollback parity pin** — for the same read workload, the
   rollback twin = green while the commit twin = red (the honest pair: it isolates
   the COMMIT as the culprit).
3. **The read-only-commit dry pin** — after the fix: the commit of a tx with ZERO
   staged writes performs no resource writes at all (the journal/structure mtimes
   unchanged, observable via the file mtimes or the engine counters).
4. **The FTS regression twin** — the old FTS probe (save → reopen → find → commit →
   reopen → find) stays green (v2.1 already passes; it must not regress).

## THE FIX DIRECTION (decide after the diagnosis)

- Option A: the read-only commit = DRY — if the tx's write-set is empty, the commit
  = the metadata bookkeeping only, no resource rewrites, no checkpoint marks.
- Option B: the touched-set discipline — the lazy loads do not mark the resource
  touched for the commit; only the staged writes do.
- Option C: the commit refuses loudly when a read-only tx touches resources whose
  committed state is newer than the tx's snapshot (the honest «reopen your read»).

## Acceptance

- [ ] The pin 1 verdict: the mine = confirmed/REFUTED beyond FTS (the honest report
      to the base either way).
- [ ] The fix (A/B/C per the diagnosis) + the pins 2–4 green.
- [ ] The FK suite and the MVCC suite green ×3 (the commit path = sensitive).
- [ ] The AGENT-ACCESS-GUIDE read-contract note: the reads = rollback (the already-
      documented contract), the commit-reads = safe or loudly refused per the fix.

## References

- The FTS probe-ledger: the commit-therapy probe (the REOPEN-2=0 reproduction) —
  the full story in the 47 task + the session base note;
- [47 FTS](47-fts-fulltext.md) — the v2.1 one-document catalogue (the FTS-side fix);
- MVCCFCW 09 — the first-committer-wins neighbour (the write-set validation);
- the read-contract: AGENT-ACCESS-GUIDE (the reads = rollback).
