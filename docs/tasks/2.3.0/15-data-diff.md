---
title: "[2.3.0][DBDIFF] The data-level diff of two storage folders — the records by id, the field granularity, the console and --md printers; the capability unique to the human-readable-record engine"
labels: [2.3.0-train, tools, feature]
status: done (2026-12-20) — `XdStorageDataDiff` + the CLI verb `data-diff <a> <b> [--md]`; the pins 3/0, the tools estate 93/0; the live smoke: the playbook append → `+0 −0 ~2` (DocumentEntry id=2000 `updated` + DocumentParagraphEntry id=901 `body`), the identical pair → IDENTICAL exit 0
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

## Acceptance (2026-12-20)

- **THE VERB**: `data-diff <folderA> <folderB> [--md]` in XdToolsCli (the console
  printer default, `--md` = the markdown report; the usage line added).
- **THE RESULT SHAPE**: `Result{added, removed, changed, byClass}`; `RecordDiff`
  = (class, id, kind, aFields, bFields, fieldChanges) — the full shallow record
  rides both sides, the `~` rows carry the per-field `FieldChange{field, was, now}`.
- **THE ENGINE CONTRACTS LEARNED IN THE PINS**:
  - THE UNWRAP FIRST — `load()` answers the generated wrapper; the declared
    fields and the id live on the DELEGATE (`getWrappedObjectOrSameObject`),
    the entity resolution off the wrapper class yields nothing;
  - THE NESTED REFERENCE renders `EntitySimpleName#id` off the unwrapped
    DELEGATE object — the wrapper spelling (`ProjectEntry_afd4a740…`) differs
    per load and faked a diff on identical records;
  - THE SAME FOLDER = ONE SEAT — the second open of the same folder in one JVM
    is refused by the seat lock; `data-diff X X` opens one storage for both sides;
  - THE DERIVED STATE IS NOT DATA — the FTS catalogue classes
    (`io.github.xdstorage.fts.*`) are skipped: rebuildable index state belongs
    to `fts-rebuild`, and its leaf objects carry no stable toString;
  - `searchText` (the service-layer mirror) is skipped like `static` fields —
    the mirror is derived from the body, it would double-report every edit.
- **THE TEST LESSON**: the diff is BY ID — the fixture bases must share the id
  space (B = the byte-copy of A + the engine mutations); an independent seed
  mismatches every auto-id and fakes ~rows instead of the +/−.
- **THE +/− ROWS CARRY THE FIELDS**: the added record prints every field in the
  `now` column (an id alone does not identify a record), the removed — in `was`.
- **THE EXIT CONTRACT PINNED**: 0 identical / 1 differences / 2 usage / 3 cannot-read.
- **THE LIVE SMOKE** (the real KB base copies, 432 docs): the shell `append` on
  the playbook → exactly `~2` (the doc `updated` + the paragraph `body`), the
  identical pair → `data-diff: IDENTICAL`. The field granularity is the honest one.
