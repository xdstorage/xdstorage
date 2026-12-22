---
title: "[2.3.0][TW] The tech-writer pass — round 2: the winter waves' documentation debts"
labels: [2.3.0-train, tech-writer, docs]
status: done (2026-12-22) — the tech-writer pass executed per the skill (the sweep → the drift list of 12 → the fixes → DOCSLINT green); the fate table inside
---

## The thesis list — what to document and where

The winter waves (2026-12-20…22) shipped fast; the docs partially lag.
Everything below EXISTS in the repo (the CHANGELOG carries every entry) —
the writer's job = the reader-facing surfaces. The pointer per item names
where the material already lives.

### 1. The blobs (82) — mostly documented, three gaps

MATERIAL: MODEL-GUIDE § 17, the CHANGELOG entry, docs/tasks/2.3.0/82.

- [ ] **GUIDE.md** (the agent-facing guide): a short «carrying the images»
      paragraph — the KB paragraphs take `@XdStorageBlob byte[] image`; the
      agents never see the bytes (the cards carry the hash); the
      materializeBlobs contract + THE UPDATE TRAP (an update of an unloaded
      lazy field DROPS the reference — materialise first);
- [ ] **MCP_DOCUMENTATION.md**: the memory surfaces show the hash, not the
      bytes — name it explicitly (the agents' «why is image null» question);
- [ ] **DEPLOYMENT.md** § the backup note: `blobs/` rides `cp -r` — one
      sentence in the backup checklist.

### 2. The labels API (84, BREAKING) — the migration note

MATERIAL: the CHANGELOG's BREAKING header, the task file 84.

- [ ] **MCP_DOCUMENTATION.md**: memory_tags → memory_labels everywhere; a
      one-paragraph migration recipe for the external clients (the tool
      rename + the /tags → /labels route + the params);
- [ ] **AGENTS-GUIDE.md**: the same rename if the old name appears.

### 3. The sidecar reliability (85) — the operators' page

MATERIAL: the CHANGELOG entry, docs/tasks/2.3.0/85, BENCHMARKS-HISTORY
(the live 78k run table), scripts/sidecar-load.py.

- [ ] **DEPLOYMENT.md** § the sidecar: the admission control (the 503 +
      Retry-After, the `xdstorage.sidecar.queue-cap` property), THE
      IDEMPOTENCY KEY contract (the `Idempotency-Key` header: the retry
      after a timeout is twin-free; the replay = the Idempotent-Replay
      header; the store = per-process — the restart window documented);
- [ ] the load-test runbook: how to rerun scripts/sidecar-load.py (the
      seed → the sidecar → the script → the verify; THE OPERATIONS LESSON:
      the tools rebuild AFTER the engine install — the stale embedded
      classes burned two runs).

### 4. The semantic search (86) — mostly documented, one gap

MATERIAL: MODEL-GUIDE § 17.5, the CHANGELOG entry, docs/tasks/2.3.0/86.

- [ ] **MCP_DOCUMENTATION.md**: the memory_search_semantic tool (the
      vector argument = YOUR model's output; the dimension guard; the
      score semantics 1.0 = the identical direction);
- [ ] **GUIDE.md**: one paragraph — when the semantic vs the FTS (the
      meaning vs the words); the honest scale (9 ms/1k, 64 ms/10k, 256
      dims).

### 5. The FTS write path (74-L2) — the performance note

MATERIAL: the CHANGELOG entry, BENCHMARKS-HISTORY, the task file
74-l2-delta-segment.md.

- [ ] **BENCHMARKS.md** (the current-release doc): the write-cost section
      carries the delta regime (the flat ~9-16 ms/record; the fold every
      500 records = the amortized spike) — the historical numbers live in
      BENCHMARKS-HISTORY, the current doc should state the present;
- [ ] **GUIDE.md**/DEPLOYMENT: **fts-rebuild after the upgrade is NOT
      required** — the delta is additive (the operators' fear retired).

### 6. The releases/announcement

- [ ] **docs/announcements/**: the 2.3.0 draft gains the winter waves
      (the blobs, the labels BREAKING, the sidecar reliability, the vector
      search) — the CHANGELOG is the source of truth;
- [ ] **the README** task table: the 82/84/85/86 rows (the 84 row exists;
      check the rest).

## THE PASS EXECUTED (2026-12-22) — THE FATE TABLE

| # | The drift finding | The fate |
|---|---|---|
| D1 | MCP_DOCUMENTATION `/tags?min_count=` — the stale route name (84 renamed it) | FIXED → `/labels?class=C` |
| D2 | The MCP tools table lacks search_semantic/read_image + the include_images param | FIXED |
| D3 | The sidecar routes list lacks /vector, /labels, /document's images, the 85 contract | FIXED |
| D4 | GUIDE «NOT a vector store» — the stale boundary (86 landed) | FIXED |
| D5 | GUIDE: no images paragraph, no semantic-vs-FTS guidance | FIXED (DOCSLINT caught the 4 MB number + the honest budget — de-numbered/de-worded) |
| D6 | DEPLOYMENT: no sidecar reliability, no blobs-backup/sweep row, no LIMITATIONS pointer | FIXED |
| D7 | BENCHMARKS.md: no current-release numbers | FIXED (§ Current release numbers) |
| D8 | README: no winter-waves rows, no LIMITATIONS link | FIXED |
| D9 | docs/announcements/: no 2.3.0 draft | FIXED (2.3.0-ANNOUNCEMENT-NOTES.md) |
| D10 | AGENTS-GUIDE the tags/labels staleness | VERIFIED-AS-CURRENT (0 hits) |
| D11 | The fts-rebuild migration notes in the reader guides | VERIFIED-N/A (they live in the task files + the CHANGELOG) |
| D12 | MCP_DOCUMENTATION the memory_* list | FIXED (with D2) |

### The done-already (do NOT redo)

MODEL-GUIDE § 17 (the blobs), § 17.5 (the vectors), the CHANGELOG (every
wave), BENCHMARKS-HISTORY (the blob vs base64, the 74-L2 flatness, the
live 78k run, the vector latency), the task files 82/84/85/86/74-L2 (the
full detail + the traps).
