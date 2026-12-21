---
title: "[2.3.0][BLOB] The blob and image storage — the content-addressed side files, the @XdStorageBlob routing, the streaming API"
labels: [2.3.0-train, engine, feature, storage, design]
status: open (2026-12-22) — the CORE + the VERIFY LAYER + THE DOCS LANDED (the pins 7/0, the gate 2343/0/0); the remaining = the lazy mode (the owner's call on the design) + the threshold revisit
---

## The why

XdStorage records = the human-readable YAML — and that is the feature. But
the binary payloads (the images, the PDFs, the audio) have no first-class
path today: a `byte[]` field serializes into the record file (the base64
bloat ≈ ×1.37, the YAML noise, the whole blob materializes in the heap —
and «heap ≈ working set» is the engine's own boundary), and the record file
stops being comfortably greppable.

## The landed core (2026-12-22)

- **The store** `blob/XdStorageBlobStore`: `blobs/<sha256[:2]>/<rest>`,
  the write = the dedup no-op, the read, `verify(hash)`, `sweep(referenced)`,
  `hashOf`, `forFolder(folder)`; the 10 MB cap (the honest boundary —
  the bigger files = the file system).
- **The annotation** `@XdStorageBlob(mimeType, lazy)` on the byte[] field;
  the registry sets the field-info blob flag.
- **The save routing** (`writeObjectData`): the blob field = the bytes go
  into the side file, the YAML carries the bare-hash scalar, `type: '[B'`.
- **The load routing** (`parseAndSetField`): the hash → the bytes, EAGER
  (the owner-approved first step); the blob-less readers (the raw probes,
  the storage-neutral tools) = the tolerant null-field fallback + the WARN
  (never the «unreadable base file» on the unresolvable `[B`).
- **The threading**: the blob store rides the read chain explicitly (the
  factory → YamlObjectsReader → BlockObjectsReader → the containers →
  readReference) — the storage-neutral data path stays folder-blind
  DELIBERATELY (the cards-never-bodies: the data records show the hash).
- **The journal replay** carries the blob store too: the replayed blob
  records materialize and the re-save re-writes the side file (the dedup
  no-op) — the replay self-heals a missing blob from the record bytes.
- **THE PINS** XdStorageBlobStorePinTest 3/0 + XdStorageBlobIntegrationPinTest
  3/0: the round-trip byte-exact, the dedup (one file), the integrity +
  the orphan sweep, the YAML-shape (the hash, no byte wall, < 2000 chars),
  the cold reopen restores the bytes, the 10 MB refusal.

## The traps caught on the way

- the token() double-quoting: the manual `"'" + hash + "'"` inside
  `token()` escaped into literal quotes in the decoded value — the blob
  path became `blobs/'6/389...` and the cold load answered «unreadable
  base file»; the bare-hex spelling is the fix, plus the defensive
  quote-strip in the reader.

## The landed round 2 (2026-12-22, the verify layer + the docs + the numbers)

- **verify()** audits the blob layer: the naming (the sha256 fan-out), the
  integrity (the content hashes to its name), BLOB MISSING (a record points
  to nothing = CORRUPT), BLOB ORPHAN (the sweep warning). The reference
  scan = text-level over the data YAMLs (the fixed writer shape: the
  '[B' type then the value) — no byte materialization.
- **sweepBlobs(folder)** = the provider entry: the referenced scan + the
  store's sweep → the deleted count. Run after the deletes are checkpointed.
- **MODEL-GUIDE § 17** the blobs; **BENCHMARKS-HISTORY** the first numbers:
  50×200KB — the save ×8 slower (the file creates + the hash, the honest
  trade), the folder −25%, the dedup ×29.
- THE GATE 2343/0/0 (after the concurrent-build corruption triage — the
  NoClassDefFound scatter was the probe-vs-gate race, not the change).

## The remaining

- [ ] the lazy mode (lazy() = the first-getter materialization) — the
      deferred second step. THE DESIGN HOLE FOUND: the LoadByGetMethod
      rails hold the STUB in the field (the entity reference), byte[] has
      no stub — the WRAPPER itself must carry the hash + intercept the
      getter = the code-generator work (the fingerprint + the pre-gen
      regeneration). A session-scale piece; the alternative contract = the
      explicit materialize call (simple, honest, different from the owner's
      «перезложим на обертку» design) — the owner's call pending;
- [ ] the streaming API putBlob/openBlob — DESCOPED by the owner's round-1
      decision (the explicit getter-based API only);
- [ ] the inline threshold (~64 KB) — the design revisit: the landed single
      shape (every blob side-filed) is simpler and keeps the records
      greppable; the owner's round-1 sketch had the ≤64KB inline mode;
- [ ] the blob save amortization (the bulk-import path — ×8 per-record cost).

## The user stories pulling this

- the KB notes with the screenshots (the friction audit's corpus is the
  notes — the images are the natural attachments);
- the task-manager attachments (the acceptance = «attach the evidence»);
- any record carrying a document scan / a photo — «the database lives in
  one folder you can back up with cp -r» must survive the blobs too.
