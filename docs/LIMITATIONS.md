# LIMITATIONS — the honest constraints page

Every constraint below = a RULE + WHY + WHAT TO DO. This page is safe to
feed to an AI agent verbatim: each rule is mechanical, no judgement calls.

---

## 1. The images / the blobs

**R1.1 — The save cap: 10 MB per blob.**
Why: the heap ≈ the working set is the engine's boundary; the bigger
payloads = the file system's territory.
Do: store the big files outside the base; keep the PATH in a String field.

**R1.2 — The reads answer METADATA by default, never the bytes uninvited.**
A paragraph with an image answers `hasImage: true`, `imageMime`,
`imageHash`, `imageBytes` — the pixels stay behind.
Do: the pixels = `include_images=data` on memory_read /document (ALL
paragraphs inline) or `memory_read_image {paragraph_id}` (ONE image).

**R1.3 — memory_read_image refuses over 4 MB.**
Why: the data-URL = the base64 inflation ×1.37; a 10 MB blob = a 14 MB
JSON answer — the caller's context dies.
Do: over 4 MB → read via the blob file (the hash rides the record) or
re-scale the source image.

**R1.4 — The data-URL costs context.**
A 148 KB jpeg = a ~198 KB data-URL. Ten images ≈ 2 MB of JSON.
Do: fetch ONE image at a time (memory_read_image), the window args
(paragraph_from/limit) keep the rest of the document cheap.

**R1.5 — THE UPDATE TRAP (the biggest hidden one).**
An `update()` of a record whose lazy blob field was never materialised
DROPS that field's reference — the null replaces the hash, the image
detaches from the record.
Do: materialise first (`XdStorageProvider.materializeBlobs(instance)`)
or re-set the bytes before every update.

**R1.6 — The orphan sweep is MANUAL.**
The rollbacks leave the unreferenced blob files behind (by design — the
write-ahead guarantee beats the tidiness).
Do: `XdStorageProvider.sweepBlobs(folder)` after the deletes are
committed and checkpointed. `verify(folder)` names the orphans first.

**R1.7 — The folder = cp -r safe.**
The records carry the hashes, the bytes live in `blobs/<2hex>/<rest>`.
Do: back up the whole folder; never edit `blobs/` by hand (verify()
answers BLOB CORRUPT/MISSING).

---

## 2. The semantic search (vectors)

**R2.1 — The engine NEVER computes the embeddings.**
The vector comes from YOUR model (OpenAI, a local model, anything).
Do: compute the query's embedding with the same model that embedded the
records; pass the float array.

**R2.2 — THE DIMENSION GUARD.**
The query length ≠ the field's declared `dimensions` = the named refusal.
Do: match the model's output size to the field declaration once.

**R2.3 — The exact scan scale.**
~9 ms per query at 1k vectors, ~64 ms at 10k (256 dims); the 1536-dim
models ≈ ×6. Beyond ~50k vectors = slow by design (no approximation in
v1; HNSW = the future increment, not promised).
Do: fine for the KB corpora; the million-scale = wait for v2 or filter
by labels/FTS first.

**R2.4 — No vector saved = no answer.**
A record saved without the embedding answers nothing in the semantic
search (the honest absent).
Do: embed on save (your pipeline), or re-save with the vector later.

---

## 3. The sidecar

**R3.1 — The saturation answers 503 + Retry-After: 2.**
The queue cap = 100 (`xdstorage.sidecar.queue-cap`); at 4/5 the server
refuses instead of queueing silently. `/health` never backs off.
Do: the clients honour Retry-After; send the `Idempotency-Key` header on
`POST /write` — the retry after a timeout/503 is then twin-free (the same
key = the same stored answer; the replay carries Idempotent-Replay: true).

**R3.2 — The idempotency window is per-process.**
The key store = in-memory: the restart clears it; the TTL = 15 min; the
cap = 10k keys.
Do: the long-running retry campaigns survive within one process life;
across the restarts the client owns the dedup.

**R3.3 — tools/list without the handshake answers 0.**
The transport quirk: the full initialize first, then the tools/list in
the same session.

---

## 4. The two-bases MCP

**R4.1 — The same tool names on both bases.**
kb (:9901) and apocalipsis (:9903) both expose `memory_*` — one server
shape over different folders.
Do: the separate agent instances per base (the cleanest), the harness
namespacing, or ask for the kb_/apo_ prefix increment.

**R4.2 — The data surfaces show the hash, not the bytes.**
The cards-never-bodies contract: storage_read/describe/inspect answer the
hash reference for any blob field.
Do: the bytes = memory_read_image / include_images=data only.

---

## 5. The general

**R5.M1 — a SNAPSHOT multi-record read can see a mixed state (F1) — FIXED (landed
2026-12-24, unpushed; docs/tasks/2.4.0/01).**
The fix: the version chain on the commit-serial grid + the storage-level
snapshot-version registry; a snapshot reader resolves the newest version with
commitSerial ≤ its serial on every layer. The full estate gate 2356/0.
Do: the semantics are strict — inserts born after the snapshot are invisible by
design (docs/SNAPSHOT-CONTRACT.md).

**R5.M2 — a parent can enumerate a child another commit already deleted (F4) — FIXED
(landed 2026-12-24, unpushed; docs/tasks/2.4.0/02).**
The fix, two layers: the resolver chain gates (delete/insert/update route a real
SNAPSHOT reader through the version chain — the legacy timestart-gate disease of the
delete branch is gone) + the engine-side snapshot prune (every AutoSave collection
element is verified against the reader's snapshot through the storage's full load
route and removed when invisible; the trust boundary — classes without a declared
storage policy — is never routed nor pruned). The churn cell green across sequential
runs; the full estate gate 2356/0.
Do: same as R5.M1 — the strict semantics approved (docs/SNAPSHOT-CONTRACT.md).
NOTE (2026-12-26, the honest residual): the FK churn stress on the CI runner
observed the mixed state 2/5006 reads under 1323 replace commits — the rare
timing race survived the fix (the slower runners widen the window). The
watch = on; the re-runs = the acceptance for the write-path waves
(docs/tasks/2.4.0/13).



