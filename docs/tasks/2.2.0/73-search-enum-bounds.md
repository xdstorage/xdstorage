---
title: "[2.2.0][ENUMBOUNDS] The enum bounds beyond EQUALS — IN-by-name-strings answers silently empty and the RANGE bounds are not served (enum = silently empty, strings = loudly refused): the semantics decision + the pins"
labels: [2.2.0-train, P1, engine, search, bug]
status: done (fixed 2026-12-05, feature/2.2.0-srchfix2: the decision = the hybrid — IN normalizes (the ladder), RANGE refuses LOUDLY in both forms (the order question = the 2.3.0 design, filed 2.3.0/01); the pins flipped red→green in the same commit)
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

## The resolution (2026-12-05, feature/2.2.0-srchfix2)

The decision = **the hybrid** (a better fork per the acceptance): **IN normalizes** —
the completion of the task-70 contract (IN = the union of the per-value EQUALS, and
the EQUALS string form already served; the elements now compare through the same
ladder `IXdStorageCriterionOperator.compareValues`: the natural compare → the numeric
pair → the `String.valueOf` name fallback — the enum field answers BOTH the constant
list and the name-string list); **RANGE refuses LOUDLY in BOTH forms** — the enum
gate in `XdStorageSearchManager.validateOrderBound` (BEFORE the isInstance check, so
the constant bound joins the string bound's loudness): the tree's NAME-alphabetical
key order and the enum's declaration-ordinal compareTo disagree, a range answer would
guess an order, and guessing silently was exactly the pre-73 trap (the walk served
the name order while the record filter compared ordinally — the silent empty). The
loud message names the reason, the EQUALS/IN alternative, and the 2.3.0 tail
([2.3.0/01-enum-range-api.md](../2.3.0/01-enum-range-api.md) — the explicit
order-contract range API). The genuinely foreign bounds (a numeric bound on an enum
tree) keep refusing under the same gate's fallthrough.

## Acceptance criteria

- [x] The decision recorded here (the fork above, or a better one).
- [x] The chosen behavior implemented (or the wontfix re-label) with red-before pins:
      the current silent cells asserted as the trap, then flipped/kept per the decision
      (the runner's `.enumRangeBoundsAreNotServed` updates in the same commit).
      WAS: the today-shape pin green (the string GT loud ✓, the enum-object GT = 0 —
      the silent trap, the IN-constants = 4); the flipped pin ran RED against the
      pre-fix engine (the IN-string list answered 0, expected 4). BECAME: the IN
      both forms = 4; the RANGE both forms = the loud refusal (assertThrows ×2).
      The operator's own unit pin `XdStorageRangeSearchQueryTest.mixedTypeFailsLoudly`
      flipped too (the "IN is equals-membership: a foreign type simply never
      matches" cell — the numeric-looking strings now coerce against the Long
      field = {id-10, id-20}; the genuinely foreign strings still never match) —
      caught by the first ×3 run as the deterministic 1f, flipped consciously.
- [x] docs/SEARCH-GUIDE.md §6 and §4's enum row synced (the IN both-forms block, the
      RANGE both-loud block, the practical recipe + the 2.3.0 pointer); the runner's
      `[guide: enum-in]` / `[guide: enum-range-trap]` blocks verbatim. The coverage
      matrix carries no enum cells (its CODES set is the string/word domain) — the
      enum cells live in the runner + the 70 repro pin, both updated.
- [ ] Full suite green ×1 (the release bar ×3 = the train-final pass).

Estimate: 0.5–1 session (the decision + the normalization pin; the range-walk
normalization rides the existing seek-template machinery).

## References

- [72-search-guide.md](72-search-guide.md) (the discovery + the runner), [70-searchfixes.md](70-searchfixes.md)
  (the EQUALS normalization precedent — the fix shape to mirror), [71-search-coverage.md](71-search-coverage.md)
  (the matrix), the MIXEDKEY loudness contract (2.1.0's A2.3, the CHANGELOG entry).
