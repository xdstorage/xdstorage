---
title: "[2.2.0][AGELIFECI] The agent-lifecycle script wired into the PR pipeline — the scenario tests run automated on every PR"
labels: [2.2.0-train, P2, testing, ci]
status: in-progress (2026-12-04: the `agent-lifecycle` job LANDED in ci.yml (1a36679) — checkout + JDK 17 + the self-contained script, the failure artifact = the log + the scratch dir; the local fidelity green (ALL PHASES GREEN, 18/18); the proof-once (the deliberate break) and the first PR run AWAIT THE USER'S PUSH (no push credentials in the agent env — the exact commands handed over)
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

- [ ] The job green on a PR (the first run) — AWAITING THE USER'S PUSH: after the
      push the job fires on every branch; the first run on `main` is the evidence.
- [ ] The job red when a subcommand regresses — THE PROOF-ONCE RECIPE (the
      task-34 pattern), the exact commands: (1) `git checkout -b ci/agelife-proof`;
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
