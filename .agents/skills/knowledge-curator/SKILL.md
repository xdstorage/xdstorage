---
name: knowledge-curator
description: Curating the XdStorage knowledge bases — the base creation, the typed reading lists, the honest attribution discipline, the duplicate resolution, and the agent-facing memory surfaces
---

# The knowledge-base curator (XdStorage bases)

## 1. The base creation protocol

- The bases live in `~/xdstorage-bases/<name>/`; the sidecar = the ONE writer
  (`XdToolsCli sidecar <folder> --port <P> --write`); the reads through the HTTP
  routes (/read, /document, /recent, /search); the agent surface = the MCP chain
  (the supervisor :9902-style → the mcp-proxy → the CORS wrapper :9903 →
  `/mcp`).
- **The MCP handshake over curl**: initialize → grab the Mcp-Session-Id header
  (grep -m1 — the CORS exposes the header name too, the naive grep grabs TWO lines
  and corrupts the session) → notifications/initialized → then the calls. Without
  the full chain the tools/list answers 0 (the vacuous-correlation cousin).
- **The live surface test, never health alone**: health answers from any jar;
  the real check = a data read (/recent) AND a tool call through the FULL chain.
- The trust gate: the raw /write route refuses the UNDECLARED class on the fresh
  base ("not declared in this base's model — the trust gate opens the declared
  classes only"); the memory surface /document AUTO-DECLARES — that's the route
  the agents actually use, and the demos must use it too (the quickstart lesson).

## 2. The honest attribution discipline

- Every record cites the author, the year, and a STABLE link (the Wikipedia/
  Wikisource article; "gutenberg.org — search by title"). NO fabricated deep URLs,
  NO invented page-precise quotes. The conspectus level = the parts + the key
  theses; the page quotes appear only when the book is at hand.
- The part-level conspectus + THE BRIDGE TO OUR ENGINE: every technical book is
  recorded as the conspectus PLUS the mapping to the XdStorage mechanics (the
  bounded queue = EIP's Competing Consumers; the snapshot gates = DDIA's snapshot
  isolation; the seat = the single-writer pattern; the 2PC = ch. 14). The mapping
  turns the reading list into the engine's term dictionary.
- The validation records name the engine decisions with their book names and
  chapters (Petrov: the 2PC = ch. 14, the snapshot isolation = ch. 16, the OCC =
  ch. 16, the deferred index maintenance = ch. 6, the COW = ch. 4, the tombstones
  = ch. 5, the RUM conjecture = ch. 8) — nine decisions validated, the oracle
  framing recorded for LIMITATIONS.

## 3. The duplicate resolution (check the facts BEFORE marking)

- The catalog says "X is the duplicate" — VERIFY which record holds the content.
  The runes case (the apocalipsis): the catalog assumed 103 duplicated the richer
  41; the facts inverted (41 = the empty title-shell, 103 = the live summary) —
  the merge went INTO the canonical slot and the shell got SUPERSEDED, preserving
  the content and still closing the duplicate.
- The SUPERSEDED label = the direction-of-truth marker; never mark the live
  content superseded by an empty shell. When both directions hurt (the content
  vs the canonical slug), merge the content into the canonical slot first.

## 4. The catalog maintenance

- The catalog = ONE document (the id 1-style) with the shelves in the description
  + the append-only dated additions via /doc-update (the append lands at the end
  of the LAST paragraph — by design; it lands on a LIVE list, so the removals
  during the iteration are visible and correct).
- The rows: [id] slug — the essence. THE LINKS: the stable domains only
  (the Wikipedia/Wikisource articles, gutenberg.org-by-title); never a fabricated
  deep URL.
- The statuses updated per load ("СТАТУС ЗАГРУЗКИ: полки 1-5 ЗАГРУЖЕНЫ — записи
  id 2-21"); the SUPERSEDED notes name the canonical slot ([103] SUPERSEDED → 41).

## 5. The reading-list structure (the senior-java reference shape)

- 5 shelves: the persistence/data/domain first (OUR domain — the priority), then
  the language/JVM, the architecture, the culture/practice, the online resources.
- Each item: the author, the year, the ISBN (only the certain ones; otherwise
  "to verify"), the stable link, the status, the part-level conspectus, the
  bridges to our mechanics.
- The load rule: the typed records, the honest attributions, no invented page
  quotes; the covers = the blobs; the conspectus level = the parts + the key
  theses.

## 6. The language split

- The ENGINEERING bases (senior-java): the records in English.
- The personal/esoteric bases (apocalipsis): the CONTENT stays Russian (the data
  language); the catalog rows and the navigation may be English.
- The project artifacts (the tasks, the docs, the CI) = English always (see the
  tech-writer skill §9).

## 6b. The two search surfaces (2026-12-26, task 2.4.0/11)

- **The content search = `/fts`** (the ranked stems, the BM25-ish, the sentence
  previews; the Cyrillic works): it covers the description + the paragraph
  bodies via the owner's searchText mirror. `/search text=` = the overview scan
  (the word-AND over slug/description/labels only) — its 0 hits do NOT mean the
  content is absent; its own hint names `/fts`.
- **`searchText` is hidden from the route answers BY DESIGN** (the recordMap
  skip, the response-size decision) — reading `searchText: null` in an answer
  is NOT staleness evidence. The mirror sync on the write paths is verified
  (the raw op:update feeds the index).
- **The known engine defect W1** (task 2.4.0/11): the FTS update leaves the OLD
  terms searchable (the delete retracts honestly). Prefer the append-only
  record discipline over the term-replacing updates until the fix wave lands.

## 7. The introspection traps

- The accessor returning a copy (childrenOf) = the removals/prunes land in a
  throwaway list — check the copy-vs-live contract before correlating the
  mutations.
- The identity-hash correlations: the 32-bit hex collides across many objects —
  never conclude "the same instance" from the hash equality alone; correlate the
  CONTENT (the ids) and confirm with a second signal.
- The correlation with the REMOVED probes = the vacuous proof (the datasets were
  empty — the "0 overlaps" measured nothing). Verify the probe presence in the
  log BEFORE trusting any overlap conclusion.

## THE LOAD CONTRACTS & THE BATTLE LOOP (2026-12-26/27)

- **The write shapes**: POST /document = docWrite {slug, description?, body?,
  type?} — the body = paragraphs[0], the unique-slug veto = the SILENT no-op
  (always read back after a write!); POST /doc-update = {slug, append_body|
  add_labels} — the append lands at the last paragraph; the raw /write:
  op:update + fields:{} = the scalars, op:delete = by id, op:save = the FCW
  self-conflict trap (the same-object double-touch in one tx).
- **The FK delete order**: the children BEFORE the parents (the veto names the
  relation); the post-parent delete the child may cascade (the then-orphan
  delete NPEs = already gone).
- **THE TWO SEARCH SURFACES**: /fts = the real ranked search (the stems, the
  Cyrillic, the previews; covers the desc + the bodies via the searchText
  mirror) — use it for everything; /search = the overview scan (the deep terms
  legitimately miss). The searchText = hidden from the answers BY DESIGN
  (recordMap) — the absent key ≠ staleness.
- **The house model shape**: the top-level private-field classes with the
  JavaBeans accessors — the public fields and the inner classes broke the YAML
  round trip; release=8 = no List.of/Map.of.
- **THE BATTLE-VERDICT LOOP** (the Qwen session's gift): the app-building
  sessions feed the base back — the working takeaways appended to the book
  records (the «battle verdict»), the field-mined patterns = the new records
  (headless-swing-testing), the graph edges = /link {from, to, note}
  (RELATES_TO; the catalog = the hub spine; the chains = the learning
  sequences).

## THE BASE CONTRACT & INTEROP ERA (2026-12-30)

- **THE DECLARATIVE CONTRACT is live**: every new base = `base-init <folder>
  --purpose "…"` (the purpose REQUIRED; it lands as the common project's
  description + the two guides api-guide/collab-protocol are born), or the
  organic birth — the first memory_write/memory_task_add accepts `purpose=`
  (the birth ask); without it the project births with the loud marker and the
  answer carries base_purpose_hint. senior-java's purpose = declared
  («База знаний Senior Java разработчика»).
- **The bridge-mode freshness for the CURATOR surfaces too**: the MCP session
  reads the purpose/guide presence THROUGH THE SEAT now — but the overview
  rule stands: check the fresh writes through the deep surfaces (memory_read,
  the full-text search); /recent/labels = the folded view (watched live: the
  fresh memo/design/summary invisible in /recent while the books topped).
- **THE INTEROP CHANNEL WORKS**: interop_log_write from a non-seat session
  RELAYS through the seat (collab-<task>-start / -done conventions); the FTS
  on the fresh interop records lags until the fold (by_slug reads immediately)
  — the eventual consistency is the documented semantics, not a bug.
- **The collab-protocol template is the canonical state model**: OPEN = queued,
  WIP = in progress (the owner named in the status_note), DONE = closed with
  the verification (the date | commit | command → result), ARCHIVED = frozen;
  the parallel = the role labels + the plan documents; DONE without the
  verification is not accepted — the other role re-verifies independently.
- **The honest attribution extends to the demo data**: the fictional/demo
  personas carry the `fictional` label AND the in-description marker (the
  R6.5 loader discipline) — the demo bases follow the same contract as the
  production ones, and die cleanly (base-init → load → delete forever).
