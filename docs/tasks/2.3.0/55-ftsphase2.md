---
title: "[2.3.0][FTSPHASE2] FTS phase-2: Damerau-fuzzy (the typo tiers by length: ≤4 = exact, 5–7 = 1 edit, ≥8 = 2), BM25 scoring (the query-time tf × idf — tf = the card-counts, df = the leaf postings, N = the corpus walk), the per-field hit attribution (the best-field by the matched-form counts) — ALL query-time over the v2.1 catalogue, no index-format changes"
labels: [2.3.0-train, engine, search, fulltext, quality, p1]
status: done (2026-12-17, the same session — the query-time implementation over the v2.1 catalogue; the pins 5/0, the pack 47/0/0, the estate 2280/0/0, the live smoke: «восстоновление» → 2 hits fuzzy=true field=body score=0.051; the BK-tree = deferred (the linear key-scan = fine at this scale); filed 2026-12-17 — the phase-2 of 47 per the maintainer's «Нужно сделать! Это хорошие фичи»; the KEY INSIGHT: all three = computable at the query time over the v2.1 one-document catalogue + the documents — no postings schema change)

## Summary

Three phase-2 features, the query-time implementation over the v2.1 catalogue:

1. **THE FUZZY (D-TYPO §7.3)**: the query stem misses the catalogue → the
   Damerau-Levenshtein scan over the root keys with the length tiers: the stem
   ≤4 chars = exact only (0 edits); 5–7 = 1 edit; ≥8 = 2 edits. The matched
   roots = the hits marked `fuzzy=true`; the exact hits rank above the fuzzy.
2. **THE BM25 (D-RANK §7.1 full)**: the score = Σ_roots idf × (tf·(k1+1))/(tf+k1),
   k1=1.2; idf = ln(1 + (N−df+0.5)/(df+0.5)); df = the leaf postings size, N =
   the corpus distinct-doc walk per query, tf = the per-form counts (the v3
   card machinery). The rank = (1) the distinct matched roots DESC, (2) the
   BM25 score DESC; the score = exposed on the hit. The length normalization
   (b) = deferred (the honest note).
3. **THE PER-FIELD ATTRIBUTION**: the hit = the best-field by the matched-form
   counts per FTS field («where did it match: body or description?»).

## THE PINS (the red-before discipline)

1. **`Phase2FuzzyPin`** — «восстоновление» (the typo, 6 chars, 1 edit) finds
   the note; fuzzy=true; the clean query = fuzzy=false; the ≤4-char stem with
   1 edit = NOT matched (the tier discipline).
2. **`Phase2BM25Pin`** — the two docs, the same root, tf 5 vs 1: the tf-5
   ranks first; the score = exposed and monotone in tf.
3. **`Phase2FieldPin`** — the match in the body only → field="body"; in the
   description only → field="description"; both → the argmax by the counts.
4. **The pack regression** — the 42 existing pins stay green (the format grows
   additively; the ranking primary unchanged).

## Acceptance

- [ ] The pins 1–4 green; the estate ×3 green.
- [ ] The live smoke on the 412-doc base: the typo query finds, the cards
      carry score/field/fuzzy.
- [ ] The surfaces: the MCP/sidecar cards += score, fuzzy, field; the shell
      ft += the markers.
- [ ] MODEL-GUIDE §9.1 + the 47 task status = the phase-2 rows.

Estimate: 1 sess (all three = the query-time over the existing machinery).

## References

- docs/analysis/FULLTEXT-SEARCH-DESIGN.md §7.1 (D-RANK), §7.3 (D-TYPO);
- [47 FTS](47-fts-fulltext.md) — the v2.1+v3 base;
- The dogfooding feedback (2026-12-17): the typo-sensitivity = the top gap.
