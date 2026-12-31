# COMMON HUMAN/AGENT READABLE MEMORY MCP

## Positioning

- Transactional and human/agent readable format of stored data
- One storage folder = one knowledge base: the notes, the task graph and the
  document sections live in the same ACID-protected, human-readable folder
- Many agents (any vendor, any runtime), one writer: every agent reads through
  its own lock-free instance, every write is relayed to the single seat-holder —
  the single-writer contract enforced by topology, not by trust
- The Model Context Protocol is the access layer: the agents mount the base by
  a config entry (stdio) or a URL (SSE / Streamable HTTP); no Java, no driver,
  no transformation layer at the caller's side

## Advantages

- **The records are the interface.** Every record is a human-readable YAML
  fragment; the base can be audited, diffed, committed and reviewed without any
  tool. What the agent wrote is exactly what the human reads.
- **ACID for agent knowledge.** Multi-resource two-phase commit, snapshot
  reads, first-committer-wins at commit time: a concurrent write conflict fails
  loudly and rolls back — the base never returns a half-written note.
- **The failures.** Every refusal names the problem and the way out
  (the missing entity class names the class; the guard names the expected
  identity fields; the trust gate names the declared set). No silent corruption.
- **Durability by default.** Journals + EOF sentinels + checkpoints: a crash
  mid-write loses nothing committed; the torn files refuse loudly instead of
  serving partial data.
- **The orientation-first tool family.** `memory_labels` shows the territory,
  `memory_search` narrows it, `memory_read` delivers the whole note — with the
  recommendation hints embedded in every empty/miss answer, so the agent is
  never stuck without the next step.
- **Small answers by design.** The scans run server-side with limits and
  caps; a single-record read costs one indexed seek. The agent context is
  never flooded with a full-class dump.
- **Multi-agent coherence without a lock war.** The append-only authorship
  convention (each agent owns its notes; disagreements are written beside, not
  over) plus the seat topology = four roles writing one base for two days of
  heavy use with zero lost records.
- **The recovery is possible with the hands.** The structure is small enough
  to understand: the recipes exist for the torn journals, the counter rewinds
  and the region poisoning — and the base keeps working (the other regions,
  the reads) while a region is down.

## Remarks

- Testing and development phase; the surfaces and the contracts described
  here are the 2.3.0 train state
- The engine internals (the MVCC depth, the first-leaf conflict family) are
  filed and tracked separately — see the task index

## Instruments

The MCP server exposes the read family always and the write family behind
`--write`:

