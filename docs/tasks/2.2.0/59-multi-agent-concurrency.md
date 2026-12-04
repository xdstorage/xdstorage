---
title: "[2.2.0][MULTIAGENT] The multi-agent concurrency: verify and harden the one-writer + the lock-free readers matrix, fix the misleading live-counts, publish the N-agent recipe"
labels: [2.2.0-train, P2, engine, docs]
status: done (2026-12-04: ALL ARMS LANDED — the live-counts fix (the journalRecords replay-net estimate + estimatedRecords; records = the pinned base meaning; the pins x2), the N-agent recipe (EMBEDDING § the N-agent topology + GUIDE), AND the automated scenario: scripts/multi-agent-scenario.sh — the writer holds + commits rounds, TWO parallel lock-free CLI inspectors see IN USE + the journal-carried records (never undercounted), the second writer refuses with the holder identity, the post-close inspect = exact. The script's own trap: the tools jar's stale-shade (the package without clean — the AGELIFE trap replayed); the scenario green end-to-end)
---

## Summary

The maintainer's requirement: several agents working with the storage CONCURRENTLY must
be possible in 2.2.0. The probe (2026-12-03, two JVMs + the CLI processes) established
what ALREADY works and what lies:

**WORKS (verified):** the lock-free read-only CLI inspections on a LIVE folder — two
parallel `inspect --json` runs while a writer held the folder and committed rounds:
both succeeded, no locks taken, the files untouched, and the verdict was HONEST
(`WARNINGS` + `IN USE: a live storage holds the folder lock — the results are
unreliable` + the orphaned-journal findings). The second WRITER during the hold
refuses LOUDLY with the actionable info (`XdStorageInUseException: ... locked by
another process (lock file says: pid=643399 opened=...)`) — the single-writer contract
holds, the agent gets the holder's pid.

**LIES (the fix):** the live-folder inspect reports **`records: 0`** while 40+ committed
records sit in the journals (the counter counts the BASE files only; the journals hold
the uncheckpointed commits). An agent reading the JSON concludes «empty storage» — the
wrongest possible answer for the memory-store use case. THE FIX: the inspect counts the
journal-carried records too (the tokenizer walk already reads the journals for the
findings — count the replayable records; or rename the field and add
`journalRecords: N` + `estimated: base+journal`), plus the pin (the live-folder inspect
never reports fewer records than the committed journal carries).

**THE DOCS (the recipe):** the N-agent topology — one writer (the app), N readers/inspectors
(the CLI, lock-free), the fan-out via backupTo (the self-contained copies per agent),
the writer hand-off (the close → the next writer; the lock's holder pid in the refusal
is the coordination signal). The full multi-writer stays OUT (the single-writer
contract; the server mode = task 09 / cross-process = task 20, the 2.3.0 design round).

## Scope

1. The live-inspect counters fix + the pin (the committed-journal records never
   undercounted).
2. The verification matrix as the automated scenario (the writer + the two inspectors,
   the second-writer refusal, the post-close OK — the probe's shapes, scripted into
   the task-57 script's VOL arm or its own script).
3. The EMBEDDING/GUIDE § N-agent recipe (the topology, the limits, the hand-off).
4. The second-writer refusal message: keep the holder pid (verified good); optionally
   the waiting variant (the bounded wait-for-lock flag) — the design decision recorded,
   not required.
5. The IPO framing: 2.2.0 ships «several agents, one storage: one writer + N
   inspectors, honestly reported» — the honest boundary is the feature.

## Out of scope

The multi-WRITER (the single-writer contract stays; 09/20 own the longer path); the
distributed locking.

## Acceptance criteria

- [x] The live-folder inspect never undercounts the committed records (the pin —
      XdStorageAgentLiveCountsPinTest: the live shape journalRecords=40/estimated=40;
      the post-checkpoint shape 40/0).
- [x] The automated writer+2-inspectors+second-writer scenario green
      (scripts/multi-agent-scenario.sh — the two-JVM orchestration: the writer
      commits rounds on the hold timer, the two parallel `inspect --json` runs assert
      IN USE + journalRecords > 0, the second-writer assert names the holder, the
      post-close assert = the exact estimate without IN USE).
- [x] The N-agent recipe in EMBEDDING/GUIDE (§ the N-agent topology — the task-58
      guide consumes it).
- [x] The full suite green post-fix (1897/0f/0e/7s on main; the ×3 = the release
      claim's protocol — the release/2.2 preflight ran it: 1897/0).

Estimate: ~1 session (the counters + the script + the docs).

## References

- The probe (2026-12-03): the writer + the 2 parallel inspects + the second-writer
  refusal (the artifacts in the session report); task 19 (the recipes), 56 (the CLI
  contract), 57 (the lifecycle script), 09/20 (the longer path).
