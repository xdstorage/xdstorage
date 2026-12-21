---
title: "[2.3.0][AUDIT2] The external user's second audit — the OR weak signal, the giant-note cards, the empty tags, the cross-process freshness, the dead loader"
labels: [2.3.0-train, fts, tools, docs, real-user]
status: partially done (2026-12-21) — the tags-from-labels, the enrichment cap, the OR-weakness signal, the giant hint, the loader rewrite, the freshness docs LANDED; the BM25 length/language review + the vector search roadmap = open
---

## The source

The external user's third report (the same Windows 11 / KB deployment): six
findings on the search quality and the operations, all reproduced/verified in
the code the same day.

## The findings and the dispositions

1. **The default OR hides the miss** — the query «векторный поиск эмбеддинги»
   answered 5 hits all on one word «поиск», the AND mode honestly answered 0.
   → **DONE (the signal)**: the multi-word OR answers now flag `weakOr: true` +
   the hint «all N matches hit ONE word of M — the common-word trap; mode=and
   for the strict intersect» when every hit matched exactly one query word.
   The structural review (the language-aware idf — «read» scoring high in the
   Russian corpus) = the design round below.
2. **The giant notes crowd out the precise ones + the 1.4–2.6 s latency** —
   the 230–295K-char notes matched by the incidental words (read/count/fresh)
   ranked top. → **PARTIALLY DONE**: the card enrichment = capped at the first
   60K chars per field (the hit marks `enrichmentCapped: true`, the tools add
   the note «the card counts = head-based; read via the windows») — the
   seconds-long cards die. The rank-quality fix (the length/language-aware
   scoring so the giants stop crowding) = the open design round: the BM25
   length normalization review + the stopword tiers per language.
3. **The tags empty in the cards while the records carry labels** → **DONE**:
   `probeTags` probes getTags then getLabels (the first non-empty wins — the
   KB model = labels; the pin XdStorageFullTextTagsAndCapPinTest covers).
4. **The cross-process freshness + the compact undocumented** → **DONE (the
   docs)**: DEPLOYMENT.md gains «Свежесть для read-only клиентов» (the mount
   = the snapshot as of the open; the refresh = the remount or the writer's
   checkpoint; `compact <folder>`); AGENT-ACCESS-GUIDE the same for the agents.
5. **No vector search; the docs say so** → **ACKNOWLEDGED**: the docs = honest
   by design. The vector/embedding search = the future roadmap (the blobs +
   the vector index — the new feature class; the candidate task beside 82).
6. **scripts/load_zcode_memory.py dead** (the MemoryEntry class + the /export
   403) → **DONE**: the rewrite — the KB DocumentEntry through the doc routes
   (POST /document + POST /doc-update for the labels), the dedupe via the
   by_slug /query (the export = not needed), the memory types → NOTE (the
   DocumentType enum has no project/feedback/user/reference).

## The acceptance

- [x] the pin XdStorageFullTextTagsAndCapPinTest 1/0: the labels surface as
      tags; the beyond-cap word still FINDS (the index = the full text) while
      the card counts stay head-based + the capped marker;
- [x] the OR weakness signal + the giant note (the tools, the surfaces);
- [x] the loader rewritten (the python syntax verified; the live run = the
      owner's deployment);
- [x] the docs: DEPLOYMENT + AGENT-ACCESS freshness/compact;
- [ ] **the design round**: the BM25 length/language-aware scoring (the giants
      + the English words in the Russian corpus), the flip 5 → the roadmap;
- [ ] the full engine + the tools gates.

## The notes

The user's six = all real. The response pattern = fix the cheap-honest now,
file the structural honestly (the #1 the deep rank, the #5 the vector), never
silence the audit by re-labelling. The tags/labels unification (the owner's
«нужно тегировать базу») = the loader now writes the labels properly; the old
records = add_labels on demand.