| Tool | Arguments | Answer |
|---|---|---|
| `memory_labels` | `min_count` | the tag → count map, the orientation view |
| `memory_search` | `labels`, `text`, `fields`, `limit` | the capped hits; the tags = the ANY-of indexed path; the text = the WORD-LEVEL AND over the chosen fields (the default slug/description/labels — the answer names the `mode`) |
| `memory_read` | `slug` or `id`, `paragraph_from?`, `paragraph_limit?`, `include_images?` | the note (the direct id read = no scan) with `bodyChars` (the whole-document size); the paging args deliver the paragraph WINDOW with `paragraphsTotal`/`paragraphsDelivered` + the `paragraphsTruncated` marker naming the next window; the omitted args = the whole document. IMAGES: a paragraph with an illustration answers `hasImage`/`imageMime`/`imageHash`/`imageBytes` by default (the bytes never ride uninvited); `include_images=data` inlines the data-URLs |
| `memory_recent` | `n` | the newest notes first |
| `memory_read_image` | `paragraph_id` | 88 IMAGES: the one paragraph's illustration as the data-URL (`data:mime;base64,…` — feed a vision-capable consumer); the cap = LIMITATIONS.md R1.3, the refusal names the size |
| `memory_search_semantic` | `vector` (YOUR model's float array), `class?`, `k?` | 86 VECTOR: the exact cosine kNN — the hits ranked by the similarity desc (1.0 = the identical direction); THE DIMENSION GUARD refuses the wrong-length queries by name; the engine never computes the embeddings |
| `memory_tasks` | `status`, `train`, `hydrate?` (2.4.0) | the task graph rows (no args = OPEN); `hydrate=body` inlines the capped paragraph bodies (the truncation marker naming the full size) + the acceptances `{criteria, done}` into the records — the task-centric workflows stop paying the id dance; without it = the cheap shells |
| `memory_links` | `slug`, `dir: from\|to` | the forward links / the backlinks |
| `memory_by_id_range` | `class`, `from_id`, `to_id` | the id window |
| `storage_api_map` | — | **THE ONE-CALL ORIENTATION (2.4.0, the FIRST tool in the list)**: every class with its live record count, the search indexes (name → fields, unique), the fulltext indexes WITH the index names (`document-index`, `task-index`, `agent_work_memory`), the maxChars limits, the enums, the full tool catalog by the families, and the how-to (the search paths, the write discipline, the traps). ALSO woven into the `initialize` handshake (`instructions`) — the agent starts with zero discovery calls; this tool = the live machine-readable version |
| `storage_describe` / `storage_inspect` / `storage_health` | — | the model / the counts / the open state |
| `storage_query` | `class`, `index`, `op`, `value` | the indexed seek (EQUALS / IN) |
| `storage_fulltext_search` *(47 FTS)* | `class?` (the omitted/`all` = **the cross-class union** over every FTS-declared class — each card names its `class`, narrow from there; 80 KBFRICTION), `query`, `limit?`, `mode?` (`or`\|`and`), `index?` | the ranked full-text over the class's `@XdStorageFullTextSearchField` fields (the root catalogue «пословесно», the RU/EN stemming — the inflections share the stem, the OR ranking: the more distinct words matched = the higher); `index` = the FTS-index scope (the annotation's `index` attribute) — a hit stays only when the document matches in a field of that index, omitted = all the indexes; **an unknown `index` name refuses loudly with `valid_index_names` (2.4.0 — never the silent zero)**; the hits = **the knowledge cards**: `{id, title, words:{form:count}, tags, sentences[≤5]}` — the compact format: the body never rides the answer, the deep read = `memory_read`/`storage_query` by the id; a zero-hit answer carries the routing hint. THE BODY SEARCH: the searchable
text lives WHERE THE FTS FIELDS ARE — `DocumentEntry.searchText` mirrors the
note bodies (the paragraph classes carry no FTS fields of their own: a search
over them answers zero and carries the mirror hint; `storage_fts_status`
tells before the search). The `DocumentEntry`-scoped search covers the bodies
AND the scalars; a hit with `indexedPartial: true` = the document indexed only
to its `maxChars` prefix — the mid-body words may be missing |
| `storage_fts_status` *(47 FTS)* | `class` | `{state: BUILT\|MISSING\|DISABLED, fields, documentCount, maxChars?}` — **DISABLED** (2.4.0) = the full-text machinery is switched off on this deployment (`ftsEnabled=false` / `--no-fts`): the queries refuse with the disable named, the writes skip the embeds — check before the search; MISSING + empty fields = the class carries no FTS annotations; `maxChars` = the indexed-prefix limits (the field → N, 74 FTSCALE) |
| `memory_write` *(behind `--write`)* *(60-KBMCP)* | `slug`, `description?`, `body?`, `labels` (csv), `author?`, `type?`, `title?`, `purpose?` | creates the KB document in the `common` project: the body = paragraphs[0], the FTS embeds automatically, `created`/`updated` set (78); the duplicate slug = the loud unique veto; the first write creates the common project — **THE BIRTH ASK** (2.4.0, the base declarative contract): `purpose` = what this base exists for, lands as the project's description; without it the project births with the loud not-declared marker and the answer carries `base_purpose_hint` (the declaration accepted at any later write); the answer echoes `base_purpose` |
| `memory_update` *(behind `--write`)* *(60-KBMCP)* | `slug`, `append_body?`, `add_labels?` (csv) | the semantic update of YOUR OWN document: the append lands at the end of the last paragraph (the review-report style), the labels add — no whole-body rewrite |
| `memory_link_add` *(behind `--write`)* *(60-KBMCP)* | `from`, `to`, `to_kind?` (TASK\|DOC\|TEST\|COMMIT), `kind?` (BLOCKS\|RELATES_TO\|SUPERSEDES\|IMPLEMENTS), `note?` | saves ONE graph edge; the defaults DOC + RELATES_TO; the backlinks = `memory_links {slug, dir:"to"}` |
| `memory_acceptance` *(behind `--write`)* *(60-KBMCP)* | `op` (`add`\|`toggle`), `slug`, `criteria?` / `index?`, `done?` | the task's acceptance checklist as data — the add appends the criterion, the toggle flips one; the answer echoes the whole checklist |
| `memory_update` *(behind `--write`)* | `slug`, `append_body`, `status` | *(the legacy shape — superseded by the 60-KBMCP memory_update above)* |
| `storage_write` *(behind `--write`)* | `op`, `class`, `id`, `fields`, `guard?` | the gated save/update/delete; **the CAS guard** (2.4.0/13): `guard: {field: expectedValue}` — the update applies ONLY if every guarded field still holds the expected value (the check-and-apply = ONE transaction; the collection fields match by CONTAINS — the claim-tag pattern, the scalars by equals); the stale guard = the refusal `{ok:false, guard-mismatch, expected, current, hint}` — the claim race = impossible |
| `memory_write_batch` *(behind `--write`)* *(2.4.0/13)* | `class?` (the default = the KB documents; any declared class through the trust gate), `records` (the array) | the BATCH doc write = ONE engine transaction: N records in one call (the bulk seeding, the journal patterns — the round-trips killed); **all-or-nothing**: a flat/empty record refuses the WHOLE batch loudly and nothing persists; the shape = the scalar fields per record (the slug or the title = the identity; the bodies/paragraphs = `memory_write`, the batch carries the scalars); the answer = `{ok, saved, ids, tookMs}` |
| `interop_log_write` *(behind `--write`)* | `author`, `slug`, `message` | THE INTEROP LOG: the append-only coordination log between agents — the claims, the handoffs, the decisions (`AgentInterOpLogEntry`); the message = FTS-searchable via `agent_work_memory`; the reads = `storage_query class=AgentInterOpLogEntry index=by_slug op=EQUALS value=<slug>` / `storage_fulltext_search index=agent_work_memory` |
| `interop_memory_write` *(behind `--write`)* | `author`, `slug`, `nodes` | THE INTEROP MEMORY: the shared working memory between agents — the graph nodes, the current state, the claims (`AgentInterOpMemoryEntry`); the same FTS surface as the log — both classes answer one `agent_work_memory` search, the hits name their `class` |
| `memory_task_add` *(behind `--write`)* | `slug`, `train?` (the default 2.3.0), `title?`, `status?` (OPEN\|WIP\|DONE\|ARCHIVED), `labels?` (csv), `author?`, `body?`, `statusNote?`, `purpose?` (2.4.0 the birth ask — lands as the project's description) | adds a task to the KB; the body = paragraphs[0]; the auto-id lands in the KB era (≥2000) |
| `memory_task_update` *(behind `--write`)* | `slug`, `append_body?` (the end of the last paragraph), `title?`, `status?`, `status_note?`, `labels?` (csv, replaces) | the semantic update of an EXISTING task; nothing given = the loud refusal; the acceptances stay anchored |
| `storage_inspect` | — | the survey: the per-class counts and the index entries (the orientation before the queries) |
| `storage_list` | `class` | ALL the records of a SMALL reference class (ProjectEntry, SkillEntry — the units of records), the shallow maps, no pagination; the cap 500 = truncated+hint for the big classes (those go through `storage_query`/`storage_fulltext_search`) |
| `storage_health` | — | the open state: the folder, the version, the write mode (the mount sanity probe) |

### The no-surprise contracts (the server names them in `initialize` too)

The behaviors below used to surprise the agents mid-task; now the server sends
them at the connection time (the `initialize.instructions` field) and the
hints carry them inside the answers.

- **The cycle**: `memory_labels` → `memory_search`/`storage_fulltext_search` →
  `memory_read`. The base carries its own playbook —
  `memory_read {slug:"kb-playbook"}` first on an unfamiliar base.
- **The text search splits by layer**: `memory_search` text = the word-level
  AND over slug/description/labels ONLY; the bodies =
  `storage_fulltext_search` — and the fts class is OPTIONAL: the omitted
  class searches ALL FTS-declared classes in one call (the cards name their
  class), `class=<name>` narrows.
- **The FTS answer = the compact card** (id/title/words/sentences — the body
  never rides it); the deep read = `memory_read` by the id.
- **The searchable text lives where the FTS fields are**: a class without FTS
  fields answers zero and names the mirror hint (the paragraph bodies
  live in `DocumentEntry.searchText`) — check `storage_fts_status` before the
  search instead of guessing classes.
- **`indexedPartial: true`** on a hit = the document's field is indexed only
  to its `maxChars` prefix — the mid-body words may be missing; load the
  document for the full text.
- **`bodyChars` on every card/read** = the document's size in chars — budget
  the context BEFORE reading; the long notes page by the paragraphs
  (`paragraph_from`/`paragraph_limit`, the `paragraphsTruncated` marker
  marker names the next window).
- **The stems are inflection-aware, NOT typo-tolerant**: «восстановления»
  finds «восстановление» (the same root); a typo matches only within its
  Damerau tier (the short words = exact only).
- **A zero with a hint = the answer** — follow the hint (it names the next step:
  the tags map, the mirror class, the status probe), never retry the same
  query.
- **The writes** (behind `--write`): one operation = one transaction; the
  refusals are loud and name the cause («concurrent modification» = re-read
  the record, then update — not save); the created ids jump into the KB-era
  ≥2000 range deliberately.
- **Ask small**: one `memory_read` per question, never the full export.

- The `fields` value is accepted as an object **or as a JSON string** — the
  server parses both (the client-shape tolerance, see the experiments below).
- The `fields` wrapper is required and identity-checked per class: the notes
  carry `slug` (or `title`), the links carry the `fromSlug`/`toSlug` pair.
- The HTTP twin endpoints (the same ops over the sidecar):
  `/search`, `/read?id=`, `/range`, `/recent`, `/labels?class=C`,
  `/query?class=C&index=I&op=O&value=V`, `/vector` (86: the semantic
  search — the POST `{"class":…, "vector":[…], "k":…}`), `/document`
  (the deep read; `include_images=data` for the inline illustrations),
  and the gated `POST /write` (85: the `Idempotency-Key` header makes a
  retry after a timeout twin-free; the saturation answers 503 +
  `Retry-After`; see LIMITATIONS.md § 3).
- The example workflow (everything through MCP):
  1. `memory_labels` → the tag map;
  2. `memory_search {labels: "mvcc"}` → the hit list;
  3. `memory_read {slug: "…"}` → the whole note;
  4. `memory_links {slug: "…", dir: "to"}` → who references it.
- Requirements: the seat-holder process runs with `--write` near the base
  folder; the agent-side clients need only the MCP config entry.

## How to run

- The sidecar (the seat-holder, the HTTP surface):

      xdstorage sidecar <base-folder> --port <PORT> --write

- The MCP over stdio (the desktop clients):

      xdmcp.sh memory <base-folder> --write

  (`xdmcp.sh` assembles the classpath and defaults the write relay to the
  seat-holder — no environment setup; a different seat-holder = set
  `MCP_WRITE_URL`.)
- **The one-jar launch (the scripts are bash-only — the `:` classpath
  separator breaks Windows)**: the tools jar needs no script and no extra
  classpath entries for the KB model —

      java -cp xdstorage-tools-2.3.0.jar io.github.xdstorage.tools.XdToolsCli mcp <base-folder>

  The verified real-user shape (2026-12-21: Windows 11, JDK 17, a 219-note KB
  — the start 0.2 s, the first search ~1.5 s, the session ~380 MB). Drop
  `--write` for the read-only server (the 13 read tools; the writes = a
  separate seat-holder sidecar). The launch line needs no
  `-Dfile.encoding=UTF-8`: the protocol output is UTF-8 by contract,
  whatever the platform default charset is (task 75).
- The MCP over SSE / Streamable HTTP (the browser clients): the bridge

      xdstorage mcp <base-folder> --write

  wrapped by the CORS proxy, the client URL = `<BRIDGE-HOST>/sse`
  (or the more robust `<BRIDGE-HOST>/mcp`).
- The supervised mode: `scripts/mcp_bridge_supervisor.sh` respawns the bridge
  in 2s after any crash; `scripts/stack_watchdog.sh` guards all four services
  (the sidecar, the bridge, the CORS wrapper, the web chat) on a 60s loop and
  restores only what fell. Both log to the files, both are idempotent.
- The two example scripts wrap the whole lifecycle:
  `scripts/run_all.sh <base-folder>` starts EVERYTHING (the sidecar, the
  supervised bridge, the CORS wrapper, the web chat, and the recovery
  watchdog), idempotent; `scripts/stop_all.sh` stops it all in the contract
  order (the watchdog first, the seat-holder LAST with the graceful
  checkpoint).
- All paths above are parameters: the base folder, the port, the bind address.
- The shutdown: stop the clients first, then the seat-holder (the graceful
  stop checkpoints the journals — a clean stop loses nothing even without the
  fsync-grade durability).

## Local experiments

Two AI agents worked the same base for two days of heavy use: the coding
agent (the architect role, the weak-timing box) and the reviewer/integrator
agent. The experiments, the numbers and the stories:

- **The orientation test.** The agent answered the questions about a note
  written hours earlier ~90% correctly through the indexed search only.
- **The usage profile.** One working session: 67 tool calls, 44 knowledge
  reads vs 23 project-file reads — the base became the primary source 2:1,
  with the cross-source verification (the same fact read from the base AND
  the file) emerging as the habit without being asked.
- **The 100-write failure and the cure.** The client sent the write fields as
  a JSON string 100/100 times (91 attempts of one slug); the server's
  shape-mismatch handling answered but unrecoverably, and the agent
  concluded «the tool is broken». The post-mortem: the tolerant fields
  coercion (both shapes accepted), the agent-facing recommendation note — and
  the recovery proof: the lost note's payload was reconstructed from the
  session transcript (91 attempts = 91 copies of the payload).
- **The freshness lesson.** A long-lived read-only instance serves the
  snapshot as of its open: the agent wrote through the seat relay and did not
  see its own note on the read-back. The cure = the fresh-reads relay (the
  knowledge reads go to the seat-holder), so the notes are visible
  immediately after the write, from any instance.
- **The kill test.** The seat-holder was terminated mid-work (SIGTERM): the
  journal + the shutdown checkpoint lost nothing; the base reopened clean
  with the exact record counts.
- **The recovery drills.** The counter rewind after a backup restore (three
  classes healed by the burn-down loop, ~0.2s each); the region poisoning
  after a commit conflict (healed by the seat-holder restart); the torn-tree
  error renamed to name the missing class instead of the corruption-looking
  message.

## The feedback from both sides

**From the agent's side (the coding model, the quotes):**

- «чтение быстро, запись хрупко» — the reads were fast and reliable, the
  writes felt fragile before the seat relay; after the relay + the coercion
  the writes landed with the verification read-backs.
- The trust-gate message reads as a contradiction for the owner's own base —
  the message was reworded to name the classpath remedy.
- The agent's own feature proposal (`memory_update` — the semantic append
  instead of the whole-body rewrite) was implemented and shipped back to the
  same base it was proposed in.
