---
title: "[2.3.0][KBFRICTION] The KB usability friction audit — the nav chain, the doc density, the fragmented search (filed by QWEN id=1009, developed from the title)"
labels: [2.3.0-train, tools, agents, kb, usability]
status: done (2026-12-21) — THE FULL PROPOSAL WORKED: F2 (the cross-class union), F1b (the char window — the live 287K blob readable), F1a (the write-side split), F4 (the board + the auto-summaries), F3 (the live trace, the evidence-based decisions). The trace-REJECTED items (the graph verb, the naming decoder) = documented as NOT needed, not pending; the tag-taxonomy hygiene = the corpus observation
---

## The source

QWEN's TaskEntry 1009 `kb-friction-audit` (the STATUS CARD — the KB
convention: the task = the metadata, the body = the linked document) + THE
LINKED DOCUMENT id=1001 `kb-usability-friction-audit` (458 chars, the
discovery pass; «real toolchain design next»; related: 2008, 2001). THE KB
MODEL LESSON (the owner): the tasks = the status cards, the bodies = the
linked documents — the future task filings pair task-add with the linked doc.

QWEN's six findings, RECONCILED against the wave 75-79 (the audit ran BEFORE
the wave landed):

| QWEN's finding | The state after 75-79 |
|---|---|
| the fragmented search (memory_search vs FTS vs query) | the layering = taught (the orientation-2); THE CROSS-CLASS HOLE REMAINS = F2 below |
| the doc density («FOREIGN_KEYS.md 24KB dense log») | **the density marker = LANDED** (the 78 bodyChars on the cards + the reads); the REAL depth = F1 below (the one-paragraph corpus makes the 78 paging miss) |
| the nav chain (3–5 calls per doc) | the hints + the cards = LANDED (73/78); the residual = F3 (the live trace decides) |
| the opaque naming («74-fts vs task-2.3.0-29») | OPEN — the KB slugs vs the docs/tasks/ file names = two schemes; the naming decoder candidate below |
| no task overview | OPEN — memory_tasks filters but no ONE-call board view (the counts + the statuses) |
| no backlink graph | OPEN — memory_links answers one slug per call; no graph view |

