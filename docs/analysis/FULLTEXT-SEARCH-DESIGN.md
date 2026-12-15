# The Full-Text Search Design — the design round for XdStorage's own FTS

> **2.3.0 design doc (2026-12-16)** — the companion of
> [FULLTEXT-SEARCH-LANDSCAPE.md](FULLTEXT-SEARCH-LANDSCAPE.md) (the survey;
> THIS = the design). The maintainer's inputs: the annotation
> `@XdStorageFullTextSearchField` marks the fields (String or the String
> collection); the search result = the array of (id, tags, the matched field);
> the ready-base = the blocking whole-base build procedure; the working state =
> every new record embeds into the FTS indexes automatically; and the open
> question — several indexes instead of one shared. The verdicts below = the
> decisions with the reasoning; the OPEN items = marked explicitly.

## 1. The goals and the non-goals

**The goals (v1):**
1. `@XdStorageFullTextSearchField` on the String fields and the
   String-collection fields (List<String>/Set<String> — each element indexed).
2. The ranked search (BM25) returning `List<FullTextHit>` —
   **(id, tags, field)** per hit; the record loads through the id-index on
   demand (the record-by-record philosophy — never the whole record in the
   answer).
3. The blocking whole-base build for the READY bases (`fts-build`).
4. The automatic embedding of every new/updated/deleted record through ANY
   write path (the app, the sidecar, the MCP) — the engine-level hook.
5. The RU+EN morphology (the Snowball), the size-independence at the
   10⁴–2·10⁵ window, the survival under the kills (our recovery family).

**The non-goals (v1 — the honest cuts):** the phrase queries, the
wildcards/prefix, the fuzzy/Levenshtein, the synonyms, the vectors, the
per-field weights, the snippet highlighting (v1.5 candidate — the offsets are
cheap), the cross-class search (v1 = one class per query, the consistent
shape with the existing indexed search).

## 2. The annotation and the model integration

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface XdStorageFullTextSearchField {
    boolean store() default true;   // v1.5: the highlight offsets need the stored flag
}
```

- The target = the declared field of the type String or
  List<String>/Set<String>. Anything else = the LOUD registration refusal
  (the class-declare time — not the write time).
- **The model integration**: the class registration (declare-on-first-save)
  records the FTS fields into MODEL.yaml:

```yaml
classes:
  - name: MemoryEntry
    fulltext:
      fields: [body, tags]
      generation: 1          # the build stamp (see §5)
      recordCount: 53192     # the records embedded at the last build/fold