- After reading the recommendations note from the base, the agent changed
  its behavior and its notes landed — the base taught its own writer.

**From the reviewer's side (the integrating agent):**

- «База = первичный источник 2:1» — the usage profile above; the agents
  cross-verify the base against the files without being told.
- The server must tolerate the client shapes: the strict object-only fields
  produced 100 refusals and one broken-tool conclusion; the coercion
  fixed the class of problems, not one case.
- The empty-map substitution behind a strict guard produces MISLEADING
  refusals — the error must name both the problem and the next step.
- The transport matters as much as the tools: the mid-stream client
  disconnects killed the SSE bridge entirely; the Streamable HTTP transport
  and the watchdog loop restored the stability.
- The stamp of approval: the full test estate (2245+ checks) ran green ×3
  twice in one night ON TOP of the MCP layer's changes — the tools layer is
  tested like the engine.

## The limits

- One writer per folder (by design); the second writer refuses loudly with
  the holder's identity.
- Not a vector store, no embeddings, no SQL — the criteria engine is the
  query surface.
- The read-only instances serve the snapshot as of their open: the fresh
  reads = the seat-holder relay (see the experiments above).


---

## Worked examples — the real wire captures (2026-12-19, the live kb base)

Everything below = the ACTUAL request/response pairs captured over the stdio
transport against `~/xdstore-kb` (the transport: one JSON-RPC 2.0 message per
line; the answers = `content[0].text` holding the JSON answer). The HTTP path
(the sidecar) serves the same answers — AGENT-ACCESS-GUIDE carries the route
table.

