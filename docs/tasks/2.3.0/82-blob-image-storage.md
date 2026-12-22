---
title: "[2.3.0][BLOB] The blob and image storage — the content-addressed side files, the @XdStorageBlob routing, the streaming API"
labels: [2.3.0-train, engine, feature, storage, design]
status: done (2026-12-22) — the CORE + THE VERIFY + THE LAZY + THE DOCS + THE REAL-BASE PROOF LANDED; the threshold resolved-as-landed, the amortization measured-and-closed (the ×8 was the cold-JVM artifact, the warm delta ×2); the pins 8/0, the gates 2344/0/0 and the estate green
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

## The landed round 3 (2026-12-22, the lazy mode — the owner's choice B)

The design question went to the owner (the LoadByGetMethod rails hold the
stub IN the field; byte[] has no stub — the transparent wrapper-intercept
= the codegen work). **THE OWNER CHOSE B — the explicit materialize.**

- `lazy = true` → the load leaves the field null; the (class, id)-keyed
  weak-ish registry remembers (field → hash + store).
- `XdStorageProvider.materializeBlobs(instance)` fills the bytes (the
  count; REPEATABLE — any clone of the record fills itself; the cap 50k
  entries = the coarse clear + the WARN).
- THE TRAPS: the MVCC reads hand out SimpleWrapper clones (the inherited
  fields dead — the unwrap before the id read and the sets); the id may
  parse AFTER a blob field (the alphabetical YAML order) — the registration
  waits for the loop's end; the id reflection needs setAccessible (the
  id-field accessor builds separately from the scanner).
- THE PIN XdStorageBlobLazyPinTest 1/0: the lazy null + the eager filled
  on one record; the explicit fill byte-exact; the repeat re-fills.
- THE UPDATE CONTRACT (documented §17): update() of an unloaded lazy field
  drops its reference — materialise first.

## THE CLOSED (2026-12-22, commit 6f2a9df9 + the close-out)

- [x] THE REAL-BASE PROOF: the apocalipsis KB — the RWS-1910 deck (78), the
      Elder Futhark 24, the 86 combination pairs; 188 blobs / 33MB, the
      records +1MB (the hashes); the cold stop/restart byte-exact, verify()
      = OK 0 findings, the FTS finds from the cold open. The owner's
      «отлично получилось!» + the commit approved.
- [x] THE INLINE THRESHOLD — RESOLVED AS LANDED: the single shape (every
      blob through the side file) stays. The rationale: the real-base
      images are all far above any sensible threshold (the 400px thumbs =
      ~170KB), the single shape keeps every record greppable (the inline
      mode would return the base64 wall into the YAML for the small blobs),
      and one parse shape = one trap surface. Revisit only if a
      tiny-blob-heavy workload appears (the many <8KB icons).
- [x] THE SAVE AMORTIZATION — MEASURED AND CLOSED: the ×8 was the cold-JVM
      measurement artifact; the fair rerun shows the warm delta ×2 (16 vs 8
      ms/record at 200KB), the blob machinery itself = trivial (the hash
      0.16ms + the file write 0.26ms). The safe deferral (the queue until
      the commit) REJECTED: it trades the write-ahead guarantee for ~7ms
      and the crash in the window loses the blob permanently (the journal
      carries the hash, not the bytes). The eager write stays. The full
      breakdown in BENCHMARKS-HISTORY.
- [x] the streaming API putBlob/openBlob — DESCOPED by the owner's round-1
      decision (the explicit getter-based API only).

**82 CLOSED.** The paragraphs of the KB now carry images; the herbals vision
(the picture per herb) needs ZERO further engine work — the loader pattern
lives in ~/tarot-work/ (the scratch mains outside the repo).

## The user stories pulling this

- the KB notes with the screenshots (the friction audit's corpus is the
  notes — the images are the natural attachments);
- the task-manager attachments (the acceptance = «attach the evidence»);
- any record carrying a document scan / a photo — «the database lives in
  one folder you can back up with cp -r» must survive the blobs too.
