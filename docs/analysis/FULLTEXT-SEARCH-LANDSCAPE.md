# The Full-Text Search Landscape — the survey before the own-wheel decision

> **2.3.0 analysis doc (2026-12-16)** — the maintainer's directive: «Собери
> информацию по полнотекстовому поиску. Какие есть инструменты, разбор: плюсы
> и минусы. Мы будем сами велосипед изобретать». The landscape as of 2025-12,
> web-grounded (the sources inline). The goal: NOT a survey for its own sake —
> the design input for XdStorage's own full-text search over the existing
> storage and the honest map of what we sign up to by building it ourselves.

## 0. The niche question (what we actually need)

XdStorage = the embedded, pure-Java, YAML-on-disk object store: no servers,
the human-reviewable files, the B+tree indexed field search today (EQUALS/IN/
ranges + the client-side filtering + the honest class scan). The missing piece
= **the full-text search over the text fields** (the notes' bodies, the tasks'
titles): the tokenized, morphology-aware, ranked (BM25) retrieval — the shape
the agents ask for (`memory_search` finds the exact tags/text today; the
fuzzy/word-form queries miss).

The hard filters any candidate must pass:
1. **Pure Java, in-process** — the no-servers positioning (SERVER = the
   anti-feature; the FP3 story = the JRE-only run).
2. **The jar-weight budget** — the artifact registry's standalone jar; a
   Lucene-class dependency (~tens of MB with the analyzers) = a positioning
   question, not a footnote.
3. **The durability model fit** — our journal + atomic commits + the
   self-recovery (36) = the index must survive the kills the same way (the
   torn-tree family is ALREADY a lived saga — 32 IDXTORN).
4. **The scale honesty** — the sweet-spot = 10⁴–2·10⁵ records per class
   (measured, 24/43); the FTS design point = the same window, not the
   billion-posting Lucene battlefield.

## 1. The landscape survey

| Engine | Language | Embeddable | Persistence | License | The strengths | The weaknesses FOR US |
|---|---|---|---|---|---|---|
| **Apache Lucene** (9.x/10) | Java | ✅ in-process, THE standard | own segment files (opaque binary) | Apache-2.0 | the gold standard: BM25, the analyzers (RU Snowball built-in), the segments/merges, 25 years of the hard decisions | the dependency weight (the core + analyzers-common = the tens-of-MB classpath); the index format = opaque binary beside our human-readable YAML — the reviewability/repairability story breaks; the version-locked indexes (the upgrade = the reindex) |
| **SQLite FTS5** | C | ✅ but via JNI | SQLite db file | public domain | the embeddable king in C: BM25 built-in, ~10 years battle-tested, the tiny footprint | NOT pure Java — the JNI native lib per platform = the platform-bound distribution (against the FP3/«runs anywhere»); the external storage engine (the own db file, the own durability — our journal/recovery does not cover it); the tokenizer pipeline = the basic (the RU morphology = the external) |
| **Tantivy** | Rust | ✅ (Rust; the bindings for .NET/etc) | own segment files | MIT | the Lucene-grade modern design, fast | Rust = the JNI/bindings bridge for Java = the same platform-bound story; no mature pure-Java binding |
| **Bleve** | Go | ✅ (Go) | own files | Apache-2.0 | the clean API, the pure-Go embeddability | Go — not callable from Java in-process |
| **Meilisearch** | Rust | ❌ server | own | MIT | the typo-tolerance UX (the Levenshtein-first search), zero-config | THE SERVER = the anti-feature; the separate process, the own persistence |
| **Typesense** | C++ | ❌ server | own (the in-memory fields) | **GPL-3.0** | the fast faceted search, the Raft HA | the server + the GPL = the double no |
| **Elasticsearch / OpenSearch / Solr** | Java | ⚠️ servers (Solr CAN embed — not recommended) | own (Lucene segments) | Apache-2.0 | the distribution, the ecosystem | the servers = the anti-feature; they ARE Lucene underneath — the weight without the embed |
| **RediSearch** | C | ❌ (Redis module = the server) | Redis persistence | the RSAL/SSPL-ish (the license history = the cautionary) | the query power | the Redis dependency = the server |
| **PG FTS (tsvector/GIN)** | C | ❌ the server | PostgreSQL | PostgreSQL | the mature RU support (the dictionaries!) | the server |
| **Manticore / Sphinx** | C++ | ❌ server | own | GPL-2.0/Apache-2.0 | the speed | the server + the GPL |

**The pattern that jumps out:** everything embeddable = either not-Java
(SQLite FTS5, Tantivy, Bleve) or Lucene itself. Everything Java + serverless
= Lucene. Everything else = a server (the anti-feature) or GPL.

## 2. The precedents for the own wheel (the companies that chose to build)

- **SurrealDB** wrote its own FTS instead of Lucene/Tantivy — the stated
  reason: to avoid introducing a separate query language and the external
  engine semantics into their embedded model.
- **TursoDB** built the native FTS ON TOP of Tantivy (the embed, not the
  from-scratch) — «beyond FTS5» = the transactional full-text.
- **SQLite FTS5 itself** = the existence proof: an inverted index + BM25
  inside an embedded database is a solved-shaped problem (~10 years in
  production).

The reading: the own engine = a legitimate choice WHEN the host has its own
storage/durability model and the external engine would either fork the
persistence or drag a server. Our situation = exactly that shape: our
journal, our atomic commits, our recovery — an embedded Lucene would live
BESIDE them (its own files, its own durability, its own recovery — the second
durability stack to babysit; the IDXTORN saga = the warning of exactly how
the index-outside-the-atomic-family bites).

## 3. What the own wheel must implement (the honest inventory)