### The connection handshake (the MCP clients)

```json
→ {"jsonrpc":"2.0","id":1,"method":"initialize",
   "params":{"protocolVersion":"2025-03-26","capabilities":{},
             "clientInfo":{"name":"my-agent","version":"1"}}}
← {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26",
   "serverInfo":{"name":"xdstorage-mcp","version":"2.3.0"}}}
→ {"jsonrpc":"2.0","method":"notifications/initialized"}
```

### `memory_labels` — the orientation map (start here)

```
→ tools/call memory_labels {"min_count":100}
← {"class":"DocumentEntry","min_count":100,"distinct_tags":4,
   "tags":{"doc":218,"memory":117,"project":123,"status:active":317}}
```
The agent picks a label («memory», 117 records) and narrows with the next call.

### `memory_search` — by the labels and/or the text

```
→ tools/call memory_search {"tags":"playbook"}
← {"class":"DocumentEntry","count":3,"records":[
    {"id":1602,"slug":"mcp-agent-playbook","description":"HOW to work with
     this base through MCP/HTTP — the tools, the write contract…", …}, …]}
```
The records = shallow (the paragraphs = the reference stubs — the deep body
rides `memory_read`). The `text` path matches as the WORD-LEVEL AND over the
chosen fields (the default slug/description/labels) — a multi-word query
(`"prompt sidebatch"`) finds the records carrying both words anywhere in the
fields; the answer names the `mode`. The ranked full-body search = the
`storage_fulltext_search` (the stems, the BM25).

