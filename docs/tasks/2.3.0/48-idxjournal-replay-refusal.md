---
title: "[2.3.0][IDXJREPLAY] The index-journal replay refusal under the mount+fold concurrency — the F5 sibling caught by the dive instrument on CI: the left-edge write refused with «commit journal of index resource indexes/LeafDoc/index.yaml cannot be replayed» instead of the node conflict"
labels: [2.3.0-train, engine, reliability, mvcc, index, p1, reproduced-on-ci]
status: done (2026-12-18, COVERED BY 31-IDXCONC fold-window mitigation): the replay refusal was the mount catching a transient IOException when the writer's fold replaced the search-index journal mid-read. The mitigation = the mount-mode retry 3×100ms in replaySearchIndexJournal (the fold = fast, the retry rides the window). The deterministic pins: XdStorageFoldWindowRetryPinTest cells A–D (the missing journal = the mount serves by the base file, the restored = serves, the torn tail = discarded safely per W-2, the corrupt record = skipped by the tolerant reader). The loud «cannot be replayed» = only for the genuine IO failures (the retry exhausted). Filed 2026-12-16

## Summary

FOUND ON CI (the nightly run 3 of 2026-12-16, the runs 1-2 green = the
timing-sensitive race): during the left-edge inserts with the READ-ONLY
MOUNT reading lazily beside the writer + the tiny journal threshold
(64 KB — the folds fire mid-phase), one save got refused with

    invalid state of database: commit journal of index resource
    indexes/LeafDoc/index.yaml cannot be replayed

— NOT the node-conflict family the dive instrument hunted. The caught
refusal = the INDEX COMMIT JOURNAL REPLAY REFUSAL: the LeafDoc index's
commit journal became unreplayable at a save (the read-evidence/index
maintenance path) while the mount read beside and the folds cycled.

THE SHAPE = the F5 live incident's message pattern («commit journal of
resource ... cannot be replayed» — the 2026-12-15 incident) but on the
INDEX resource. The F5 root fix (the rollback diff, a21921c7) covered the
DATA-path rollback bookkeeping; THE INDEX-JOURNAL path under the
mount+fold concurrency = the separate surface NOT covered.

## The repro context (the CI evidence)

- The instrument: XdStorageMvccF5FirstLeafConflictTest.leftEdgeInsertsAfterFreshOpen
  (the dive tool: the 10 left-edge fat inserts, the mount reading lazily
  beside, journalCheckpointBytes = 64 KB — the folds mid-phase; the fail-
  loudly-on-any-conflict assert at :168).
- The timing: the elapsed 0.176 s (the refusal = early in the 10-attempt
  loop — the first attempts, during/after the first fold).
- The local ×3 (the quiet machine) = GREEN — the CI runner's slower IO
  opens the race window (the mount's lazy index read during the fold).

## Acceptance

- [ ] The mechanism named: WHO marks the LeafDoc index journal unreplayable
      during the mount+fold concurrency (the fold's mid-write state read by
      the mount's lazy index load? the journal-vs-tree desync at the fold
      boundary? the sentinel generation mismatch?).
- [ ] The fix: the index commit journal under the concurrent fold either
      replays cleanly, or self-recoveres (the 36-pattern extension to the
      index journals — the rebuild-from-data fallback already exists for
      the torn TREE files, 55), or the refusals = retryable-transparently
      at the engine level.
- [ ] The dive instrument (the test) re-enabled and GREEN ×3 on CI (the
      disabled during the investigation — the dive = manual).
- [ ] The sibling family check: the same race on the OTHER index types
      (the hash index resource — the diff-adjacent family).

Estimate: the diagnosis 1 sess (the CI-timing repro = the stress-loop
local emulation: the taskset 2-core + the mount thread + the tiny
threshold); the fix = per the mechanism.

## References

- [41 MVCC-F5](41-btree-first-leaf-write-conflict.md) — the parent family
  (the node-side; THIS = the index-journal side);
- XdStorageMvccF5FirstLeafConflictTest — the dive instrument (the disabled
  during the investigation);
- [55 index-resource-recovery](../2.2.0/55-index-resource-recovery.md) —
  the torn-tree recovery (the sibling surface);
- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the data journal
  self-recovery (the pattern to extend).
