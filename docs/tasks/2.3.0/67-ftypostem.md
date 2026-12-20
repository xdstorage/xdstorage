---
title: "[2.3.0][FTYPOSTEM] The FTS typo search on the multi-class base — the union of the within-tier roots (not the hash lottery), the composite hit key, the tolerant posting reader; the live maintenance (fts-rebuild)"
labels: [2.3.0-train, engine, fts, P1]
status: done (2026-12-20) — see THE ACCEPTANCE; the original typo-stem hypothesis REFUTED by the probe
---

## The finding (the MCP FTS pull, 2026-12-20)

«восстоновление» = 0 hits on the live base while «восстановление» = 4. The original
hypothesis (the stem-vs-stem distance exceeds the tier) was REFUTED by the probe:
stem(восстановлен) vs stem(восстоновлен) = **1 edit ≤ tier 2** — the scan should match.
The end-to-end engine pin on a fresh base = GREEN (the typo finds).

## The real causes (three stacked layers)

1. **THE HASH LOTTERY**: the phase-2 Damerau scan took the FIRST within-tier root and
   `break`-ed — on a multi-class base that root could belong to ANOTHER class (its
   documents then all dropped by the class filter = the honest zero), or to a root whose
   documents fail to resolve.
2. **THE BARE-ID COLLISION**: the hits builder keyed by the BARE document id — two
   records of DIFFERENT classes with id=1 merged into one hit (the survivor = the
   iteration luck), the neighbor silently gone.
3. **THE STALE POSTINGS on the live base**: the paragraphs exited the FTS (the search
   mirrors round), the catalogue still carried their postings — the documented
   `fts-rebuild` heal had never been run after the backfill.

## The fixes

- **THE UNION**: the scan collects ALL the within-tier roots (plus the exact root) —
  the documents = the union; the builder merges by the document id; the class filter
  then keeps what it knows, per class, deterministically. The scan cost = the O(roots)
  Damerau per query stem (~ms at 14k roots; the BK-tree = the future optimization).
- **THE COMPOSITE HIT KEY**: the builder's collector keys by (class#id); the HIT id
  stays the bare doc id (the card shape the consumers pin).
- **THE TOLERANT READER**: the unresolvable posting (the absent/deleted/unloadable
  class) = skip + the loud WARN naming class/id/root and the heal (`fts-rebuild`) —
  the search serves the rest instead of dying (the narrow-classpath mount hit it live).
- **THE LIVE MAINTENANCE**: `fts-rebuild /home/evgeny/xdstore-kb` run in the
  maintenance window (DocumentEntry 432 records/124s + TaskEntry 192/54s) — the stale
  postings dropped.

## The acceptance

- [x] `XdStorageFullTextTypoStemPinTest` 3/0: the end-to-end long-RU typo on the COLD
      reopen; **the lottery regression** (two classes in the tier — the class-filtered
      search finds ITS document deterministically); the cross-class id=1 collision
      (both hits exist, the filter keeps each class's own);
- [x] the FTS family green (Search 9/0, Phase2 5/0, IndexScope 2/0);
- [x] the live verification through MCP (the final report);
- [x] the full engine gate + the tools suite.