### `memory_read` — THE DEEP READ (the body rides)

```
→ tools/call memory_read {"slug":"kb-playbook"}
← {"found":true,"record":{"id":2000,"slug":"kb-playbook","type":"NOTE",
   "description":"КАК ПОЛЬЗОВАТЬСЯ ЭТОЙ БАЗОЙ ЧЕРЕЗ MCP…",
   "labels":["playbook","agents","must-read"],
   "paragraphs":[{"id":901,"title":"body","body":"KB PLAYBOOK — прочти ЭТОТ
   документ первым…"}]}}
```
The miss answers `{"found":false,"hint":"…use memory_search…"}` — never a guess.

### `storage_fulltext_search` — the ranked cards + the index scope

```
→ tools/call storage_fulltext_search
    {"class":"DocumentEntry","query":"durability",
     "index":"document-index","limit":2}
← {"mode":"or","hits":[
    {"score":0.0118,"field":"description","id":"139",
     "title":"durability-audit-corrections","words":{"durability":3},
     "sentences":["Corrections to the durability audit — №3 withdrawn…"],
     "fuzzy":false}, …]}
```
The cards = the compact knowledge form: the words with the counts, the matched
sentences (≤5); the body never rides — `memory_read` by the id when needed.
`index` scopes the family (document-index vs task-index); omitted = all.

