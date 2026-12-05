---
title: "[2.2.0][SRCHCHILD] The child-object search indexes — probe the join semantics, pin, and document (the guide has no section; the feature is complex and undocumented)"
labels: [2.2.0-train, P1, docs, search, engine]
status: done (2026-12-05/06: the probe matrix executed and pinned — XdStorageChildSearchJoinMatrixTest 11/11 green; FINDING 1 FIXED: the collection child-join attached ONLY for StoreWithParentObject children — the independent-policy children were silently dropped from the parent's flattened copy forever (XdStorageClassIndexBuilder's policy gate; red-before = the matrix's independentCollectionChildrenJoin/autoSaveCascadeJoin red) — the gate removed, the join attaches for any policy; FINDING 2 FILED 76: the child path has NO enum/numeric normalization (silently empty in every form) + the unknown childFieldName validates silently; FINDING 3 FILED 77: the propagation — the child-alone update leaves the parent's flattened copy STALE and the parent-update path drops the copies (the embedded children unaffected); docs/SEARCH-GUIDE §5 Searching through children LANDED (the flattened-copy mental model, the String-exact contract, the id dance, the policies, the propagation caveat, the FK disambiguation) + the §4 matrix rows + the runner ×3 + EMBEDDING/AGENTS-GUIDE/README cross-links; the gates: the code change 1971/0f/0e ×3 BUILD SUCCESS, the docs state the suite ×1 — the closing STATUS block below)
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

- [x] The probe matrix committed as pins (the table below: every cell = the behavior
      + the pinning test).
- [x] Every defect found: fixed same-session (red-before → green, the suite ×3) or
      filed with the mechanism.
- [x] The guide section + the §4 rows + the runner examples committed; the runner
      verbatim bar holds (the mechanical check 100% minus the explicitly-marked
      unpinned-recipe exceptions).
- [x] The FK-vs-childsearch disambiguation present in the guide AND linked from
      EMBEDDING's FK section.
- [x] The full suite ×1 green with the runner; the ×3 = the train-final pass.

Estimate: ~1.5–2 sessions.

## STATUS (2026-12-05/06): DONE

**The probe matrix (cell → behavior → pin)** — the pins live in
`XdStorageChildSearchJoinMatrixTest` (io.github.xdstorage.search, 11 tests, green) and
the guide-runner's `.childJoin*` methods; the discovery probe (`ChildJoinProbe`) drove
the triage and was deleted after. The entities: `io.github.xdstorage.docs.ChildJoin{Project,Task,Board,Issue,Status}`
(TOP-LEVEL required: a nested parent with a collection-typed child field breaks the
wrapper codegen — the `Outer$Inner` binary name leaks into the generated generic
signature; the known gotcha №5 generalized to the child-join shape):

