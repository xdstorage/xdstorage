---
title: "[2.3.0][FTS] The full-text search implementation — @XdStorageFullTextSearchField (the String/the String-collection), per-class indexes with the per-field postings, BM25, the blocking fts-build + the automatic engine-level embedding, the rebuild-from-data recovery; the ranked OR-default (D-RANK), the hybrid stop-words (D-STOP), the Damerau typo tiers (D-TYPO, the phase 2)"
labels: [2.3.0-train, engine, search, fulltext, agents, mcp, p1]
status: in-progress → the CORE LANDED 2026-12-17 on feature/fts-main (37587f75 the owner's trie prototype + d7fcf241 the revealer round + 314a743b the test pack + the FTS-completion round): the annotation (the String/the String-collection, the loud refusals otherwise), the trie-as-engine-objects index (the save/update auto-embed, the delete natural drop via the MVCC posting resolution, the rebuild-at-open), D-RANK (the OR-ranked matched-count DESC), the hit = (id, words, object — the MVCC-consistent loads), fullTextStatus (BUILT/MISSING + the count), the MCP storage_fulltext_search/fts_status, the sidecar /fts//fts-status, the shell ft/fts-status, the MODEL.yaml fulltext row; the pack = 39 pins green, the estate 2292+/0/0. THE DESIGN EVOLUTION vs this file's original (the inverted-index sketch): the trie = the ONE global index (the per-field attribution = the phase-2 per-field tries), BM25/DF-cap = deferred (the matched-count primary landed), fts-build/fts-delta/state-file = NOT NEEDED (the incremental trie + the engine's own recovery replaced the build pipeline), the fuzzy Damerau = the phase 2. The walls measurement = the follow-up.

## Summary

The design = READY (the analysis documents, the sections referenced per item).
This task = the implementation. THE ONE-LINE: the annotated text fields
become searchable — tokenized, stemmed (the RU+EN Snowball), BM25-ranked,
auto-embedded on every write through ANY path, recovered by the
rebuild-from-data; the search returns (id, tags, matched field, score).

## THE DESIGN REFERENCES (the section map)

- The landscape: [docs/analysis/FULLTEXT-SEARCH-LANDSCAPE.md](../../analysis/FULLTEXT-SEARCH-LANDSCAPE.md)
  — §0 the niche filters, §1 the survey, §2 the own-wheel precedents
  (SurrealDB/TursoDB/FTS5), §3 the irreducible inventory, §5 the risks;
- The design: [docs/analysis/FULLTEXT-SEARCH-DESIGN.md](../../analysis/FULLTEXT-SEARCH-DESIGN.md)
  — §2 the annotation + the MODEL integration; §3 the result shape; §4
  **D-INDEX** (the per-class indexes, the per-field postings); §5 the
  lifecycle (5.1 the blocking build, 5.2 the automatic embedding, 5.3 the
  recovery matrix); §6 the state file format; §7.1 **D-RANK**, §7.2
  **D-STOP**, §7.3 **D-TYPO** (the phase 2); §8 the performance estimates;
  §9 the open questions (the fold cadence, the multi-thread build, the
  stop-words config, the OR scoring).

## THE TOOL DESCRIPTIONS (the full surface)

### The engine — IXdFileStorage

```java
// THE SEARCH — the ranked full-text over the @XdStorageFullTextSearchField fields
List<XdStorageFullTextHit> searchFullText(Class<?> clazz, String query,
        IXdStorageTransaction tx, int limit);
// OR-RANKED (the default; D-RANK §7.1): the candidates = the union (>=1 term),
// the sort = (1) the DISTINCT matched-term count desc, (2) BM25 desc.
List<XdStorageFullTextHit> searchFullText(Class<?> clazz, String query,
        IXdStorageTransaction tx, int limit, boolean requireAllTerms);
// requireAllTerms=true = the strict AND (the pinned filter before the ranking).

// PHASE 2 (after the exact core is pinned; D-TYPO §7.3):
List<XdStorageFullTextHit> searchFullText(Class<?> clazz, String query,
        IXdStorageTransaction tx, int limit, boolean requireAllTerms,
        boolean fuzzy);   // the Damerau-Levenshtein tiers 0/<=4, 1/5-7, 2/>=8, the BK-tree candidates

// THE BUILD/MAINTENANCE — the blocking, the write seat + the full-base lock (design §5.1)
void buildFullTextIndex(Class<?> clazz);   // one class
void buildFullTextIndex();                 // every FTS-declaring class

// THE STATE — the agent-visible (design §2, the MODEL.yaml stamps)
XdStorageFullTextStatus fullTextStatus(Class<?> clazz);
//   state = BUILT | STALE (the analyzer/generation mismatch — the searches refuse
//   naming fts-build) | MISSING; + the generation, the recordCount.

// THE HIT (design §3):
public final class XdStorageFullTextHit {
    String id;               // the record's id — the load through the id-index on demand
    List<String> tags;       // the record's tags field, [] when absent
    String field;            // THE FIELD where the hit occurred (the per-field postings)
    double score;            // the BM25 rank (the sort key)
    boolean fuzzy;           // the phase 2: the typo-tier match marker
}
// The hit granularity = (record, field): a record matching in the body AND the
// title = two entries (the dedupe by id = the caller's choice).
```

### The MCP — the catalog additions (`xdstorage mcp <folder>`)

| Tool | Input | Output |
|---|---|---|
| `storage_fulltext_search` | `{class, query, limit?, mode? ("or"\|"and"), fuzzy? (the phase 2)}` | `{class, hits: [{id, tags, field, score}], total, tookMs, hints}` — the hints = the routing (the zero hits → the tags/search guidance, the honest family) |
| `storage_fts_status` | `{class}` | `{state: "BUILT"\|"STALE"\|"MISSING", generation, recordCount, fields}` — the agent-visible build state |

The write family unchanged — THE EMBEDDING = AUTOMATIC at the engine level:
the storage_write / the storage save = the FTS delta rides the same
transaction (the design §5.2; the agents do nothing extra).

### The sidecar HTTP (the read-only — no --write needed)

| Endpoint | Params | Output |
|---|---|---|
| `GET /fts` | `class, q, limit?, mode? (and\|or), fuzzy?` | `{hits: [{id, tags, field, score}], total, tookMs}` |
| `GET /fts-status` | `class` | the status map (as above) |

### The shell (the use-context)

- `ft <terms...>` — the full-text search over the current class (`--and`, `--fuzzy` flags);
- `fts-status` — the state line.

### MODEL.yaml (the agent-readable inventory — design §2)

```yaml
classes:
  - name: MemoryEntry
    fulltext:
      fields: [body, tags]
      generation: 3
      recordCount: 53192
```

## THE TESTS (the red-before pins — write FIRST, per the house TDD)

1. **`XdStorageFullTextAnalyzerTest`** — the tokenizer + the lowercase/unicode
   + the RU/EN Snowball + the static stop core: «Заметка» ≡ «заметка» ≡ the
   stem «заметк»; the mixed RU/EN; the numbers/code preserved as the terms.
2. **`XdStorageFullTextPostingsTest`** — the postings deltas: the save → the
   in-map embed (the searchable in the same tx); the update = the old-terms
   out + the new in; the delete = the removal; the collection field = the
   element-wise.
3. **`XdStorageFullTextSearchRankTest`** — D-RANK: the OR-ranked (the
   matched-count primary, the BM25 secondary), mode=AND strict, the hit
   granularity = (record, field), the tags carry, the top-K limit.
4. **`XdStorageFullTextStopWordsTest`** — the static core skip + **the
   DF-cap** (>40% @≥100 docs excluded, the small-class guard, the query-side
   skip never the zero-result cause).
5. **`XdStorageFullTextBuildRecoveryTest`** — the blocking build on the ready
   base (the wall recorded); the torn state.fts = THE REBUILD-FROM-DATA (the
   data intact, the index reconstructed, the loud WARN); the journal deltas
   replay; the analyzer-version mismatch = the STALE refusal naming
   `fts-build`.
6. **`XdStorageFullTextAutoEmbedTest`** — EVERY write path embeds
   automatically: the application save / the sidecar POST /write / the MCP
   storage_write — one folder, all three paths, the FTS visible to all.
7. **`XdStorageFullTextCompatTest`** — the OLD readers (the pre-FTS journal
   replay) SKIP the unknown fts-delta ops gracefully (the forward-compat);
   the non-FTS classes = byte-identical behavior (no overhead, no changes).
8. **PHASE 2** — `XdStorageFullTextFuzzyTest` — the Damerau tiers
   (0/≤4, 1/5–7, 2/≥8), the BK-tree candidates, the EXACT-first tiering, the
   `fuzzy: true` marking. (The separate commit after the core pins.)

## Acceptance

- [ ] The annotation `@XdStorageFullTextSearchField` + the registration
      (the String/the collection only — the loud refusals otherwise) + the
      MODEL.yaml fulltext inventory (the red: the pins 1–2).
- [ ] The engine `searchFullText` (+ the hits) with D-RANK/D-STOP per the
      pins 3–4.
- [ ] `fts-build` (the blocking, the CLI `xdstorage fts-build`) + the
      recovery matrix per the pin 5 (the torn = the rebuild-from-data, the
      deltas = the replay, the STALE = the loud).
- [ ] The automatic embedding across the write paths per the pin 6 (the
      engine-level hook; the agents do nothing extra).
- [ ] The compat per the pin 7 (the old readers skip the fts-delta; the
      non-FTS classes untouched).
- [ ] The MCP `storage_fulltext_search` + `storage_fts_status`; the sidecar
      `/fts` + `/fts-status`; the shell `ft` + `fts-status`; AGENT-ACCESS-
      GUIDE § the gated writes gains the fulltext rows; MODEL-GUIDE gains
      the annotation row.
- [ ] The walls measured (the same-instrument: XdSidecarWriteDriver's fts
      mode + the in-process runner): the write overhead +1–2 ms (the
      disclosed estimate — the measured number lands), the search < 10 ms
      @10⁵, the blocking build 10–50 s @10⁵ — every estimate of the design
      §8 either confirmed or corrected in BENCHMARKS.
- [ ] The estate ×3 green (the full suite + the tools tests) — the quiet
      machine, the stop/run_all cycle.

Estimate: 2–3 sess (the core pins + the surfaces + the walls; the fuzzy =
the phase-2 follow-up task).

## References

- [The landscape](../../analysis/FULLTEXT-SEARCH-LANDSCAPE.md) and
  [the design](../../analysis/FULLTEXT-SEARCH-DESIGN.md) — the section map above;
- [24 SWEET1E5](24-sweet-spot-1e5-row.md) / [43 SIDEWALL](43-sidecar-write-throughput.md)
  — the size window, the write walls, the instrument family;
- [32 IDXTORN](32-idxtorn.md) — the torn-index = rebuild-from-data pattern;
- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the journal deltas carrier;
- [26 MCPGATE](26-mcpgate.md) — the MCP catalog conventions;
- [45 SIDEBATCH](45-sidebatch-optimization.md) — the sibling write optimization.
