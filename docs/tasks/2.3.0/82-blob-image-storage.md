---
title: "[2.3.0][BLOB] The blob and image storage — the content-addressed side files, the @XdStorageBlob routing, the streaming API"
labels: [2.3.0-train, engine, feature, storage, design]
status: open (2026-12-21) — filed by the owner's directive («чтобы хранилка умела blob и картинки хранить»); the design round first, the scope = the owner's call
---

## The why

XdStorage records = the human-readable YAML — and that is the feature. But
the binary payloads (the images, the PDFs, the audio) have no first-class
path today: a `byte[]` field serializes into the record file (the base64
bloat ≈ ×1.37, the YAML noise, the whole blob materializes in the heap —
and «heap ≈ working set» is the engine's own boundary), and the record file
stops being comfortably greppable.

**The user stories pulling this:**

- the KB notes with the screenshots (the friction audit's corpus is the
  notes — the images are the natural attachments);
- the task-manager attachments (the acceptance = «attach the evidence»);
- any record carrying a document scan / a photo — «the database lives in
  one folder you can back up with cp -r» must survive the blobs too.

## The design sketch (the design round validates)

**The core decision — THE CONTENT-ADDRESSED SIDE FILES** (fits the
philosophy: the folder = cp -r, the records = readable, no native deps):

```
<folder>/
  data/...            # the records: readable YAML, the blob fields = the refs
  blobs/
    ab/cd123...ef     # the content files: blobs/<sha256 prefix>/<sha256>
```

- **A. The annotation routing**: `@XdStorageBlob` on a `byte[]` (or
  `InputStream`-typed accessor?) field → the engine stores the bytes as the
  side file, the field persists the REFERENCE (the hash + the size + the
  mime?). The small values stay inline (the threshold, ~64KB default) —
  the simple cases don't pay the indirection.
- **B. The explicit streaming API**: `storage.putBlob(InputStream) → BlobRef`,
  `storage.openBlob(BlobRef) → InputStream` — the multi-MB images never
  materialize in the heap (the boundary respected).
- **The integrity**: the content address = the hash; `verify()` walks the
  blobs dir vs the references (the missing/corrupt blob = the finding).
- **The 2PC**: the blob file lands BEFORE the record commit (the write-ahead
  shape, the same discipline as the journals); the aborted tx = the orphan
  blob → the verify sweep or the open-time GC (the unreferenced-blob sweep
  with the grace window).
- **The dedupe**: free via the content addressing (the same screenshot in
  ten notes = one file).
- **The compression**: NOT for the images (jpeg/png = already compressed);
  the optional flag for the other mime types — the later increment.
- **The anti-goals**: no chunked/block storage (the file-per-blob = the
  human-recoverable), no external blob server, no multi-GB objects (the
  100KB–100MB attachment class; beyond that = RocksDB territory per the
  README boundary).

## The milestones

1. the design note (the ref format, the threshold, the 2PC order, the GC);
2. the side-file store + `@XdStorageBlob` on `byte[]` + the pins (the
   round-trip, the dedupe, the integrity finding, the orphan sweep);
3. the streaming API + the big-image pin (the heap flat, no materialization);
4. the docs (MODEL-GUIDE § the blobs, the README boundary note) +
   BENCHMARKS (the blob save/load vs the base64-in-YAML, the dedupe ratio).

## The acceptance

- [ ] the design note → the owner's approval;
- [ ] the round-trip pin: the image in, the identical bytes out, the record
      file stays human-readable (the ref, not the base64 wall);
- [ ] the dedupe pin: the two records, the same bytes → one blob file;
- [ ] the integrity pin: the deleted blob file = the verify finding;
- [ ] the streaming pin: the 50MB write/read, the heap flat;
- [ ] the estate green + the docs.
