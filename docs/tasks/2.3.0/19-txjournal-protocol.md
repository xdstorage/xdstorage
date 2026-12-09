---
title: "[2.3.0][TXJOURNAL] The transactional journal protocol — the state machine (committing/EOF/committed), the redo-only recovery, the crash-window matrix"
labels: [2.3.0-train, engine, durability, feature]
status: design agreed 2026-12-09 (the owner's protocol + the variant A; the design
document: docs/analysis/TX-JOURNAL-DESIGN.md — the implementation round next)
---

## Summary

The journal gains the transaction state machine: BEGIN/committing → the
entries with the tx id → EOF → COMMITTED → the phase-2 base application. The
COMMITTED marker is durable immediately after the phase-1 journal flush — the
base mutations stream only under the committed state, so the recovery is
REDO-only: the committed-but-interrupted = the idempotent re-apply, the
pre-commit crashes = the discard. NO undo records, NO before-images (the
variant A; the mid-apply committing window does not exist by the ordering
rule).

## The scope

- The journal format v2: the state markers (BEGIN/EOF/COMMITTED with the tx
  id) + the per-entry tx grouping; the per-resource journals keep the
  formats (the W-4b search-key records gain the tx grouping).
- The recovery pass: the scan classifying per transaction (the committed →
  the redo; the no-EOF/the committing → the discard); the redo = the
  idempotent re-apply (the put-by-id last-wins, the delete absent-ok, the
  id counters fold as the high-water marks).
- The checkpoint (W-4c) folds only up to the last COMMITTED marker.
- The legacy replay for the v1 journals (the format version in the header).
- The recovery self-test pins: the crash-window matrix as the parameterized
  test (each window from TX-JOURNAL-DESIGN.md § the crash windows).

## Out of scope

The multi-writer coordination (the exclusive-lock contract stands); the
cross-process fsync coordination (the sibling task 2.2.0/20 XPROC — the
postponed kernel); the journal generation rollover (the size policy — the
follow-up if the v2 needs it).

## Acceptance

- [ ] The crash-window matrix pins: every window of
      TX-JOURNAL-DESIGN.md § the crash windows has a parameterized test with
      the injected truncation/corruption.
- [ ] The recovery = the redo-only: no undo records in the format; the
      committed-but-interrupted transactions finish by the replay.
- [ ] The interleaved transactions recover per-tx (the tx id filter).
- [ ] The checkpoint folds only to the last COMMITTED.
- [ ] The legacy v1 journals replay unchanged.
- [ ] The suite ×3 green; the crash-window pins red-before on the current
      journal (the torn-tail ambiguity = the demonstration of what the
      protocol removes).

Estimate: 2–3 sessions.

## References

- docs/analysis/TX-JOURNAL-DESIGN.md — the design document (the protocol,
  the crash windows, the resolved fork, the interactions);
- docs/tasks/2.2.0/48 (SRCHJNL), 2.1.0/48 (W-4c checkpoint), EMBEDDING § the
  durability — the machinery this protocol upgrades;
- docs/EXPERIENCE-DIRECT.md — the failure drills (the raw tier).