| # | Cell | Behavior (probed) | Pin |
|---|---|---|---|
| 1a | k-of-N children match | ANY matched child answers the parent; two matching children = the parent ONCE (the ids deduplicate) | `.joinAnyChildAnswersOnce` + the runner `.childJoinAnswersThroughAnyMatchedChild` |
| 1b | one child matches | the parent answers | `.joinAnyChildAnswersOnce` |
| 1c | no children / all non-matching | empty; the childless parent never answers | `.joinNoMatchEmpty` |
| 2a | CONTAINS on a String child field | the exact match ✓ | `.joinAnyChildAnswersOnce` + the runner |
| 2b | an ENUM child field | silently empty in BOTH forms (the constant and the name) — NO normalization on the child path (the raw instanceof String both sides), live ≡ post-reopen | `.childEnumCriterionAnswersEmptyBothForms` → **filed [76](76-child-criterion-gaps.md)** |
| 2c | a numeric child field | silently empty (a Long field is not a String; no numeric operator exists on the child path) | `.stringCriterionWithNumericValueNeverMatches` (the same contract cell) → **filed [76](76-child-criterion-gaps.md)** |
| 2d | a numeric-typed criterion on a String child field | silently empty (no numeric pair — the primary path WOULD coerce; the contrast documented) | `.stringCriterionWithNumericValueNeverMatches` |
| 2e | RANGE/IN through the child | not part of the API: the operator interface carries exactly one operator (CONTAINS) | the API fact (`IXdStorageChildCriterionOperator`) |
| 2f | an unknown `childFieldName` | silently empty (the annotation says both names "must exist", nothing validates; the unknown PARENT index name refuses loudly — the asymmetry) | `.unknownChildFieldNameTodaySilent` → **filed [76](76-child-criterion-gaps.md)** |
| 3a | the deferred child ids (null at the parent's save) | the confermer defers, the ids confer at the commit, the join serves — live and post-reopen | `.idDanceLiveAndPostReopen` + the runner `.childJoinIdDanceAndReopen` |
| 3b | the explicit child ids | serves | `.idDanceLiveAndPostReopen` |
| 3c | the mixed (one identified + one deferred) | serves | `.idDanceLiveAndPostReopen` |
| 4a | the embedded child's field update | moves through the parent's update: the new value answers, the old keeps serving while another child holds it | `.maintenanceMovesAndSilences` |
| 4b | the parent's delete | the join goes silent (the embedded children die with the parent) | `.maintenanceMovesAndSilences` |
| 4c | the INDEPENDENT child-alone update | **the parent's copy goes STALE: the old value keeps answering, the new one never does** (live ≡ post-reopen) | the probe's sequence → **filed [77](77-child-join-propagation.md)** |
| 4d | the parent re-save (the AutoSave re-upsert) | **drops the copies**: the join that answered 1 after the save answers 0 after the parent's own update | the probe's sequence → **filed [77](77-child-join-propagation.md)** |
| 5a | the embedded children (StoreWithParentObject) | the full path works | the matrix's embedded cells |
| 5b | the independent collection children (StoreAsClassObjects + AutoSave) | **was silently broken forever** (the builder attached the join ONLY for StoreWithParentObject); FIXED this round: the join answers at the parent's save | `.independentCollectionChildrenJoin` (the red-before) / `.autoSaveCascadeJoin` |
| 6a | the reopen | the join serves | `.reopenAndTornRebuildServeTheJoin` |
| 6b | the torn parent search tree | the 62 rebuild serves the join again | `.reopenAndTornRebuildServeTheJoin` |
| 7 | the MVCC through the join | the settled writes exact: the rollback adds nothing, the commit joins (the READ COMMITTED posture, 4d1482e) | `.mvccSettledWritesExact` |

**The findings:**

1. **FIXED — the policy gate dropped the independent children.**
   `XdStorageClassIndexBuilder` attached the collection-field join ONLY when the child
   policy == StoreWithParentObject; an independent child (StoreAsClassObjects /
   StoreAsSingleObject) under a collection field was silently skipped — no flattened
   copy, the join answered empty forever. The fix: the gate removed (the attach itself
   validates the declaration — the child class must carry the named index; the
   single-reference branch never had the gate). Red-before: the matrix's two red
   cells (this session's log); post-fix green. **The gate: the full suite 1971/0f/0e
   BUILD SUCCESS ×3.**
2. **FILED [76](76-child-criterion-gaps.md)** — the child-criterion evaluation gaps
   (the enum/numeric/unknown-name silent cells): the normalize-vs-refuse fork with the
   mechanism (mirror the primary path's ladder, or the typed loudness). Today's shape
   pinned.
3. **FILED [77](77-child-join-propagation.md)** — the propagation gaps (4c/4d): the
   child-alone update stale + the parent-update path drops the copies. The mechanism
   named (the reverse child-id → parent-record rebuild; the FK trees as the candidate
   carrier). The AGENTS-GUIDE carries the operational note.

**The guide:** docs/SEARCH-GUIDE.md §5 Searching through children (the flattened-copy
mental model, the declaration recipe, the ANY semantics, the String-exact contract,
the id dance, the policies + the propagation caveat, the durability/MVCC, the
FK-vs-childsearch disambiguation table) + the §4 matrix child row + the runner ×3
(`childJoinAnswersThroughAnyMatchedChild`, `.childJoinIsStringExactOnBothSides`,
`.childJoinIdDanceAndReopen`) — the verbatim check 24/24 blocks + the entity/helper
fences; the one explicitly-marked exception = the declaration sketch (the annotation
lines verbatim, the fields abbreviated; the entities themselves are suite files).

**The cross-links:** EMBEDDING § Cascade save, foreign keys (the disambiguation
pointer), AGENTS-GUIDE §5 (the propagation operational note), README (the docs-table
row's contents updated).

**The gates:** the code change (the builder fix) → the full suite **1971/0f/0e
BUILD SUCCESS ×3**; the docs state → the suite ×1 with the runner (the final tree).
Not pushed.

**Out of scope, held:** the join's cost profile (a separate task if the perf work
justifies); the FK enforcement (documented in EMBEDDING — linked); the API changes
(the operator naming/extension rides 76's decision).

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
