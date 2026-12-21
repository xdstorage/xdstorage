---
title: "[2.3.0][BLOB] The blob and image storage — the content-addressed side files, the @XdStorageBlob routing, the streaming API"
labels: [2.3.0-train, engine, feature, storage, design]
status: open (2026-12-22) — the ENGINE CORE LANDED (the annotation, the store, the save/load routing, the pins 6/0); the remaining = the streaming API + the verify sweep wiring + the docs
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

## The remaining

- [ ] the streaming API `putBlob/openBlob` + the big-image pin (the heap flat);
- [ ] the lazy mode (lazy() = the first-getter materialization) — the
      deferred second step per the owner's «eager first, lazy second»;
- [ ] the verify() wiring: walk the records, collect the referenced hashes
      (hashOf on the materialized byte[] fields), the sweep of the orphans,
      the missing/corrupt blob = the finding;
- [ ] the inline threshold (~64 KB, the small values stay in the YAML as
      the base64?) — the design revisit: the current landing routes EVERY
      blob through the side file (simpler, one shape);
- [ ] the docs (MODEL-GUIDE § the blobs, the README boundary note) +
      BENCHMARKS (the blob save/load vs the base64-in-YAML, the dedup ratio).

## The user stories pulling this

- the KB notes with the screenshots (the friction audit's corpus is the
  notes — the images are the natural attachments);
- the task-manager attachments (the acceptance = «attach the evidence»);
- any record carrying a document scan / a photo — «the database lives in
  one folder you can back up with cp -r» must survive the blobs too.
