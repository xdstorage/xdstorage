---
title: "[2.2.0][JOURNALAPPEND] Journal append path: eliminate the per-commit metadata syscalls"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-02/03, the perf pair: 6cae4a8 the core + 1bbc84e the gate catch; the evidence below)
---

## Summary

The PROFILE ledger (task 14, docs/perf/profile-2026-11-23/LEDGER.md) measured the
single-commit write path: **~34% of write_heavy CPU is file-metadata syscalls** —
`_lxstat` 18.4% + `__open64` 3.9% + `xstat` 3.4% + `access` 2.6% (+ `write` 5.3% the
irreducible payload) — sourced from the journal append path:
`XdStorageYamlCommitJournal.append` runs `parent.mkdirs()` (line ~417) and the
exists/length probes PER COMMIT.

## The fix sketch

The journal is append-only with a single writer per resource:
1. cache the journal's existence and size IN MEMORY once at resolution (the journal
   is created/opened then; the size tracks the append offset after every append);
2. `mkdirs` once at resolution, not per append;
3. the checkpoint condition (`sizeOf != 0`) reads the cached counter instead of
   stat-ing the file.

The crash-tolerance semantics are untouched: the appends, the fsync gating and the
replay stay byte-identical — only the metadata probes become in-memory counters.

## Acceptance

- [x] The per-commit syscalls reduced to `open(existing)+write` — **PROVEN by the
      ctimer re-profile**: the metadata leaves 781 samples (30.7%) → 19 (0.8%);
      lxstat 420→10, access 117→7, xstat 104→2.
- [x] The write_heavy shape improves measurably — **EXCEEDED**: ops 298,234 →
      474,874 (**+59.2%**), the CPU per op 8.53 → 4.86 samples/1k (**−43%**).
- [x] The journal estates green (the naming chain, the checkpoint, PWRLOSS): 76/0f/0e
      ×2 + the pins + the full suite (see the closing record).

## STATUS (2026-12-03, closed)

Landed on `feature/2.2.0-perf-ledger` (the perf pair):
- **6cae4a8 — the core.** Three caches keyed by the Path object (lexical equality —
  no FS work): the append state {size} (mkdirs ONCE per directory, prime-or-create
  ONCE per journal, the size tracks our own appends, the resets/settles/compactions
  invalidate, `sizeOf` on the per-commit threshold reads the tracked size); **the
  lock identity** — `appendLockFor` canonicalized (realpath) PER APPEND, the hidden
  multiplier the ledger attributed to `_lxstat` (found by the stack decomposition of
  the AFTER profile: the remaining lxstat samples sat on
  `appendLockFor→getCanonicalFile→realpath`); the marker append
  (`XdStorageTxCommitJournal.appendCommitMarker`) rides the same machinery (the
  marker's `Files.notExists(parent)` + `Files.exists` per commit gone).
- **The loud-refusal contract (the order's requirement):** after priming the append
  opens WITHOUT the create option (WRITE+APPEND) — a journal deleted from under a
  live storage (outside the single-writer contract) fails THERE, loudly
  (NoSuchFileException), never a silent recreate, and the state stays primed so the
  refusals continue until reopen. Pinned by `XdStorageJournalAppendCachePinTest`
  (the append-creates-as-before pin + the external-deletion loud pin + the no-recreate
  assert + the continuing refusals).
- **1bbc84e — the gate catch.** The full gate caught the
  XmlDataStorageMultithreadsTest red the solo runs missed: the static caches outlived
  the storage that primed them (a folder wiped between two storages on the same path
  made a primed state lie). Attribution: f1bdc37 green 3/3, the task-24 tree red 3/3.
  Fix: every storage open clears the caches (`resetAppendCaches` in the locator) —
  one stat per journal file at its first append of the session; the per-commit
  savings unaffected. Plus the create-path self-heal (a parent gone since the
  mkdirs-once is redone, the creation retried once).

**Evidence (R-C, one machine, one session, asprof ctimer, write_heavy N=5k,
2026-12-02):** the baseline reproduces the ledger (metadata 30.7%); ops +59.2%,
CPU/op −43%, the leaves gone. The expected band was −15–25% — exceeded because the
canonicalization-per-append was inside the ledger's lxstat share.

**Gates:** the journal estates 76/0f/0e ×2; the full suite ×3 (see 25's closing
record — the pair gated together).