QWEN's suggestions mapped: the single NL search endpoint ≈ F2 (+ the
layering); the density marker = DONE (78); the task overview + the naming
decoder + the backlink visibility + the auto-summaries = the new candidates
(the F4 batch below — the design first, the owner's call).

The three frictions from MY development (the title's wording) + QWEN's six =
the merged ladder below.

## F1 — THE DOC DENSITY (the sharpest, the new finding)

**The just-landed paragraph paging (78) does not actually fragment the
practical notes.** The evidence chain:

- `docUpdate`'s append JOINS the last paragraph (the QWEN review-report
  contract, deliberately) and `docWrite` puts the body = paragraphs[0] — so
  every note written through the tools = **ONE giant paragraph**. The live
  proof: kb-playbook = 4 839 chars in ONE paragraph; the user's longest note
  = **346K chars in one paragraph** (their report-2).
- `paragraph_from`/`paragraph_limit` (78) page by the PARAGRAPH — a
  one-paragraph note pages as… one whole. The paging = the right mechanism
  aimed at the wrong granularity for the real corpus.

**The ladder:**
- **F1a — the write-side split** (the honest structural fix): `docWrite`/
  `docUpdate` chunk the long bodies into the ~2–4K-char paragraphs (the
  sentence/blank-line boundary preferred; the honest `split` marker on the
  created paragraphs). The NEW notes page naturally. The migration = none
  (the existing notes stay; F1b covers them).
- **F1b — the read-side char window** (the legacy blobs): memory_read gains
  `char_offset`/`char_limit` over the CONCATENATED paragraph bodies (or the
  per-paragraph offset addressing) — the legacy one-paragraph notes become
  readable in the windows. The card's `bodyChars` (78) = the budget signal
  that tells the agent a window is needed.
- The scope note: F1b alone = the quick unblock; F1a = the corpus hygiene.
  Both = small tools rounds.

## F2 — THE FRAGMENTED SEARCH (the cross-class hole)

The agent-facing search = three surfaces with the documented layering (the
orientation, the playbook): memory_search (the tags + the word-AND over the
scalars), storage_fulltext_search (the BODIES, **per-class**), storage_query
(the indexed seeks). The layering is taught; the REAL fragmentation:

- **storage_fulltext_search requires the class** — «find anything about X»
  = one call PER FTS class (DocumentEntry, TaskEntry, …). The real user's
  flow hit this implicitly (their queries targeted DocumentEntry; the task
  corpus = the separate call).
- **The engine already supports the unscoped search**: the manager's
  `search(text, limit)` walks ALL roots; the class filter = the layered
  `find(cl, …)` ON TOP. The cross-class union = the CHEAP exposure: the
  tools' fts gains `class=all` (or the class omitted = the union over the
  FTS-declared classes from the model), the hit cards already carry the
  class (73's composite identity) — the agent sees WHERE the match lives
  and narrows from there.
- The pin: the cross-class query returns the hits from the two classes, the
  cards carry the class, the per-class narrowing unchanged.

## F3 — THE NAV CHAIN (mostly healed; verify with a trace)

Post-73/78/orientation-2 the chain = taught and hint-driven: memory_tags →
memory_search/fts (the cards carry the id/slug/bodyChars + the zero-hints
name the next step) → memory_read (the paging + the sizes) → memory_links
(the backlinks). The remaining frictions:

- **The task ↔ document jump** = only through the links (memory_links) — a
  task's related documents = undiscoverable unless someone linked them. The
  candidate: the search-by-token across the classes (F2!) partially solves
  it (the same slug token finds both).
- The verification = the live agent trace (the new-agent session over the
  real question) — the same shape as the UX-probe round; the frictions that
  survive the trace = the next filing. NOT to build ahead of the trace.

## F4 — THE QWEN-ONLY BATCH (the new candidates, the design round first)

- **THE NAMING DECODER**: the KB slugs vs the docs/tasks/ file names = two
  schemes («74-ftscale»-style vs «74-fts-catalogue-scaling.md») — the agent
  cross-referencing the base and the repo guesses. The candidate: either the
  slug convention aligned going forward + the memory verb
  `task_by_file_name`, or the overview carries both names.
- **THE TASK OVERVIEW**: one call = the board (the counts by status, the
  OPEN list with the titles) — memory_tasks answers the rows; the overview
  adds the shape. The candidate: memory_tasks gains the summary shape
  (cheap).
- **THE BACKLINK VISIBILITY**: memory_links = one slug per call; the graph
  view = the design question (the per-slug is probably enough for the
  agents; the graph = the human wish — the trace decides).
- **THE AUTO-SUMMARIES**: the description field = underused (the notes
  carry the long bodies, the short descriptions) — docWrite could REQUIRE
  or auto-derive the first-sentence description. The trace decides.

## The ladder (the proposed order, the owner's call)

1. **F2 — the cross-class fts** (the cheap engine+tools exposure, the pin) —
   also QWEN's «single NL search endpoint» first step;
2. **F1b — the char window** (the legacy blobs unblock);
3. **F1a — the write-side split** (the corpus hygiene);
4. **F3 — the live agent trace** over the real question → the next frictions
   filed from the evidence, not the speculation; THE TRACE ALSO DECIDES the
   F4 batch (the overview, the naming, the backlinks) — the evidence before
   the building.

## The acceptance

- [x] **F3 THE LIVE TRACE (2026-12-21, the walkthrough over ~/xdstore-kb)**:
      the tags → the union fts → the read → the backlinks → the tasks, the
      timings 14–502 ms. THE FINDINGS: (a) THE REAL BLOB —
      `xdstore-2026-11-21-docs-wave` = **286 967 chars in ONE paragraph**
      (the F1 diagnosis confirmed on the live corpus); (b) the union fts =
      2 classes in one call ✓; (c) the backlinks by_to = one call, 25 ms ✓
      enough — **no graph verb needed**; (d) the naming decoder = NOT needed
      by the trace (the new-entry slugs = the file names; the convention
      going forward); (e) the task overview + the auto-summaries = BUILT
      (F4 this round); (f) the tag taxonomy = noisy prefixes
      («status:active», «doc») — the observation for the corpus hygiene,
      not a verb. THE F4 DECISIONS = EVIDENCE-BASED, the trace protocol =
      repeatable after every wave;
- [x] **F1b THE CHAR WINDOW**: memory_read `char_offset`/`char_limit` over
      the CONCATENATED paragraph bodies (the flat text — the only way to
      slice the one-paragraph 287K blob); charTotal/charOffset/
      charDelivered + the honest charsTruncated naming the next offset;
      bodyChars = the CONCAT-INCLUSIVE size (the window's universe — the
      sizes agree); ONE WINDOW AT A TIME (the mixed args refuse); the MCP
      args + the sidecar params wired. THE PIN: KbOpsFullTest
      charWindowSplitAndSummary (the window opens at the offset, the tail
      clamps, the mixed refuse);
- [x] **F1a THE WRITE-SIDE SPLIT**: docWrite chunks the bodies over ~3000
      chars at the sentence boundaries (the cut back to the last ./!/?/\n
      in the reasonable range; the hard slice for the pathological text);
      the 6.5K body → the 3 paragraphs ≤3100 each. THE PIN: the same test;
- [x] **F4 THE OVERVIEW + THE AUTO-SUMMARIES**: every memory_tasks answer
      carries the `board` histogram (OPEN/WIP/DONE over the indexed
      queries); docWrite auto-derives the description = the first sentence
      (≤160 chars + the ellipsis) when absent — the explicit always wins.
      THE PIN: the same test;
- [x] the density marker = ALREADY LANDED (the 78 bodyChars) — QWEN's
      «density marker» suggestion closed by the wave that landed the same
      day;
- [x] F2: `class=all`/the omitted class = the cross-class union — the FTS
      classes from the model rows (the fulltext marker), the per-class proven
      path, the merge re-ranked by the SAME contract (the count, the
      exact-over-fuzzy, the BM25), the cap at the limit; every card names its
      `class` (the single-class answers = the same shape); the MCP schema =
      the class optional; the sidecar /fts q-only. THE PIN: the surfaces
      (the union over DocumentEntry+TaskEntry, the per-hit class, the
      narrowing unchanged) — the tools 98/0/0;
- [ ] the tools gate + the estate green.