**R5.1 — The records are human-readable; the blobs are not.**
The YAML = the hashes by design (the greppable folder).
Do: the humans read the records; the bytes = through the API (R1.2).

**R5.2 — The write seat is exclusive.**
One sidecar --write per base holds the OS lock; the second opener
refuses.
Do: the readers without --write coexist; the writes = through the
seat-holder (or its /write route).

---

## 6. The throughput & the concurrency (measured 2026-12-27, refreshed 2027-01-01; docs/PERFORMANCE.md)

**R6.1 — The single-writer seat ceiling depends on the write shape (measured
2027-01-01, the concurrent-writer ladder 16/32/64).**
The serial writes = the correctness choice (no silent corruption, the honest
conflicts). The measured ladder: the full semantic agent-write (docWrite =
the paragraphs + the SHA-256 content hash + the FTS embed) = **~60 ops/s**;
the same path with `ftsEnabled(false)` = **~125 ops/s (×2.2)** — the embed is
two-thirds of the write cost AND the tail generator (the p95/p50 = 1.6 with
FTS vs 1.15 without). The shape = the same law at every level: the throughput
FLAT across 16→64 concurrent writers (the serialization queue), the latency
LINEAR in the writer count (the p50 ≈ N × the service time), **zero errors and
zero losses to 64 writers**. The earlier ~82 ops/s reference = the simpler
op mix (the scalar /write), not comparable to the semantic path. The reads
stay free (the p50 = 1.4 ms). Do: ≤8–10 writers/base = comfortable; the
heavier swarms = the per-base fan-out (the app-level sharding); the
write-heavy bases without the search needs = the FTS off. The variants =
docs/tasks/2.4.0/13.

**R6.2 — THE CLAIM/UPDATE TOCTOU = RESOLVED by the CAS-guard (landed 2026-12-27).**
The read-check-then-write race that let two agents both claim «unclaimed»
is closed: the write op carries the optional `guard: {field: expectedValue}`
— the check-and-apply = ONE transaction; the collection fields match by
CONTAINS (the claim-tag pattern), the scalars by equals; the second claim
with the stale guard = the honest refusal naming the current value (never
the silent double claim). The proofs = the in-JVM pin
(XdAgentAccessCasGuardPinTest, both the scalar and the list shapes) + the
live sidecar /write cycle (A claims ok, B = the refusal). The honest
remainder: the generic rev/etag conditional update = still the engine
feature request (the guard = the field-value CAS, not the version clock).
Do: claim-shaped flows = use the guard; nothing else needed today.

**R6.3 — The FTS index = the eventual-consistency surface.**
The replaced/deleted terms leave the index until the fold; the answers are
guarded by the stale-stem post-verification (the W1 fix: the hit whose
document no longer contains any matched stem = dropped), so the ANSWERS are
honest — but a freshly updated record may surface its OLD terms' hits until
the fold. The write-path hygiene fix = the resource-level before-image (the
task 12 follow-up).
Do: prefer the append-only record discipline; the search answers = trust
(the post-verify) but expect the eventual index trim.

**R6.6 — The read-your-writes contract: the overview surfaces serve the folded view.**
The deep surfaces (memory_read, storage_fulltext_search) and the record scan
see every committed write immediately; the OVERVIEW surfaces (memory_labels,
memory_recent, the label path) serve the folded index and may miss the
freshest writes until the next fold — the write-followed-by-overview-check
pattern hits the lag in the multi-process shapes (the incident 28.12: the
write through the seat, the update through the MCP mount opened earlier).
The mitigations, landed: the overview empty answers carry the folded-lag hint
naming the deep read; memory_update resolves the slug through the record scan
when the folded index misses (the deep-scan fallback, the provenance logged);
in the MCP bridge mode the write verbs relay to the seat (the always-fresh
side). Do: check the fresh writes through the deep surfaces; treat the
overview zero as "empty or lagging" (the answer says which way to look).

**R6.5 — The knowledge base = a RAG corpus: a poisoned source poisons every answer.**
The trust gate checks the FORM (the declared classes), the seat checks the RIGHT
to write, nothing checks the TRUTH. The known contamination vectors, oldest to
newest: the mountweazels (the fake encyclopedia entries as the copyright traps),
the trap streets (the maps), the canary documents (the leak tracing), and the
AI-era wave — the invisible prompt injections embedded in the ebooks targeting
the LLM scrapers, the AI-slop corpora collapsing the models trained on them,
and the deliberate RAG-corpus poisoning (a handful of crafted records steers
every retrieval answer). Do: the loader's discipline = the honest attribution
(the author/publisher/year on every record, no invented quotes), the two-source
rule for the engine facts (the book claim must match our code/tests before it
becomes the guidance), the source field = non-negotiable, and the canary
records (the knowingly-false entries, the list kept OUT of the base) to detect
the wholesale copying. The engine cannot fact-check; the loader and the human own the truth.

**R6.4 — The FK-journal ghost pairs = SELF-HEALING (fixed 2026-12-27).**
The armed pair whose parent moved on = dissolved at the commit gate (the FK
resource index = the truth; the false-positive veto of the task-board soak =
fixed). The regression guard = the re-enabled soak test.
Do: nothing — the veto only fires for the LIVE pairs now.
