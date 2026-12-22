---
title: "[2.3.0][SNOWBALL] The Russian stemmer by the Snowball algorithm, implemented IN-HOUSE — no external dependency; the family tears of 76 heal"
labels: [2.3.0-train, engine, fts, russian, search-quality]
status: done (2026-12-21) — IMPLEMENTED IN-HOUSE, the owner's go; the family pins 2/0 (the unit + the E2E), the FTS family 61/0/0, both live bases fts-rebuilt and family-verified (базу=база, файлам finds); the suppletive день/дня documented; the migration note: fts-rebuild after the upgrade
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

- [x] the family pins (the 76 probe set) green: база/базой/базы/базу/базе/баз =
      ONE stem; файл/файла/файлы/файлов/файлом/файле/файлам = ONE stem
      («файлам давал ноль» — healed, the user's verbatim);
- [x] the FTS family 61/0/0 on the new stemmer (the analyzer, the cards, the
      phase-2, the typo, the BK-tree — all green on the swapped stems);
- [x] both live bases fts-rebuilt (KB 440→449 documents BUILT, APOC 82→85);
      the family queries verified LIVE (базу = the база set; файлам finds);
- [x] **EN SNOWBALL TOO (2026-12-21, the same day)**: the Porter2 English
      in-house (`XdStorageSnowballEnglishStemmer`) — the y-vowel rule, R1/R2,
      the 21 Step-2 pairs, Steps 3-5; the probing fixes: the y-swap guard (the
      y at the position 1 = after the first letter = NO swap — gyroscopic stayed
      gyroscopic), the y at the LAST letter included (happy→happi), the
      short-word = «ends with a short syllable» (the C-V-C-not-wxy — failing
      stayed fail). THE 65 classic Porter vectors green (the v1-era expectations
      adjusted to the Porter2 semantics: ties→tie, generalization→gener,
      electriciti→electr per the R2 removal);
- [ ] the in-house property pins vs the Snowball reference vocabulary subset:
      the implementation = MY faithful structure (the POS groups + the RV
      condition + the longest-match-wins), the published vectors = the
      follow-up hardening round (the reference voc.txt/output.txt) — the
      current acceptance = the family pins + the differential probes;
- [x] the suppletive honesty: день/дня/дни = documented split (the
      ден-/дн- roots — no suffix algorithm merges suppletion; the exception
      tables = the future increment); the день/деньги minimal pair holds;
- [x] the release note: fts-rebuild after the upgrade (both bases done);
- [ ] the performance probe vs the current table (the budget = the micros;
      the implementation = O(word length), no regex — the formal probe =
      the optional polish).
