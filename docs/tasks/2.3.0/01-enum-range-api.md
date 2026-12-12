---
title: "[2.3.0][ENUMRANGE] The enum range API — a bounded range over an enum-typed index field, with an EXPLICIT order (the name-alphabetical vs the declaration ordinal), instead of the 2.2.0 loud refusal"
labels: [2.3.0-train, engine, search, feature]
status: done (2026-12-12, feature/search-range-api 409877f9): the enum range API
LANDED — the explicit order contract: XdStorageEnumRange.byName(from, to) = the
NAME-alphabetical bounded walk (the tree's own order; the constants or the name
strings, one form per range), .byOrdinal(from, to) = the declaration-ordinal
fetch-filter over the name-ordered walk (the scan-shaped plan, labeled honestly
by explain()); the mixed/cross-class/numeric bound forms refuse at construction;
the ambiguous plain-form bounds keep the 2.2.0 loud refusal — the message now
names the API forms; the one-sided range bounds (GT/GTE/LT/LTE over an enum)
keep refusing (no order form exists for them); the numeric bounds over an enum
tree keep refusing (the genuinely foreign types, 73 unchanged). TDD: the
compile-red (XdStorageEnumRangeTest, 8 cells) → the green 8/8; the runner
enumRangeExplicitOrdersServe + the [guide: enum-range-*] blocks verbatim;
SEARCH-GUIDE §4's enum row + §6 synced (the name order corrected: DONE < DRAFT).
Gates: the neighbors 72/0/0, the full suite on the branch (the closure run).
---

## Summary

2.2.0's ENUMBOUNDS round refused the whole range family over enum-declared index
fields loudly (both bound forms — the constant and the name string): the search tree
orders the enum keys by NAME alphabetically (the string fallback of the shared
compare ladder), while the enum's natural `compareTo` orders by the declaration
ordinal — a range answer depends on which order the caller expects, and guessing
one silently was the 2.2.0 trap (the enum-object bounds answered silently empty
because the walk's name order and the record filter's ordinal order disagreed).

The 2.3.0 design round owes the enum range an EXPLICIT order contract:

## The design space (the round's input)

- **The name-alphabetical order** (the tree's own order): the ranges serve as a pure
  bounded walk — the fastest, the zero-new-machinery cell, but "TODO after DONE"
  surprises every Java developer who expects the declaration order.
- **The declaration-ordinal order** (the enum's `compareTo`): the natural Java
  expectation, but the tree stores the name strings — serving the ordinal order needs
  either a per-query fetch-filter (the walk fetches, the filter applies the ordinal
  compare — the scan-shaped honesty in `explain()`) or an ordinal-indexed tree
  (the write-side change).
- **The explicit API**: an enum-range criterion that NAMES the order
  (`XdStorageRange.byName(...)` / `byOrdinal(...)` — or an operator flag), refusing
  the ambiguous plain-form bounds with today's loudness. The mixed bound forms
  (a constant on one end, a string on the other) stay refused — the ladder normalizes
  them, but the API should demand one form per query.
- The numeric bounds on an enum tree keep refusing loudly (the genuinely foreign
  types — the 2.2.0 contract unchanged).

## Acceptance criteria

- [ ] The order decision recorded here (the maintainer's call) + the API shape.
- [ ] The implementation with the red-before pins (the 2.2.0 loud-refusal cells
      become the served cells; the numeric-bounds refusal stays).
- [ ] SEARCH-GUIDE §4's enum row + §6 synced; the runner examples verbatim.

Estimate: 1–2 sessions (the design round included).

## References

- [../2.2.0/73-search-enum-bounds.md](../2.2.0/73-search-enum-bounds.md) (the 2.2.0
  round: the IN normalization + the loud refusal — the contract this task extends),
  the shared compare ladder (`XdStorageSearchIndexKey.compareValues` — the name
  fallback is why the tree orders by name).
