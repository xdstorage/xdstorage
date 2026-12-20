---
title: "[2.3.0][SNOWBALL] The Russian stemmer by the Snowball algorithm, implemented IN-HOUSE — no external dependency; the family tears of 76 heal"
labels: [2.3.0-train, engine, fts, russian, search-quality]
status: open (2026-12-21) — the owner's decision: NO third-party snowball dependency; the in-house implementation approved for a later round («будем делать, время позволяет»)
---

## The decision (the owner, 2026-12-21)

The task 76's ladder option A (the Apache Snowball dependency) = REFUSED.
The path = **implement the Snowball Russian stemming algorithm IN-HOUSE** (the
algorithm is public — the Snowball project publishes the specifications and
the reference implementations; we implement the algorithm, we do not vendor
the artifact). The round happens when time allows; until then 76's suffix
table stays as-is (the fuzzy mitigates the tears).

## The scope

- The Russian Snowball (Porter-2) algorithm in
  `io.github.xdstorage.fts.index` — the pure in-house implementation, the
  same package family as the current analyzer; NO new dependency (the
  release profile keeps the slf4j+commons-lang3-only surface).
- The correct families out of the box: the instrumental «-ой» joins its noun
  (the 76 probe set: база/базой one root; файл…файлам one root;
  день/дня/дни one root).
- The swap must be UNIFORM across the write and the query paths (the
  analyzer is the single stem point — the swap = one class).
- **The migration**: the roots change wholesale → every FTS base answers the
  stale roots until `fts-rebuild` (the release note + the tools already
  carry the heal; the upgrade note in the CHANGELOG and the DEPLOYMENT).
- The English side: keep the current behavior (the Snowball EN could ride
  the same round if cheap; otherwise untouched).
- The rank fix from 76 (the exact > the fuzzy) lands INDEPENDENTLY — see the
  76 file.

## The acceptance

- [ ] the family pins (the 76 probe set) green on the new stemmer;
- [ ] the in-house property pins: the algorithm = the Snowball Russian
      reference behavior (the published test vocabulary subset);
- [ ] the FTS family green; the full engine gate;
- [ ] the release note: fts-rebuild after the upgrade;
- [ ] the performance probe: the stem cost vs the current table (the
      analyzer runs per token per write/query — the budget stays in the
      micros).
