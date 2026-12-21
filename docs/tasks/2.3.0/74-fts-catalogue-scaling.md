---
title: "[2.3.0][FTSCALE] The FTS catalogue write amplification — one note = one full-catalogue re-write; the ladder: the batch amortization, the indexed-prefix policy, the delta segment"
labels: [2.3.0-train, engine, fts, performance, real-user]
status: done (2026-12-21) — L0 batch amortization + L1 maxChars prefix both landed and deployed; L2 delta segment = SPLIT to 74-l2-delta-segment.md (the design round, separate file)
---

## The source (the real-user report, 2026-12-21)

An external user moved their ZCode memory (219 notes, 2.0M chars, Russian) into
the KB model on Windows 11 / JDK 17, the MCP bridge read-only, 14 tools. The
search quality = the product's vindication: **34 real conversational queries to
the invisible-tail notes — the right note first in 30, in the top-5 in 33.**
The start 0.2 s, the first search ~1.5 s (the catalogue load), then 0.01–0.8 s,
the session ~380 MB.

**The wall (their numbers, the mechanism verified in the code):**

- the root catalogue = ONE document; every FTS write re-persists it whole
  (`insert()` stages the catalogue resource into the caller's tx; the commit
  writes the whole image);
- at 75 notes / 1.2M chars: the catalogue 43 MB, YAML 915K lines;
- the writes slowed linearly: 0.84 s/note at the start → 1.4 s by the 50th →
  2.3 s by the 75th (the commit chain writing a growing 43 MB resource);
- the JVM reached 1.5 GB on an 8 GB box with 1 GB free;
- the reader loads the whole catalogue at the first search;
- **their workaround**: the notes >1500 chars index only the beginning + the
  index line (15% of the text) → the 219-note build 126 s, the catalogue 23 MB,
  the session 380 MB. The price: the mid-body words don't match.

## The mechanism (verified in the code, 2026-12-21)

`XdStorageFullTextSearchManager.insert()` mutates the in-memory catalogue and
persists it through `storage.update(catalogue)` — the no-tx form REFUSES
outside a transaction, so the persist JOINS the caller's tx as a staged write
(`enterStagedWrite`); the commit writes the record + the WHOLE catalogue
resource. The v2.1 design comment says it plainly: «ONE catalogue persist per
record». The linear write tax = the catalogue size × the notes.

## The ladder

- **L0 — the batch amortization (free, the usage advice + the pin):** the
  staged overlay keeps the LAST image per resource per tx — the N FTS saves in
  ONE tx = ONE catalogue write at the commit. The batched import turns 219 ×
  (0.6–2.3 s) into a handful of catalogue writes. **Verify with a pin** (the
  same-resource re-stage = one committed write; the journal/size evidence).
  The user's writer = per-note txs — the batch advice alone may let them
  UN-truncate the notes.
- **L1 — the indexed-prefix policy (the product feature):** the user
  hand-rolled the 1500-char truncation; make it native: the per-field
  `@XdStorageFullTextSearchField(maxChars=N)` and/or the global default, the
  truncated fields marked honestly in `fts-status` (the status already names
  the fields). The search hit carries the truncation marker when the match
  landed beyond the indexed prefix (the honest miss warning).
- **L2 — the delta segment (the design round, THE REAL FIX):** the catalogue
  = the base + the delta segment; the note write lands in the SMALL delta
  (KBs, not the 43 MB); the search unions base ∪ delta (the union machinery
  = the 67 contract, exists); the delta folds into the base at the size
  threshold — the engine's own journal/fold pattern applied to the index.
  This kills the per-note write tax AND shrinks the reader's cold load when
  combined with the lazy base shard loading. THE CONSTRAINT from the history:
  the shards/segments = PLAIN documents (the v2 per-node AutoSave = the
  measured lazy/cascade/FK minefield — the v2.1 javadoc names it).
- **L3 — the docs (from the same report):** the Windows/one-jar launch line —
  `java -cp xdstorage-tools-2.3.0.jar io.github.xdstorage.tools.XdToolsCli mcp
  <folder>` (the scripts' `:` separator = the Windows trap; the task-manager
  classes NOT needed for the KB model); the real-user numbers → BENCHMARKS
  (the first external measurement of the whole stack).

## The acceptance

- [x] the L0 pin `XdStorageFullTextBatchAmortizationPinTest` 1/0: the 40-saves
      batch beats the 40 txs (the conservative /3 bound; the probe measured
      8.4×); the one-write batch indexes EVERY document (the completeness);
      the rolled-back batch leaves the index at the pre-batch count;
- [x] the L1 feature + the pin `XdStorageFullTextMaxCharsPinTest` 2/0: the
      within-prefix words match, the beyond-prefix words stay unindexed (the
      unlimited control finds them); the hit carries indexedPartial=true for
      the truncated doc (never for the unlimited); the status names the
      truncated field + the limit; the update/delete honor the symmetric
      limit;
- [x] the FTS family 58/0/0; the estate: the maxChars flows through
      `XdStorageObjectFieldInfo` (the setter, no constructor ripple); the
      tools render `indexedPartial` on the hits and `maxChars` on the status;
- [x] the L3 docs sweep: MODEL-GUIDE §9.1 (the maxChars + the batch
      amortization), DEPLOYMENT §5 (the FTS-каталог и батчи + the maxChars
      advice), the MCP_DOCUMENTATION memory_search contract landed with 73;
- [x] the Windows one-jar launch line in MCP_DOCUMENTATION «How to run» (the
      scripts = the bash `:` separator trap; the real-user shape recorded);
- [ ] the L2 design note → the measured round (the owner's call on the scope).
