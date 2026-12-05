---
title: "[2.2.0][ENUMBOUNDS] The enum bounds beyond EQUALS — IN-by-name-strings answers silently empty and the RANGE bounds are not served (enum = silently empty, strings = loudly refused): the semantics decision + the pins"
labels: [2.2.0-train, P1, engine, search, bug]
status: open (filed 2026-12-05 by SRCHGUIDE 72: the probed asymmetry is documented in docs/SEARCH-GUIDE.md §5 and pinned by SearchGuideExamplesTest.enumEqualsAnswersBothForms/.enumRangeBoundsAreNotServed — this task owns the engine-side decision and the fix or the loudness)
---

## Summary

The task-manager probe (SRCHGUIDE 72's discovery pass, the 4-task enum domain, live AND
post-reopen — identical answers) established the enum-field query contract as it stands
today:

| Criterion | the enum-constant form | the name-string form |
|---|---|---|
| EQUALS | serves ✓ (the task-70 fix) | serves ✓ |
| IN | serves ✓ | **answers silently empty** |
| GT / GTE / LT / LTE / BETWEEN | **answers silently empty** | **fails loudly** (the designed mixed-type refusal — the bound's normalized name-string form is foreign to the declared enum type) |

Every cell above is pinned by `SearchGuideExamplesTest` (the guide-runner; the guide:
[docs/SEARCH-GUIDE.md](../../SEARCH-GUIDE.md) § The enum semantics). The task-70
record's "the RANGE-by-enum semantics documented (the name-alphabetical via the string
fallback, NOT the ordinal)" describes the TREE's internal order — it is **not
expressible through the range API** under the current behavior.

## Why it is a finding

The silent-empty middle cells contradict both house principles at once: an honest seek
answers honestly (the EQUALS string form serves!), and a type mismatch refuses loudly
(the string RANGE bound refuses!). The user who writes `GT TaskStatus.DONE` gets 0
instead of 3 or an error — the exact trap class the field feedback round (70) was
about, one operator over.

## The decision to make (the maintainer's call)

1. **Normalize everywhere (serve)**: the IN elements and the range bounds take the
   enum-object form and normalize to the name string symmetrically with the writer —
   the ranges then serve name-alphabetically (the 70 record's documented order becomes
   reachable). The mixed-type loudness stays for genuinely foreign types (a numeric
   bound on an enum tree still refuses).
2. **Refuse loudly everywhere**: the string forms (IN elements, EQUALS stays as the
   70 fix?) — at minimum the RANGE enum-object bound joins the string bound's loud
   refusal; no silent empties remain.
3. **Document as-is**: the guide already documents the exact behavior (§5); this
   option only re-labels the task as wontfix — the silent cells stay traps.

## Acceptance criteria

- [ ] The decision recorded here (the fork above, or a better one).
- [ ] The chosen behavior implemented (or the wontfix re-label) with red-before pins:
      the current silent cells asserted as the trap, then flipped/kept per the decision
      (the runner's `.enumRangeBoundsAreNotServed` updates in the same commit).
- [ ] docs/SEARCH-GUIDE.md §5 and `XdStorageSearchCoverageMatrixTest`'s enum cells
      synced with the decision (the guide ↔ the matrix ↔ the pins = one truth).
- [ ] Full suite green ×1 (the release bar ×3 = the train-final pass).

Estimate: 0.5–1 session (the decision + the normalization pin; the range-walk
normalization rides the existing seek-template machinery).

## References

- [72-search-guide.md](72-search-guide.md) (the discovery + the runner), [70-searchfixes.md](70-searchfixes.md)
  (the EQUALS normalization precedent — the fix shape to mirror), [71-search-coverage.md](71-search-coverage.md)
  (the matrix), the MIXEDKEY loudness contract (2.1.0's A2.3, the CHANGELOG entry).
