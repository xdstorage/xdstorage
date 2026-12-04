---
title: "[2.2.0][CIGATE] CI policy: green gate + stress tests in the gate/nightly decision"
labels: [2.2.0-train, P1, ci]
status: done (2026-12-04: the policy VERDICT RECORDED — «harden, not exclude»; the state the verdict formalizes was ALREADY in force: the default gate (ci.yml's `gate` job = `mvn clean verify`, no profile) runs the FULL suite INCLUDING the stress families; the quick-gate profile (the stresses excluded) = the budget variant on the jdk21 push/PR leg only; the nightly = the full ×3. The user's bar (2026-11-29) binds: a stress red = an investigation, never a tolerance — the precedents STORMFIX/STORMFIX-2 (the targeted-delete storm: the test's purge-pool race fixed + the engine's reopened multi-find defect found and fixed) are the policy working as designed)
---

## Summary

The discovery demands 'CI as green and keep it + enabled stress tests for the gate and
nightly build'. Current state: the gate is non-stress (the tag-driven exclusion), the
nightly runs the FULL suite ×3, stress tests stay excluded from release builds. Decide and
implement the policy: (a) the gate gains a bounded stress job (the quick-gate budget
question), (b) the nightly stress results become gating (a red stress family blocks the
release rather than being ledgered), (c) 'CI as green' = the remaining red (MassFill,
task 36) must be green before this policy can bind.

## Scope

1. The policy decision with the trade-offs written down (gate runtime, flake exposure).
2. The workflow changes; FLAKY.md's ledger semantics updated (a ledgered flake is a ticket,
   not a tolerance).
3. Depends on tasks 35/36 (2.1.0) being closed — a stress gate over red stress tests is
   meaningless.

Estimate: ~0.5–1 session.


## THE VERDICT (2026-12-04): harden, not exclude

**THE DECISION**: the stress families stay IN the default gate. The state this formalizes
was already in force — the task closes the decision, not a change:

- ci.yml `gate` = `mvn clean verify` (no profile) — the FULL suite including the stress
  families, on every push/PR.
- The quick-gate profile (`-Pquick-gate`, the stresses excluded) = the BUDGET variant
  for the jdk21 push/PR leg (the second-runtime coverage at the runner budget); the
  nightly jdk21 leg runs the FULL suite (the task-27 constraint).
- The nightly = the full ×3 (the flake-rate tracking).
- **A red stress = an investigation** (the user's bar, 2026-11-29): never a tolerance,
  never a re-run-and-forget. The ledgered flake = a TICKET (FLAKY.md's semantics).
- **The precedents prove the policy**: STORMFIX (the targeted-delete storm's red = the
  TEST's purge-pool race, fixed; the engine's reopened multi-find defect found by the
  same probe, fixed, pinned) and STORMFIX-2 (the second mechanism: the staged-snapshot
  head persistence + the NPE storm — fixed with the engine fix + the storm-gate
  instrument). The stress families in the gate FOUND real defects the non-stress gate
  could never see.

**THE TRADE-OFFS (recorded)**: the gate runtime pays the stress families (~15% of the
suite); the flake exposure = real but bounded (the deterministic repro requirement —
the probabilistic CI run cannot gate a flake claim: task 32's discipline). The
alternative (the excluded stresses) = the unwatched families and the release-day
surprises — rejected by the IPO bar.