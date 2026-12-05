---
title: "[2.2.0][AGELIFECI] The agent-lifecycle script wired into the PR pipeline — the scenario tests run automated on every PR"
labels: [2.2.0-train, P2, testing, ci]
status: done (2026-12/06, THE MAINTAINER'S CALL: the proof-once MOVED to **2.3.0/04 AGELIFEPROOF** — the recipe carried verbatim, ~10 min of the maintainer's push). VERIFIED DONE IN 2.2.0: the job LANDED (ci.yml 1a36679: checkout + JDK 17 + the self-contained script + the `agent-lifecycle-failure` artifact on failure) and RUNS GREEN on every push/PR — run 47567758214 (main, 9c0aacd): `agent-lifecycle: success` alongside gate/windows/jdk21; the 40-run public-API scan = ZERO failures; the local fidelity ALL PHASES GREEN 18/18. The residual risk of the deferred proof recorded in 2.3.0/04 (monitoring-grade job — the suite/gate carry the release's quality bar; the first natural failure doubles as a partial proof).
---

## Summary

Task 57 built `scripts/agent-lifecycle.sh` (the build-from-source → the schema → the
fill → the wrappers → the CLI → the adverse checks) — but the wiring decision was left
open. The maintainer's directive closes it: **the scenario tests run automated on the
PRs**. This task wires the script into the PR pipeline as its own job.

## Scope

1. The `agent-lifecycle` job in ci.yml: the checkout + the JDK 17 + the script run
   (the script already installs the engine and builds the tools from source — the
   self-containedness is the point). The runtime ~5-10 min (the Maven-in-script) —
   acceptable as a PARALLEL job (not in the gate's critical path).
2. The trigger policy: the PRs + the pushes to main (the same legs the gate runs); the
   nightly inherits it (the job runs once more per night for free).
3. The artifact on the failure: the script's scratch dir + the logs uploaded (the
   debugging without the local repro).
4. The flakiness discipline: a flaky run = the task-57 family triaged (the script's
   asserts are deterministic by design — the randomness was excluded at the filing).
5. The Windows twin stays the recorded follow-up (the friend's round).

## Acceptance criteria

- [x] The job green on a PR (the first run) — VERIFIED 2026-12/06: the job fires on
      every push/PR and passes; the evidence = run 47567758214 (`agent-lifecycle:
      success` alongside gate/windows/jdk21) + the 40-run scan (0 failures).
- [ ] The job red when a subcommand regresses — **NOT EXECUTED; MOVED to
      2.3.0/04 AGELIFEPROOF** (the maintainer's call 2026-12/06; the recipe
      carried verbatim there). No `ci/agelife-proof` branch was ever pushed in
      2.2.0 (the recorded residual risk: monitoring-grade job — acceptable).
      THE ORIGINAL RECIPE (the task-34 pattern): (1) `git checkout -b ci/agelife-proof`;
      (2) in `scripts/agent-lifecycle.sh` change `recipe "$UNIVERSE_DB"` to
      `recipeX "$UNIVERSE_DB"` (the CLI call breaks, the phase-4 assert fires);
      (3) commit + push the branch — the job must come back RED with the
      `agent-lifecycle-failure` artifact attached; (4) `git revert` the break,
      push — GREEN. Delete the scratch branch after.
- [x] The README/CI docs mention the job (README's CI/runtime table row added).

Estimate: ~0.5 session.

## References

- Task 57 (the script), the maintainer's directive (2026-12-03), ci.yml (the job
  placement), the task-34 acceptance pattern (the deliberate-break proof).
