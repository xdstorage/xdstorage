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

**R5.M1 — a SNAPSHOT multi-record read can see a mixed state (F1, in flight).**
One previous version per record; two foreign commits since the reader's begin serve
the middle version — a state that never existed.
Why it stands: the fix (the version chain on the commit-serial grid + the class-level
snapshot-version registry) is validated and IN FLIGHT — the 2.4.0 head tasks
(docs/tasks/2.4.0/01; the approved contract = docs/SNAPSHOT-CONTRACT.md).
Do: agents must not build conclusions on cross-record reads during the churn windows;
the six contract pins are red-before (XdStorageSnapshotContractPinTest + the F1 cell
+ the churn cell + the F4 probe).

**R5.M2 — a parent can enumerate a child another commit already deleted (F4, in
flight).**
The routing (the id_index/hash map) is infrastructure = always READ COMMITTED; the
structural delete blocks the snapshot-aware record layer; the delete scar dies with
the fragment's cache (re-anchor/checkpoint).
Why it stands: the same wave (docs/tasks/2.4.0/02; the deterministic repro pin =
XdStorageF4DeterministicProbeTest, @Disabled, red by design). Round 4 (2026-12-24)
landed the resolver chain gates for delete/insert/update (the single reading rule on
every branch; the legacy timestart-gate disease of the delete branch is gone); the
publication-watermark experiment was REVERTED (a JVM-wide static too fragile — one
leaked serial stalls every reader) and the remaining leak lives in the pack/wrapper
path — the task file has the exact trace and the next step.
Do: same as R5.M1 — the strict semantics approved (docs/SNAPSHOT-CONTRACT.md).



**R5.1 — The records are human-readable; the blobs are not.**
The YAML = the hashes by design (the greppable folder).
Do: the humans read the records; the bytes = through the API (R1.2).

**R5.2 — The write seat is exclusive.**
One sidecar --write per base holds the OS lock; the second opener
refuses.
Do: the readers without --write coexist; the writes = through the
seat-holder (or its /write route).
