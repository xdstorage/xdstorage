---
title: "[2.3.0][TMPRODUCT] The Task Manager becomes the project's task-management system — the docs/tasks markdown migrates into the DB, export-md keeps the GitHub-facing tree byte-stable, the indexed queries replace the 90-file greps"
labels: [2.3.0-train, examples, dogfooding, feature, agents]
status: open (THE OWNER'S DIRECTIVE (2026-12-09): «Task Manager должен стать полноценной альтернативой markdown — заменить нашу папку docs настолько, насколько это возможно»; the honest scope proposal inside = the review item)
---

## Summary

The project manages its own development IN its own product: the ~90 task
files of `docs/tasks/**` migrate into the Task Manager's database, and the
day-to-day task work (the filing, the status changes, the queries) runs
through the Task Manager's CLI/GUI — not through the markdown edits. The
ultimate dogfooding: the bugs surface daily on the project's own data, the
queries answer live (the stale-markdown problem dies), and the indexes do
what grepping 90 files does today.

## The honest scope (the proposal to review)

**IN scope — the task records** (`docs/tasks/**`, ~90 files): the structured
task data decomposes perfectly — the train, the number, the title, the
status, the labels, the estimate, the body (the markdown stays IN the field,
not on the disk). The queries replace the greps: «all P0 open in 2.3.0» = an
indexed query instead of the 90-file grep. This is the perfect first domain.

**OUT of scope — the long-form guides** (GUIDE, SEARCH-GUIDE, MODEL-GUIDE,
BENCHMARKS...): the books, not the tasks — the prose does not decompose into
the fields, and the DB adds nothing to a linear document. They stay markdown.

**The hybrid publishing contract**: the database = the truth; `export-md`
regenerates the `docs/tasks/` markdown tree from the records (the GitHub
rendering, the PR reviews, the links from the code comments keep working).
The export = the byte-stable rendering (the deterministic order/format) — the
diff of the export = the review vehicle; the import = the one-time migration
(+ the re-import for the legacy backfills).

## The work items

1. **The model extension**: the Train (the name, the status), the Task (the
   number, the title, the status, the labels, the estimate, the body-md, the
   train ref), the Label — the indexes: by_status, by_train, by_label;
   the cross-train links (the filed-by, the moved-to).
2. **The importer**: the markdown parser of the existing docs/tasks tree (the
   headers, the status lines, the bodies) → the records; the idempotent
   (the re-import by the path key); the report of the unparsable files.
3. **The exporter**: the records → the markdown tree, the byte-stable, the
   round-trip pin (the import → the export → the import = the identical
   records; the export → the tree diff against the pre-migration tree = the
   documented residuals list).
4. **The CLI**: `tm task add/list/close`, `tm query "status=open train=2.3.0
   label=P0"`, `tm import-md <tree>`, `tm export-md <tree>` — the existing
   tm shell/window gain the train/label views.
5. **The dogfooding flip**: the 2.3.0+ tasks filed INTO the Task Manager; the
   markdown export committed alongside; the daily queries through the app.
6. **The agent flow**: `tm task add --json` + `tm query --json` (the agent
   files a finding without opening the editor).

## The payoff

The permanent live-fire test on the project's own data (the TME9 lesson
institutionalized); the queries the markdown cannot answer; the single source
of truth instead of the 90-file grep; the data still reviewable in the PRs
(the YAML records + the markdown export).

## Effort

The model+importer: 1–2 sessions; the exporter+the byte-stability: 1; the
CLI+the views: 1–2; the migration of the 90 files + the residuals: 1. Total
4–6 sessions, the deliverable per session.

## References

- examples/task-manager — the application (the model, the CLI, the window);
- docs/tasks/** — the migration corpus (~90 files, the 2.1.0–2.3.0 trains);
- docs/EXPERIENCE-APPS.md — the service patterns (the import = the batch
  application);
- the TME9 lesson — the real-data dogfooding catches what the synthetic
  suites miss.