### `memory_tasks` — the task graph by the status/train

```
→ tools/call memory_tasks {"status":"OPEN"}
← {"count":7,"records":[{"slug":"task-2.3.0-09-…","statusNote":"open (2026-12/06:
   MOVED from 2.2.0/60…","train":"2.3.0","status":"OPEN",…}, …]}
```

### `memory_links` — the edges; `dir:"to"` = THE BACKLINKS

```
→ tools/call memory_links {"slug":"kb-playbook","dir":"to"}
← {"slug":"kb-playbook","dir":"to","count":0,"records":[]}
```
(the playbook = the newest note — nothing references it yet; the seeded edges
answer `count:1` with the full edge records.)

### `storage_query` — the indexed seek on ANY declared class

```
→ tools/call storage_query {"class":"TaskEntry","index":"by_train",
    "op":"EQUALS","value":"2.3.0"}
← {"op":"EQUALS","count":74,"records":[…the full shallow records…]}
```

### `storage_health` — the open state

```
→ tools/call storage_health {}
← {"folder":"/home/evgeny/xdstore-kb","ok":true,"version":"2.3.0",
   "write":"read-only"}
```
`write:"WRITE UNLOCKED"` = the seat (the gated tools listed). The zero-tool
answer from `tools/list` = the server spawned WITHOUT `--write` — the read
family only (the deliberate gate).

### The gated writes (behind `--write`)

```
→ tools/call memory_write {"slug":"my-note","description":"…","body":"…",
    "tags":"kb,my","author":"my-agent"}
← {"ok":true,"id":2009,"slug":"my-note","paragraphs":1}
   (the common project auto-created; the duplicate slug = the loud veto)
→ tools/call memory_update {"slug":"my-note","append_body":"СДЕЛАНО: x",
    "add_labels":"fixed"}
→ tools/call memory_link_add {"from":"my-note","to":"kb-playbook",
    "kind":"RELATES_TO"}
→ tools/call memory_acceptance {"op":"add","slug":"task-…","criteria":"…"}
  {"op":"toggle","slug":"task-…","index":0,"done":true}
```

