---
title: "[2.4.0][TOOLS] KB search surfaces — the searchText mirror honesty on the raw writes, /search pointing at /fts"
labels: [2.4.0-train, tools, quality, agent-ux]
status: PLANNED (2026-12-26) — discovered live while loading «Java Swing» into the senior-java base (the record id 24); the pre-work verification section MUST complete before any code
---

## The discovery (the live evidence, the senior-java base)

The load session of 2026-12-26 surfaced two search-surface defects and one false
lead. The facts, all verified against the running sidecar (:18100) and the tools
source:

- **`/fts` is healthy**: the ranked full-text (the stems, the BM25-ish scores, the
  sentence previews) over `document-index` finds the deep terms of a freshly
  loaded record (`flyweight` hits with a preview), and the Cyrillic works (the
  Russian stemmer — «пользовательские» hits the catalog rows). The model is
  correctly annotated: `document-index` on the slug, the title, the labels, the
  searchText; `syncSearchText()` builds the mirror from the description + the
  paragraph bodies (the documented contract: the paragraphs are searched through
  the owner's searchText, never separately).
- **`/search` misleads**: the word-level AND over the EXPORTED field copies —
  the deep-description terms (`flyweight`, `GridBagLayout`, `undo`) return 0
  hits while `/fts` ranks them. Its own code comment points to `/fts`
  (XdMemoryOps.search, the 73 SEARCHFIX block). The 0-hits hint mentions
  memory_labels but not `/fts`. An agent probing the first door walks away
  believing the content is absent (the live session spent an hour on exactly
  that false trail).
- **The searchText mirror goes stale on the raw writes**: record id 24's
  `searchText` = EMPTY after the description was restored via the raw
  `POST /write {op:update, fields:{description}}` — `syncSearchText()` runs on
  the service-layer paths only (docWrite, doc-update); the generic write
  sequence bypasses it. The mirror javadoc itself claims «вызывается сервисным
  слоем (и любым прямым save)» — the second half of that claim is not true on
  the raw `/write` path.

## The pre-work verification (BEFORE any code — each item closes with the evidence)

- [x] **V1 — the ghost-terms hygiene — VERDICT: the retraction WORKS (2026-12-26,
      the live run).** The probe: docWrite `fts-ghost-probe` with the nonce
      `zzzghoststem742` (the body → paragraphs[0], the engine id 28) — `/fts`
      found the nonce (1 hit = indexed). The delete required the FK order
      (the doc-delete alone = the veto; after the parent delete the paragraph
      cascaded — the then-orphan delete NPEs, already gone). After the chain:
      `/fts?q=zzzghoststem742` = **0 hits**, the substring search = 0 — the
      index dropped the deleted content's stems. The improvement item 3
      (the ghost-term hygiene) is closed for free: the delete path retracts
      honestly.
- [ ] **V2 — the mirror staleness scope.** Which write paths bypass
      `syncSearchText()`: enumerate them (`/write` op:update/op:save/op:create,
      the MCP write tools, the import paths) and, for each, one probe record
      whose mirror is checked before/after. The fix's shape depends on the
      count: one hook point vs a contract note.
- [ ] **V3 — does the FTS actually read the mirror?** id 24's mirror is empty
      YET `/fts` finds its deep terms — so either the FTS folds the fields live
      at the query time, or the index was fed by the doc-update write and holds
      its own copy. Read the FTS maintainer/query path and name which one it
      is. If the FTS is live-fold: the mirror is a legacy duplicate and the
      honest fix may be to DEPRECATE the mirror instead of patching its sync.
- [ ] **V4 — the /search semantics census.** Who calls `/search` with `text=`
      today (the MCP tools list, the shells, the skills, the guides) — the
      delegation change or the hint change must not break a real consumer.
- [ ] **V5 — the export cap.** Confirm (or refute) that the exported field
      copies under `/search` are capped (the deep terms' misses suggest so);
      name the cap and the code point. If the export is NOT capped, the /search
      miss has a different root — find it before designing the fix.

## The design (chooses after V3/V5)

- **The mirror honesty**: the preferred shape = the write sequences call the
  model's mirror sync after any field application (one hook, the contract's
  «любой прямой save» becomes true); the alternative (if V3 says the FTS is
  live-fold) = deprecate the mirror for the search purposes and keep it as the
  materialized pointer only, with the javadoc telling the truth.
- **The /search honesty**: the preferred shape = `text=` delegates to `/fts`
  (one brain for the content search; the tags path stays the indexed fast path);
  the minimal shape = the 0-hits hint names `/fts` explicitly. Either way the
  KB guide (XdKbGuide421Rewrite) gets the two-surfaces paragraph.

## The acceptance

- [ ] Every V-item carries its verdict and the evidence in this file.
- [ ] After the fix: a raw-written record's mirror matches
      `syncSearchText()`'s definition (or the mirror is honestly deprecated).
- [ ] A deep-term probe through the agents' first-door search returns the
      record (the /search → /fts path) or the answer names /fts.
- [ ] The senior-java and apocalipsis bases both verified on the fixed build
      (the load-a-record → the deep-term search round trip).
- [ ] The knowledge-curator skill updated: the two-surfaces paragraph
      (the load protocol must say «search via /fts», not «search via /search»).

## The honest boundaries

- The mirror staleness never corrupted the FTS results in the observed cases —
  the harm so far = the misleading /search surface and the broken mirror
  CONTRACT, not the lost content. This task = the honesty work, not a data
  rescue.
- The KB bases' search is agent-facing; the human GUI reads through the
  /document routes and is out of scope here.
