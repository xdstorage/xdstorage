---
title: "[2.2.0][SRCHCHILD] The child-object search indexes — probe the join semantics, pin, and document (the guide has no section; the feature is complex and undocumented)"
labels: [2.2.0-train, P1, docs, search, engine]
status: open (2026-12/06: filed from the maintainer's review of SRCHGUIDE-72 — «Ничего не нашел на использование индексов по дочерним объектам... сложная но неожиданная фича»; the machinery EXISTS and is nontrivial: @XdStorageObjectChildSearchIndex joins the parent's index with a child-class index, XdStorageChildCriterion reaches through, XdStorageSearchIndexRecordConfermer defers the id-less children's parts — but the guide carries ONE passing mention of XdStorageChildCriterion and no section)
---

## Summary

The engine supports **searching parents through their children**: the parent's
`@XdStorageObjectSearchIndex` declares `childrenIndexes()` — elements of
`@XdStorageObjectChildSearchIndex(childFieldName, childClassIndexName)` — joining the
parent's index with a `@XdStorageObjectSearchIndex` declared on the CHILD class; a
query criterion (`XdStorageChildCriterion` + `IXdStorageChildCriterionOperator`)
reaches through the parent's child field into the child's index. The assembly handles
the hard case (`XdStorageSearchIndexRecordConfermer`): a nested child whose id is not
assigned yet defers its part of the index record until the id arrives. **The
documented surface is zero**: SEARCH-GUIDE-72 mentions the child criterion once (§3.5)
without a section; EMBEDDING documents the FK navigation trees (front/reverse
parent↔child) — a DIFFERENT index family — and never the child search join; the two
are easy to conflate. This task: probe the join semantics end-to-end, pin everything,
fix or file the defects, and document — the guide section, the matrix rows, the
runner examples, the FK-vs-childsearch disambiguation.

## Why

- The maintainer's own words: complex AND unexpected — the exact profile of the
  undocumented corners that produced the task-manager BUGS.md surprises (the enum
  criteria lived unpinned and wrong until 70). The join semantics (any-child vs
  all-child matching, the duplicates, the id-ordering dance) are precisely the kind
  of behavior users cannot guess.
- The 72 acceptance bar («every claim cites its pin») cannot be met for the child
  join today — the probe round must PRECEDE the prose.
- The FK navigation trees vs the child search join: EMBEDDING's child story (the
  relation indexes) and the search story (the value indexes through children) must
  be disambiguated explicitly — the conflation risk is real (both are «child
  indexes» in casual reading).

## Scope

1. **The probe matrix** (each cell = a red-before pin when the behavior is a defect,
   a green pin when designed): (a) the JOIN semantics — a parent with k-of-N matching
   children: any vs all, the duplicate answers (two children match = the parent once?),
   no children, all non-matching; (b) the child-criterion operators × types (EQUALS/
   RANGE/IN through the child; the enum child fields — the 70/73 normalization
   question ANSWERED for the child path); (c) the id-conferment orders — the child id
   arriving late (the deferred path), first, and the pre-assigned id; live AND
   post-reopen; (d) the MAINTENANCE — the child's field update moves the parent's
   answer, the child delete silences the parent, the cascade delete; (e) the policies
   — embedded children (StoreWithParentObject) vs independent (@XdStorageAutoSave +
   @XdStorageParentObject); (f) the durability — the reopen; the CHILD index torn →
   the 62 rebuild serves the parent's join; (g) the MVCC posture through the join
   (the staged child in another tx — the READ COMMITTED decision applied).
2. **The findings**: fixed same-session (the red-before pins → the fix → the gates)
   or filed with the mechanism named — the IPO bar; the silent/wrong cells are
   expected candidates (the feature is «unexpected» by the maintainer's own account).
3. **The guide**: the new section «Searching through children» (the mental model:
   the join through the child's OWN index — not a copy of child data into the
   parent's tree; the declaration recipe; the query recipe with
   XdStorageChildCriterion; the matrix rows added to §4; the id-ordering explained
   plainly); the runner examples (the CANYAML bar — every snippet runs); the
   disambiguation box (the FK navigation trees ≠ the child search join; when to use
   which); EMBEDDING's FK section links it.
4. **The AGENTS-GUIDE** operational note if the probes surface agent-relevant
   behavior (the update propagation timing).

## Out of scope

The FK enforcement/vetoes (documented in EMBEDDING — link, don't restate); the
performance work (the join's cost profile = a separate task if the probes justify);
changing the join semantics beyond fixing defects (the normalize-vs-refuse decisions
ride the filed findings like 73).

## Acceptance criteria

- [ ] The probe matrix committed as pins (the file:line-anchored table in this task
      file: every cell = the behavior + the pinning test).
- [ ] Every defect found: fixed same-session (red-before → green, the suite ×3) or
      filed with the mechanism.
- [ ] The guide section + the §4 rows + the runner examples committed; the runner
      verbatim bar holds (the mechanical check 100% minus the explicitly-marked
      unpinned-recipe exceptions).
- [ ] The FK-vs-childsearch disambiguation present in the guide AND linked from
      EMBEDDING's FK section.
- [ ] The full suite ×1 green with the runner; the ×3 = the train-final pass.

Estimate: ~1.5–2 sessions.

## References

- The machinery: annotations/XdStorageObjectChildSearchIndex.java (the contract
  javadoc), XdStorageSearchIndex.java (the children* maps — the routing),
  XdStorageSearchIndexRecordConfermer.java (the id-deferral), search/query/
  XdStorageChildCriterion.java + IXdStorageChildCriterionOperator.
- Task 72 (the guide + the runner — the house bar), 70/73 (the enum normalization
  — the child path must answer the same question), 62 (the rebuild interplay).
- EMBEDDING § Foreign keys (the navigation trees — the disambiguation target).
- The FK entity test estate (entities/foreignkeys/... — the existing child-index
  entities to reuse for the probes).
