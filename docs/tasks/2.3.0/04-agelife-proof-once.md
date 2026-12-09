---
title: "[2.3.0][AGELIFEPROOF] The agent-lifecycle CI job's proof-once — the deliberate break proving the job catches a regression (moved from 2.2.0/60 by the maintainer's call)"
labels: [2.3.0-train, ci, testing]
status: open (2026-12/06: MOVED from 2.2.0/60 by the maintainer's decision — the job itself LANDED and VERIFIED in 2.2.0 (ci.yml 1a36679; run 47567758214: `agent-lifecycle: success` alongside gate/windows/jdk21; the 40-run scan = 0 failures); the proof-once was the ONE acceptance cell never executed — no `ci/agelife-proof` branch was ever pushed)
---

## Summary

The `agent-lifecycle` CI job (2.2.0/60, landed) has never been seen RED: the
deliberate-break proof (the task-34 pattern) was deferred out of 2.2.0 by the
maintainer's call. This task carries the recipe verbatim and owns the execution:
break the script on a scratch branch, watch the job come back RED with the
`agent-lifecycle-failure` artifact (the log + the scratch dir), delete the branch.
A job that has never failed proves the wiring, not the catch — the proof closes the
loop.

## The recipe (carried from 2.2.0/60, unchanged)

1. `git checkout -b ci/agelife-proof`
2. In `scripts/agent-lifecycle.sh` change `recipe "$UNIVERSE_DB"` to
   `recipeX "$UNIVERSE_DB"` (the CLI call breaks, the phase-4 assert fires).
3. Commit + push the branch — the job MUST come back RED with the
   `agent-lifecycle-failure` artifact attached (the log + the scratch dir).
4. GREEN-after is already proven by every main run (the job passes on every
   push/PR since it landed) — after the RED run: delete the branch (local +
   remote). No revert needed on the scratch branch.

## Acceptance criteria

- [ ] The RED run observed: the job failed on the break branch AND the
      `agent-lifecycle-failure` artifact present with the log naming the broken
      phase-4 assert.
- [ ] The scratch branch deleted; the next main run green (the return to normal).
- [ ] 2.2.0/60's ledger notes the proof observed (the run id).

## The residual-risk note (why the deferral is acceptable)

The job is monitoring-grade (P2, parallel, not in the gate's critical path); the
suite/gate carry the release's quality bar — an unproven monitoring job does not
endanger the 2.2.0 correctness. The first NATURAL failure, if it ever happens,
doubles as a partial proof. The cost of waiting = the small window where a silently
broken job (e.g., the grep verdict never matching) would go unnoticed.

Estimate: ~10 minutes of the maintainer's time (the push credentials live there).

## References

- 2.2.0/60 (the job, the verified-green ledger, the original recipe), task 34
  (the deliberate-break acceptance pattern), task 57 (the script).
