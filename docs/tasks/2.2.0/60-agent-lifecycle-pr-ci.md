---
title: "[2.2.0][AGELIFECI] The agent-lifecycle script wired into the PR pipeline — the scenario tests run automated on every PR"
labels: [2.2.0-train, P2, testing, ci]
status: open (2026-12-03: filed from the maintainer's directive — «сценарные/интеграционные тесты на использование утилит должны быть автоматизированы и гоняться по PR-ам»; task 57 built the script, this task wires it)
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

- [ ] The job green on a PR (the first run).
- [ ] The job red when a subcommand regresses (the deliberate break in a scratch
      branch proven once — the task-34 acceptance pattern).
- [ ] The README/CI docs mention the job.

Estimate: ~0.5 session.

## References

- Task 57 (the script), the maintainer's directive (2026-12-03), ci.yml (the job
  placement), the task-34 acceptance pattern (the deliberate-break proof).
