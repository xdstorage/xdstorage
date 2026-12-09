---
title: "[2.3.0][DBDIFF] The data-level diff of two storage folders — the records by id, the field granularity, the console and --md printers; the capability unique to the human-readable-record engine"
labels: [2.3.0-train, tools, feature]
status: open (filed 2026-12-09 from the owner's usefulness review — the bases ARE folders; the binary engines cannot diff by field)
---

the data diff is the natural superpower only this engine can have)

## Summary

`schema-diff` compares the STRUCTURES. Ask: `data-diff <folderA> <folderB>`
compares the DATA — the records per class by id, reporting:

- the records only in A (the deletions), only in B (the additions), in both
  but differing (the changes, per FIELD — the field-level granularity);
- the summary per class: `Planet: +2 −0 ~1; Moon: +0 −1 ~0`;
- `--md` mode: the markdown report (the human review vehicle — the commit
  message or the PR body material).

## Why it is unique to this engine

The binary engines cannot do this meaningfully (the blobs don't diff by
field). Here the records are the human-readable YAML mappings — the diff is
field-granular, human-reviewable and cheap (the streamed walks by the
sorted ids). The use cases: the backup vs live audits, the pre/post-migration
verification, the replication checks, the "what did that script change?"
forensics (today: the hand-rolled greps — we did exactly this in the base
filter round).

## The design notes

- The walk = the sorted-id order per class (the fragment streams), the
  field-by-field comparison of the text forms (the canonical YAML makes the
  values stable — CANYAML);
- the large folders: the streaming generator, no full materialization;
- the exit contract: 0 = identical, 1 = differences (the scriptable).

## Effort

1–2 sessions: the walk + the compare + the two printers (the console, --md).

## References

- docs/EXPERIENCE-DIRECT.md — the forensics use case (the real episode);
- docs/GUIDE.md § schema-diff/migrate — the structural sibling;
- docs/tasks/2.3.0/11 (T-2 the dry-run) — the same "the honest plan first"
  family.
