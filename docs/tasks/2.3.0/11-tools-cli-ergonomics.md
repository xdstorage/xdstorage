---
title: "[2.3.0][TOOLSERG] The tools-cli ergonomics — the storage path in every output, migrate --dry-run, the inspect parity summary, the version header"
labels: [2.3.0-train, tools, agent-experience]
status: done (2026-12-20) — T-1/T-4 the headers on every command, T-3 the inspect parity, T-2 already shipped (migrate --dry-run, 2.2.0/17, 2 pins); + 2 bonus fixes (the schema-diff --json forwarding, the false RECORDS GONE on the FTS catalogue); the pins 3/0, the tools estate 96/0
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

## Acceptance (2026-12-20)

- **T-1 + T-4 — the headers on EVERY command** (`XdToolsCli.printHeaders` before
  the dispatch): `tools: <ver>, engine: <ver>` + `storage: <absolute path>`
  (the second folder of the diff verbs = `compare: <path>`). THE STREAM
  CONTRACT: human = stdout above the report; `--json` = stderr (the stdout
  stays machine-parseable); `--print-path` forces the storage line back to
  stdout (the opt-in parse contract). The FQCN arguments (generate-wrappers)
  do not read as storage paths. The tools version reads the jar MANIFEST —
  the shade config gained `Implementation-Version` (before: `tools: dev`).
- **T-3 — the inspect parity summary**: the derived per-class `parity` field
  + the top-level `parity` + the console line. THE RULE (calibrated on the
  healthy live base): `indexEntries == records` = ok; `indexEntries == 0` =
  ok (no index-tree files — the unindexed classes AND the classes whose
  indexes live in another structure — TaskEntry 191/0 with the working
  by_slug is the live proof); `0 < indexEntries < records` = the TME9 MISS;
  `> records` = the ghost (the store's RECORDS GONE mirrors it);
  `journalRecords > 0` = inconclusive (the un-checkpointed delta is not
  indexed yet, by design until the checkpoint); the `XdStorage*` rows = the
  engine infrastructure. Any MISMATCH downgrades the verdict to
  `PARITY MISMATCH` (the exit 1) + the finding names the heal (verify +
  rebuild-index). The pin: the deleted data file on a copy self-reports.
- **T-2 — already shipped**: `migrate --dry-run` (2.2.0/17) prints the plan
  (the json renames, the sentinels) and leaves the folder byte for byte; the
  pins `dryRunChangesNothing` + `dryRunWithNothingToDo` predate this task.
  The structure-side dry-run = `schema-diff` (the same task family).
- **BONUS FIX 1 — the schema-diff --json forwarding**: the CLI dispatcher
  consumed `--json` for the header stream decision and never forwarded it —
  `schema-diff a b --json` via the CLI printed the human form regardless.
  Now the flag is forwarded back to the verb that parses it itself.
- **BONUS FIX 2 — the false RECORDS GONE on the FTS catalogue** (the engine
  `XdAgentStore`): the E12-a check exempted `XdStorageBTree`/`BTreeNode` by
  name but tripped on `XdStorageStringTermsCatalogue` (records=0, its data
  lives under indexes/ only) — a permanent false finding on EVERY FTS base.
  The exemption is now the `XdStorage` prefix (the engine namespace).
- **THE ESTATE**: the pins 3/0 (`XdToolsCliHeaderParityPinTest`), the tools
  suite 96/0; the live smoke: `tools: 2.3.0, engine: 2.3.0` + `storage:` +
  `parity: ok` on the real KB base (the journal-carrying classes honest as
  inconclusive).
