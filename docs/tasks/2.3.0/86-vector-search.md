---
title: "[2.3.0][VECTOR] Semantic search v1 — @XdStorageVector, the blob-backed vectors, the exact cosine kNN, the MCP surface"
labels: [2.3.0-train, engine, feature, search, vector]
status: done (2026-12-22) — v1 landed (the pins 1/0, the benchmark 9ms/1k-64ms/10k, the MCP + sidecar + docs); the v2 (HNSW, the hybrid fusion) = the future increments
---

## The why

The FTS searches the WORDS (the roots, the BM25, the phrases) — the
meaning escapes it: «как лечить бессонницу» never finds «трудности с
засыпанием». The agent KBs need the find-by-meaning: the semantic search
over the notes/tasks/the esoterica corpus. THE PRINCIPLE: the engine
NEVER computes the embeddings — the model belongs to the application
(OpenAI, a local model, anything); the engine stores the ready vector,
indexes it and answers the kNN. No external dependencies, no native code,
no network — the XdStorage philosophy intact.

## The design (v1, the owner-approved)

- **The storage — the 82 synergy**: `@XdStorageVector(dimensions = N)` on
  a `byte[]` field. The registry sets the blob routing (the vector bytes
  ride the CONTENT-ADDRESSED side files — the record YAML carries the
  hash, stays greppable; a 1536-dim vector = 6 KB binary vs the ~25 KB
  base64 wall; the dedup free). Float32 little-endian, dim × 4 bytes.
- **The index**: `XdStorageVectorIndex` — the per-class machine object
  (the deterministic id `vector-index-<SimpleName>`): the lightweight
  registry `composite key → blob hash + dimensions`. v1 = BRUTE-FORCE
  cosine kNN: the query scans the class's vectors through the blob store
  (the exact nearest, zero approximation). THE HONEST SCALE: comfortable
  to ~20-50k vectors (the warm OS cache = the ms queries); beyond = the
  v2 round (HNSW or the inline cache) — NOT promised in v1.
- **The API**: `findNearest(Class<T>, float[] query, int k, tx)` on the
  storage facade → the hits (the record, the score 0..1, the key). THE
  DIMENSION GUARD: the query length ≠ the field's declared dimensions =
  the named refusal (not a silent scan).
- **The surface**: the MCP tool `memory_search_semantic` (the vector
  rides the JSON args — the agent's model provider supplies it), the
  sidecar twin `/vector?class=…` (the vector in the body POST).
- **The docs**: MODEL-GUIDE § the vectors (the annotation, the byte
  layout, the model-agnostic contract); the README row.

## THE LANDED (2026-12-22)

- [x] the pins `XdStorageVectorSearchPinTest` 1/0: the kNN order (the
      crafted 2-D vectors — the identical ~1.0 at the top, the orthogonal
      ~0 last, the cosine desc throughout), the dimension guard (the named
      refusal), the round-trip byte-exact, the dedup (5 vectors, 2
      identical → 4 blobs), the cold reopen, the no-vector class = the
      honest empty;
- [x] the benchmark: ~9 ms per query at 1k vectors, ~64 ms at 10k (256
      dims; the 1536-dim models ≈ 6×) — BENCHMARKS-HISTORY;
- [x] the MCP tool `memory_search_semantic` + the sidecar `/vector` route
      + the MODEL-GUIDE § 17.5 + the CHANGELOG;
- [ ] the full estate green (the gate runs at the commit).

## The explicitly OUT (the later rounds)

- HNSW/the approximate indexes (the million-scale);
- the hybrid fusion (the FTS + the vector RRF merge);
- the engine-side embedding computation (FOREVER out — the model = the
  application's concern).