```

The model = the agent-readable inventory (the house rule): the agents SEE
which fields are searchable. The annotation = the source of truth; MODEL.yaml
= the rendered inventory + the build state.

## 3. The result shape

```java
public final class XdStorageFullTextHit {
    private final String id;            // the record's id (the id-index load on demand)
    private final List<String> tags;    // the record's `tags` field, [] when absent
    private final String field;         // the field name where the hit occurred
    private final double score;         // the BM25 rank (the sort key)
}
```

- **The hit granularity = (record, field)**: a record matching in both `body`
  and `title` = TWO entries (the per-field attribution = the owner's shape;
  the dedupe by id = the caller's choice — the ids repeat adjacently).
- `tags` = read via the getter (`getTags()` → List<String>) from the loaded
  record — the record LOAD happens for the returned hits only (the top-K),
  never during the ranking.
- The order = the score desc; the top-K default = 50 (`limit` parameter).

## 4. THE CORE DECISION: several indexes, not one shared

**D-INDEX: per-CLASS indexes. Inside a class: per-FIELD postings.**

```
data/<Class>/fulltext/state.fts          # the class's FTS snapshot (see §6)
```

The postings structure per class (in-memory, the live map):

```
term → { field → (id → tf) }     + the per-field doc lengths, the doc count
```

**Why per-class (not one global):**
1. **The honest BM25**: the IDF = per class (the term «notes» in the notes
   base ≠ the term in the tasks base; the global IDF = the mixed-corpus lie).
2. **The isolation**: one class's rebuild/recovery/delete touches ONE index;
   the global index = the all-or-nothing (the blocking build per class = the
   bounded procedure).
3. **The consistent shape**: the existing search = class-scoped; the FTS v1 =
   the same query shape (`searchFullText(Class, query, tx, limit)`).
4. **The owner's instinct confirmed**: «несколько индексов, а не один общий» —
   the per-class = the several indexes.

**Why per-FIELD postings inside:** the hit's `field` attribution = FREE (the
postings carry the field identity — no the post-hoc record re-scan to find
which field matched). The per-field doc lengths = the honest BM25 (the body
vs the title = the different length profiles).

The cross-class search = v2 (the merge of the per-class runs by the
normalized score — the later note; the per-class BM25 = incomparable strictly,
the merge = the ranked-union).

## 5. The lifecycle

### 5.1 THE BLOCKING BUILD (the ready bases) — the owner's item 4

```
xdstorage fts-build <folder> [--class <Class>]
```

- The WRITE SEAT holder + **the full-base write lock**: the blocking procedure
  per the owner's explicit design («блокирующую всю базу»). No concurrent
  writes during the build — the simple honest lock.
- The scan (the honest class scan family) → the analyzer → the postings →
  the state file write (the atomic-write family: the temp + the rename) →
  the MODEL.yaml stamp (the generation + the record count).
- The duration = disclosed: the analyze ≈ 1–5 MB/s per thread (the Snowball),
  ~4 threads → the 10⁵ records ≈ 200 MB text ≈ **10–50 s** (the estimate —
  the measured at the implementation).
- The model mismatch at the open (the annotation changed, the generation
  older than the model) = the FTS = marked STALE → the searches refuse
  loudly naming `fts-build` (the degraded-loud family), or the auto-rebuild
  (see §6).

### 5.2 THE WORKING STATE — the automatic embedding (the owner's item 5)

**The hook lives in the ENGINE** (not the sidecar/MCP — the engine-level =
the automatic across ALL the write paths: the application, the sidecar, the
MCP, the import scripts):

```
save/update/delete(record) →
  if the class declares @XdStorageFullTextSearchField:
    the analyzer(record's FTS fields) → the postings delta
    (a) the in-memory live map = updated IMMEDIATELY (the searchable in the same tx)
    (b) the delta = the journal record (the durability, the replay applies)
```

- The update = the old terms' removal + the new terms' add (the diff).
- The delete = the tombstone delta (the postings removal at the replay).
- The cost disclosure: the analyze ≈ 1–2 ms per the ~2 KB note (the Snowball)
  on top of the ~3 ms commit → **~5–6 ms per write = 150–170 ops/s
  single-stream** (the estimate; the measured at the implementation — the
  SIDEWALL instrument re-used). The concurrent scaling = unchanged (the
  linear family).
- THE TAIL RISK (the loud): the FTS delta in the journal = the new op family —
  the OLD readers (the journal replay pre-FTS) must SKIP it gracefully (the
  unknown-op skip = the forward-compat rule, the same as the unknown fields).

### 5.3 THE RECOVERY MATRIX (the IDXTORN discipline applied)

| Event | Behavior |
|---|---|
| The clean open | the state file + the journal deltas replay = the live map |
| The state file torn | **THE REBUILD-FROM-DATA** (the blocking, the loud WARN) — the postings = DERIVED from the human-readable YAML; the torn file = replaced (the IDXTORN recovery pattern) |
| The journal deltas lost (the tail) | the state file = the older generation → the delta replay = the idempotent re-apply; the mismatch = the rebuild-from-data |
| The analyzer version changed | the generation/config hash mismatch → the STALE → `fts-build` (the loud refusal until then) |

**THE KEY PROPERTY** (the landscape doc's win, now the design commitment):
the postings = NEVER the source of truth. The YAML records = the truth; the
FTS = always reconstructable. The torn FTS = the rebuild, never the repair.

## 6. The state file format

`data/<Class>/fulltext/state.fts` — OUR OWN compact line format (NOT YAML —
the postings = too fat; NOT binary — the reviewability religion):

```
# xdstorage-fts v1 class=MemoryEntry generation=3 records=53192
# term<TAB>field<TAB>id:tf[,id:tf...]
the<TAB>body<TAB>101:3,102:1
заметк<TAB>body<TAB>101:2
заметк<TAB>tags<TAB>101:1
```

- The grepable/reviewable (the religion held at the line format level); the
  atomic-write family (the temp + the rename); the fold at the checkpoint
  (the existing checkpoint family — the journal deltas fold into the state
  file, the same lifecycle as the data journals).
- The size estimate: ~10⁵ records × the ~50 unique terms each ≈ the
  10⁶ posting lines ≈ **30–60 MB** (the estimate) — the fold cost =
  disclosed; the delta path = the journal (small).

## 7. The search API

```java
// the engine
List<XdStorageFullTextHit> hits = storage.searchFullText(
    MemoryEntry.class, "заметка про запуск", tx, 50);

// the mode flag (v1): AND (the default — all the terms required) | OR
// the shell
ft запуск checkpoint            # in the use-context
// the MCP / the sidecar
memory_search {class, text: "запрос", limit}   # the fulltext mode → the hits (id/tags/field)
```

- The query = the raw text → THE SAME analyzer (the tokenizer + the stemmer)
  → the terms → the postings intersect (AND) / union (OR) → the BM25 rank →
  the top-K → the record loads for the tags.
- The empty-result / the no-terms (the all-stopwords query) = the honest
  empty answer naming it.
- The freshness = our MVCC (the search tx = the snapshot; the hits = the
  consistent view).

## 8. The performance expectations (the estimates, marked)

| Metric | The estimate | The basis |
|---|---|---|
| The write overhead | +1–2 ms/record (the ~2 KB note) | the Snowball ≈ 1–5 MB/s single-thread |
| The write throughput after | ~150–170 ops/s single-stream | the 3 ms commit + the analyze |
| The search @10⁵ (AND of 2–3 terms) | < 10 ms | the in-memory postings intersect |
| The blocking build @10⁵ | 10–50 s | the multi-thread analyze + the write |
| The state file @10⁵ | 30–60 MB | the postings estimate |
| The cold open (the state + the deltas) | the sub-second | the map load |

ALL = the estimates → the measured at the implementation (the SIDEWALL
instrument family, the same-instrument discipline).

## 9. The open questions (the implementation round decides)

1. The state file fold cadence: at the checkpoint (the data journals fold)
   vs the size threshold. The checkpoint-coupled = the simplest (the same
   lifecycle).
2. The multi-thread analyze at the blocking build: the 4 workers (the
   partitioned id ranges) — the thread-safe analyzer instances per worker.
3. The stop-word lists: the minimal built-in RU+EN (the ~150 words each) vs
   the configurable file. V1 = the built-in minimal.
4. The OR-mode scoring: the same BM25 (the union, the sum-normalized).
5. The memory_search's batch text mode across the classes = v2.

## 10. The references

- [FULLTEXT-SEARCH-LANDSCAPE.md](FULLTEXT-SEARCH-LANDSCAPE.md) — the survey
  (the landscape verdict, the own-wheel precedents, the BM25 study, the
  Snowball artifact);
- 32 IDXTORN / the recovery matrix — the torn-index = rebuild-from-data pattern;
- 36 MCPWRITE — the journal self-recovery (the deltas carrier discipline);
- 24/43 — the size window and the write walls (the overhead budget context);
- AGENT-ACCESS-GUIDE — the surface the search mode lands in.
