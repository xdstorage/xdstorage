---
title: "[2.3.0][TOOLSERG] The tools-cli ergonomics — the storage path in every output, migrate --dry-run, the inspect parity summary, the version header"
labels: [2.3.0-train, tools, agent-experience]
status: open (filed 2026-12-09 from docs/EXPERIENCE-TOOLS.md — the compiled agent/script usage: the release pipelines 2.2.0/2.2.1, the live-folder inspections, the JSON flows parsed by python dozens of times)
---

release pipelines 2.2.0/2.2.1, the live-folder inspections, the damaged-folder
triage, the agent flows with `--json` parsed by python dozens of times)

## Summary

The tools CLI is the discipline anchor (the exit contract, the JSON, inspect as
the truth instrument) — and it has four small ergonomics holes that cost real
time in the agent/script flows. All four are small; together they make the
tools feel finished.

## The items

### T-1 — the storage path in every output

No command prints WHERE the folder is. An agent running three bases in
parallel loses track; the release logs showed the mixed-folder confusion once.
Ask: a header line `storage: <absolute path>` on every command's output (or a
uniform `--print-path` flag).

### T-2 — `migrate --dry-run`

The release pipelines rehearse the version bump on a folder copy today — by
hand, with the application's own suite as the oracle. Ask: `--dry-run` prints
the planned structure changes (the classes, the fields, the index trees) and
writes nothing; `explain`-style honesty for the migration.

### T-3 — the inspect parity summary

`inspect --json` carries the record counts and the index-entry counts
separately. The TME9-class failure (the index misses the records) is
discoverable ONLY by comparing them by hand. Ask: the derived field
`parity: ok | MISMATCH(<Class>: records N, index M)` per class — the failure
class self-reports.

### T-4 — the version header

The pipeline logs showed the jar-vs-engine version confusion once (the shaded
tools jar carries the engine inside). Ask: one header line
`tools: x.y.z, engine: x.y.z` on every command (the engine's `getVersion()`
already exists).

## Effort

T-1/T-4: ~0.5 session together; T-3: ~0.5 (the data is already in the JSON);
T-2: 1 session (the plan walk exists in the migrate internals).

## References

- docs/EXPERIENCE-TOOLS.md — the compiled experience;
- docs/tasks/2.3.0/08 (E12) — the inspection blind spots (the related honesty
  work, the owner's call);
- docs/tasks/2.2.0/60 → 2.3.0/04 AGELIFEPROOF — the pipeline proof discipline.