The irreducible core (everything surveyed shares it):
1. **The analyzer pipeline**: the tokenizer → the lowercase/normalization →
   the stop-words → **the stemming/morphology**. The RU requirement: the
   Snowball Russian stemmer exists as a STANDALONE pure-Java artifact
   (com.github.rholder:snowball-stemmer, ~a few hundred KB, no Lucene
   dependency — the mtime-keyed note: the Lucene republishes the same
   org.tartarus.snowball classes = pick ONE source to avoid the class
   conflicts). The EN = the same Snowball. This = the ONLY external dep we
   genuinely need (the optional one — the truncated fallback = the prefix
   search).
2. **The inverted index**: the term → the postings (the doc-id list + the
   frequencies). THE DESIGN DECISION = where the postings live:
   - in-memory (the 10⁵ window: the postings for ~200 MB of text ≈ the
     tens-of-MB — fits; the rebuild at the open = the journal-replay-shaped
     cost) vs on-disk (the segments + the merges = the Lucene battlefield).
   - OUR B+tree infra = the existing on-disk postings candidate (the term →
     the doc-ids = the tree values; the IDXTORN lessons apply).
3. **The scoring: BM25** — k1/b1... the standard (k1≈1.2, b≈0.75). The
   reproducibility study (Kamphuis et al. 2020) found no significant
   effectiveness differences across the BM25 variants INCLUDING Lucene's —
   the textbook formula = enough. THE DOC FREQUENCY + the avg length = the
   index metadata to maintain.
4. **The incremental updates**: the insert/update/delete = the postings
   delta. OUR JOURNAL = the natural carrier (the FTS delta = a journal
   record; the replay rebuilds — the same recovery story as the data).
5. **The concurrency**: the readers = snapshot-safe (our MVCC); the writers =
   the same resource-lock family as the existing indexes.

The irreducibly HARD parts (the Lucene-years live here):
- The incremental segment management (the merge policy, the deletions'
  tombstones, the compaction) — for the in-memory-in-our-window design =
  REDUCED to «rebuild on open + the delta map» (the honest simplification
  our scale allows).
- The analyzer edge cases (the unicode, the mixed RU/EN, the numbers, the
  code-in-notes).
- The ranking quality tuning (the BM25 fields weights, the phrase queries —
  v1 = the simple OR/AND of the terms).

## 4. The sketch (the input for the design round, NOT the design)

- `@XdStorageObjectTextIndex(name="ftx", fields={"body","title"})` — the
  sibling of the existing search-index annotation.
- The write path: the save/update → the analyzer → the postings delta → the
  journal record + the in-memory map (+ the optional on-disk fold at the
  checkpoint = the existing checkpoint family).
- The read path: `XdStorageSearchQuery.text("запрос")` → the analyzer → the
  postings merge (the AND/OR) → the BM25 rank → the top-K → the record loads
  through the existing id-index (the freshness = our MVCC).
- The recovery: the in-memory rebuild at the open FROM THE DATA (the
  rebuild-from-data pattern = proven by IDXTORN 32's recovery leg!) — the
  postings = DERIVED state, never the source of truth: the torn FTS index =
  the rebuild, not the repair (THE KEY DESIGN WIN vs Lucene: our index =
  always reconstructable from the human-readable YAML).
- The API surface: the memory_search gains the fuzzy/text mode; the
  shell/mcp = the same query shape.

## 5. The honest risks of the own wheel

1. **The analyzers = the endless tail** (the unicode, the mixed-language,
   the domain terms). Mitigation: the Snowball + the whitespace/unicode
   tokenizer + the honest «v1 = lexical only» (no synonyms, no vectors —
   the hybrid = the later note; the LanceDB-class = out of the niche).
2. **The scale ceiling**: the in-memory postings at 2·10⁵ records × the
   2 KB text ≈ the manageable; the 10⁶+ = the on-disk postings = the next
   design round (the honest ceiling disclosure à la the sweet-spot table).
3. **The ranking quality vs Lucene**: the reproducibility study says the
   BM25 variant = not the differentiator; the analyzer quality = the real
   differentiator — the RU morphology = our priority #1.
4. **The maintenance**: the index bugs = the silent-wrong-results class
   (the DUPKEYS/IDXTORN sagas) — the pins discipline from day one (the
   red-before pins per the house rule).

## 6. The references

- SQLite FTS5 — https://sqlite.org/fts5.html
- Tantivy — https://github.com/quickwit-oss/tantivy
- SurrealDB's own-engine journey — https://surrealdb.com/blog/crafting-our-full-text-search-in-surrealdb-a-journey-beyond-lucene-and-tantivy
- TursoDB beyond FTS5 — https://turso.tech/blog/beyond-fts5
- Meilisearch/Typesense comparison — https://typesense.org/typesense-vs-meilisearch ; https://www.meilisearch.com/docs/resources/comparisons/typesense
- The BM25 variants reproducibility study — https://pmc.ncbi.nlm.nih.gov/articles/PMC7148026
- BM25 vs Lucene classic similarity — https://www.elastic.co/blog/found-bm-vs-lucene-default-similarity
- The standalone Snowball stemmer (the RU, no Lucene) — https://mvnrepository.com/artifact/com.github.rholder/snowball-stemmer
- Lucene RussianAnalyzer — https://lucene.apache.org/core/4_1_0/analyzers-common/org/apache/lucene/analysis/ru/RussianAnalyzer.html
- The inverted index/BM25 primer — https://mlq.ai/academy/retrieval-search-and-memory-systems/inverted-indexes-tf-idf-and-bm25
- The embedded FTS+vector comparison — https://infino.ai/blog/embedded-full-text-and-vector-search
