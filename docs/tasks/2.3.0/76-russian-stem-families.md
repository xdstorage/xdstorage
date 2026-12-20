---
title: "[2.3.0][RUSTEM] The Russian stem families tear — the instrumental «-ой», the short stems, the файл split; the fuzzy outranks the exact"
labels: [2.3.0-train, engine, fts, search-quality, real-user, russian]
status: done (2026-12-21, SPLIT) — the rank half LANDED (the exact-over-fuzzy tier, the pin XdStorageFullTextRankExactFirstPinTest 1/0 — «щукой» no longer outranks «рукой»); the stemmer half = MOVED to 79 (the in-house Snowball — the family tears die there)
---

## The source

The external user's second report (2026-12-21), the finding 5: «Большинство
падежей и регистр понимаются, но семьи форм местами рвутся». **Reproduced on
the live KB base the same day** (the /fts probes, the per-hit word forms):

- «база» → the hits carry {база, базе, базы, базу}; «базой» → **a SEPARATE
  root** {базой} (the docs 84/442 — disjoint from the база hits). The
  instrumental «-ой» does not join its word's family; «базовый»/«базовые»
  arrive only through the fuzzy.
- «файл» → {файл, файла} = the family A; «файлы» → {файлы, файлов, файле,
  файлах} = the family B. The query «файлам» answers ZERO.
- «день», «дня», «дни» = three separate families (the query «день» finds only
  the exact form). The same «чай»/«чаю».
- **THE RANK INVERSION**: the query «рукой» ranks the note with «щукой» (the
  fuzzy, the Damerau distance 1) FIRST and the note with the exact «рукой»
  second — the BM25 idf favors the RARE fuzzy root over the exact match. The
  exact must outrank the fuzzy at the same matched-count level (the rank =
  the exact-first, then the matched-count, then the score — or the fuzzy
  score penalty).

## The diagnosis

The analyzer's Russian stemming = the suffix-strip rules with gaps (the
instrumental -ой, the short-stem words where the strip stops too early or too
late, the nominative-vs-oblique splits like файл/файлы). The original design
survey named **the RU Snowball as the one external dependency** — it never
landed; the shipped stemmer = the in-house table.

## The ladder (the design round = the owner's call)

- **A. The true RU Snowball** (the Apache Snowball stemmer, the one dep): the
  correct families out of the box; the dependency cost + the rebuild required
  (the roots change → the catalogues re-index).
- **B. The extended suffix table** (the in-house): the targeted fixes (-ой,
  -ам/-ям, the short-stem rules) — no new dep, but every RU case = a new
  table entry forever; the «день»-class words = the hard cases.
- **Either way**: the rank fix is INDEPENDENT — the fuzzy hits = the score
  penalty (×0.5?) or the rank tier above the BM25; the pin = «рукой» ranks
  the exact note first.
- **The migration**: the stem changes → the existing catalogues answer the
  stale roots until `fts-rebuild` (the standard heal; the release note).

## The acceptance

- [ ] the family pins (the 79 stemmer round): «база»/«базой» = one root;
      «файл»…«файлам» = one root; «день»/«дня»/«дни» = one root;
- [x] the rank pin `XdStorageFullTextRankExactFirstPinTest` 1/0: the exact
      «руководство» doc outranks the fuzzy «щуководство» doc (the long stems —
      the 3-char stems sit in the exact-only tier, the 79 stemmer round owns
      the short-stem tears);
- [ ] the full-text estate green (the family 58/0/0 at the filing time);
- [ ] the release note: fts-rebuild after the upgrade (the roots changed).