### `instructions` и `required` — что ещё видит агент (2026-12-20)

- **`storage_list {class}`** (QWENFIXES #10/A): все записи мелкого справочного класса
  (ProjectEntry, SkillEntry) shallow-картами, cap 500 = truncated+hint. Решает «ProjectEntry
  common не находится» — строковые id теперь читает и `/read` (fallback после числового).
- **`initialize` несёт `instructions`** — ориентацию, которую MCP-клиент показывает
  модели: цикл работы (memory_labels → memory_search/storage_fulltext_search →
  memory_read), указатель на плейбук самой базы (`memory_read {slug:"kb-playbook"}`
  — читать первым на незнакомой базе), честную пометку о gate: инструменты записи
  существуют только при `--write`.
- **`inputSchema.required`** заполнен на однозначных инструментах:
  `storage_query[class]`, `storage_fulltext_search[class,query]`,
  `storage_fts_status[class]`, `memory_write[slug]`, `memory_update[slug]`,
  `memory_link_add[from,to]`, `memory_task_add[slug]`, `memory_acceptance[op,slug]` —
  агент знает обязательные аргументы на уровне схемы, а не из рантайм-вето.
- **stdout = чистый JSON-RPC**: команда `mcp` не печатает заголовки tools/storage
  (единственное исключение из контракта заголовков TOOLSERG — чужие строки в
  stdio-потоке ломают handshake строгого клиента); версия доступна через
  `storage_health`.

## THE MODEL — the agent view (the senior-java KB shape; 2.4.0)

**Documents** — `DocumentEntry` (the id Long, the engine-allocated): the identity =
the `slug` (the unique); the `type` = the enum NOTE (the default) / GUIDE / DESIGN /
ANALYSIS / PROPOSAL / STATISTICS / RECOMMENDATIONS / PROMPT / OTHER; the `labels`
(the csv on the writes, the ANY-of search surface); the `project` = the parent
reference (the lazy `@XdStorageLoadByGetMethod` — the agents never touch it). The
BODY LIVES IN THE PARAGRAPHS: the `body` parameter of memory_write = paragraphs[0]
(the separate `DocumentParagraphEntry` records with their own ids — the ids the
image attach uses); the long bodies auto-split at ~3000 chars; the `searchText`
mirror = the paragraph bodies aggregated into the doc record (the FTS surface —
never compose it by hand; `memory_update {append_body}` re-syncs it). The
`contentHash` (2.4.0) = the paragraph content identity (the collision detector;
set by the write sequences).

**Tasks** — `TaskEntry`: the identity = the `slug`; the `status` = the enum OPEN
(queued) / WIP (in progress — the owner named in the status_note) / DONE (closed
with the verification) / ARCHIVED; the `train` (the default 2.3.0) = the release
train selector (the by_train index); the body = the paragraphs (the same
paragraph mechanics); the checklists = the separate `TaskAcceptanceEntry` records
(the criteria + the done flag — the memory_acceptance surface; the task reads
echo them inline with `hydrate=body`). The graph = `TaskLinkEntry` {fromSlug,
toSlug, toKind = TASK/DOC/TEST/COMMIT/SKILL, kind = RELATES_TO/BLOCKS/
SUPERSEDES/IMPLEMENTS, note, author, created} — the backlinks free via
memory_links dir=to.

**Coordination** — `AgentInterOpLogEntry` {slug (the unique), author, message,
created} = the append-only coordination log; `AgentInterOpMemoryEntry` {slug,
author, nodes, created} = the shared working memory. Both index their text into
the `agent_work_memory` FTS index — one search answers both (the hits name their
class). The id = the engine-generated UUID (the String — the id type differs from
the Long ids of the KB classes: never assume).

**Projects** — `ProjectEntry` (the id String «common»): the `description` = THE
BASE PURPOSE (the declarative contract), the `directives` list = the standing
instructions. The project rides every document as the parent reference.

**THE SEARCH MAP**: the doc texts = the `document-index` (the searchText mirror +
title/description/labels); the task titles/labels = the `task-index`; the
coordination texts = the `agent_work_memory`. The unscoped query = the cross-class
union (each hit names its class). The exact-field paths: by_slug (the unique per
class), by_type, by_labels, by_status, by_train, by_from/by_to (the graph).

