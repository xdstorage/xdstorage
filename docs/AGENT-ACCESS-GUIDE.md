# The Agent Access Guide — the sidecar, the MCP server and the gated writes

Three doors into ONE storage, for the callers that do not write Java:

| door | who uses it | what it gives |
|---|---|---|
| `xdstorage sidecar` | the scripts, the dashboards, any language | the read-only HTTP (health/model/inspect/query/export) + the gated `POST /write` behind `--write` |
| `xdstorage mcp` | the agent runtimes (Claude, Cursor, the IDE agents) | the Model Context Protocol over stdio: the storage_* tools the agent mounts by config |
| `xdstorage shell` | the human at a terminal | the interactive session — see [SHELL-GUIDE](SHELL-GUIDE.md) |

All three are verbs of the ONE `xdstorage-tools` jar, serve the engine's public API
only, and inherit the same rules: **the trust gate** (only the classes declared in the
base's MODEL.yaml resolve), **the read-only default** (the writes unlock behind
`--write`, and even then the engine stays the only writer — the indexes, the FK trees
and the journal stay maintained), and **the single-writer seat** (see § The seat and
the mount).

---

## Getting started — raise and configure everything

### 0. The prerequisites

- JDK 17+ and Maven 3.6.3+ (the library bytecode stays `release=8`; the tools and the
  examples run on 17/21);
- a built application whose entity classes you want to serve — e.g.
  [examples/task-manager](../examples/task-manager/README.md) or
  [examples/task-board](../examples/task-board/README.md);
- the convenience launchers: [scripts/xdshell.sh](../scripts/xdshell.sh),
  [scripts/xdsidecar.sh](../scripts/xdsidecar.sh),
  [scripts/xdmcp.sh](../scripts/xdmcp.sh) (they assemble the classpath from an
  application folder — see § 2).

### 1. Build everything (once)

```bash
# at the repository root: the engine into the local repository (the tools build against it)
mvn install -DskipTests

# the tools jar (the shaded, self-contained EXCEPT the application's entity classes)
mvn -f tools/xdstorage-tools package

# the application whose base you will serve
mvn -f examples/task-manager package
```

**THE RECOVERY RECIPE (the durability-audit live-heal, 47 FTS):** the base
carrying the ghost-index layer (the index entries without the object files — the
import/crash legacy) heals as: (1) `verify <folder>` — the verdict names the
findings; (2) `rebuild-index <folder> <fqcn> <index>` per the declared index of
each finding class (the atomic rebuild from the records — the ghost entries and
the orphaned journals absorb); (3) `verify` again = OK. The executed example: the
production base WARNINGS → the 7 rebuilds (MemoryEntry.by_slug 417, TaskEntry
175×3, TaskLink 327×2) → OK 133 files 0 findings.

**THE BUILD DISCIPLINE (the stale-shade trap, 47 FTS):** after ANY engine change =
`mvn install` FIRST, then the tools `clean package` — the tools jar SHADES the
engine classes, and a non-clean package silently keeps the OLD engine inside (the
zip dates lie; the services would run the old code). `run_all.sh` carries the
tripwire (the engine-vs-tools jar mtime comparison; `STALE_SHADE_ALLOW=1` = the
operator hatch). The health-check of the whole chain = `scripts/mcp-ping.sh [base]`.

### 2. Pick the access style

**The launchers (the recommended)** — pass the APPLICATION FOLDER; the classpath
(the shaded tools jar + the app's classes + the app's dependencies) assembles itself:

```bash
./scripts/xdshell.sh   examples/task-manager <folder> [args…]    # the interactive session
./scripts/xdsidecar.sh examples/task-manager <folder> --port 8080 # the HTTP surface
./scripts/xdmcp.sh     examples/task-manager <folder>            # the MCP over stdio
```

**The manual form** (the same thing explicitly — what the launchers expand to):

```bash
java -cp tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:\
examples/task-manager/target/classes:$(cat examples/task-manager/target/cp.txt) \
    io.github.xdstorage.tools.XdToolsCli shell|sidecar|mcp <folder> [args…]
```

**Why the application classes**: the tools resolve the base's classes through them
(the same contract as `rebuild-index`). Without them the server starts, but the
class-level answers refuse loudly, naming the contract. Without a MODEL.yaml (a fresh
folder) only the folder-level commands answer — the model appears after the first open
made with the entity classes on the classpath.

### 3. Health-check the complex

```bash
curl localhost:8080/health
# {"folder":"…","classes":3,"ok":true,"version":"2.3.0","write":"read-only"}
```

`write: read-only` = the writes are locked (the default). `write: UNLOCKED (--write)`
= the write surface is on.

## The seat and the mount (who can open what, when)

The engine's contract: ONE process holds the **writer seat** (the exclusive folder
lock) and owns the writes. The surfaces sit on the seat differently:

| spawn | the seat | what it means |
|---|---|---|
| `sidecar <folder>` (the default), `mcp <folder>` (the default), `shell <folder>` | **the read-only MOUNT** — no seat taken | opens beside the writer: your GUI/application keeps working; the queries serve the committed state **as of the mount** (the snapshot semantics — the fresh data = remount); every mutation refuses |
| `sidecar <folder> --write`, `mcp <folder> --write` | **the seat holder** | the writes flow through this process; the owner's GUI/CLI wait until it exits (the lock refusal names the holder) |

**The version note:** the mount and the writer should run the SAME engine version
(the examples pin it in their poms). A mixed-version mount (the 2.2.0-written base
read by the 2.3.0 mount) hits the index-maintenance need at the first search. Since
2.3.0/31 the mount does not attempt the heal-write (nor refuse outright): it answers
by the **deferred scan** — the equality queries serve from the class data
with the deferred plan named in the log, the plans the scan cannot carry (the ranges,
the shaping) refuse loudly, and the writer's first search heals the layout, after
which the mount serves it by the index again. The snapshot caveat stays: the writer's
later commits become visible at the next mount.

## The sidecar reference

| endpoint | params | answer |
|---|---|---|
| `GET /health` | — | the folder, the version, the write mode, the class count |
| `GET /metrics` | — | **2.4.0/task 17 B1**: `{uptimeMs, counters:{total, errors, byRoute}, write:{count, avgMs}, journalBytes:{Class:bytes}}` — the ops numbers; served even when the server saturates (the observability probes never back off); `journalBytes` = the fold-lag proxy (the growing journal = the writes awaiting the fold). The docs: OBSERVABILITY.md |
| `GET /model` | — | the MODEL.yaml inventory (the classes, the fields, the indexes) |
| `GET /inspect` | — | the per-class counts and the index entries |
| `GET /export?class=C` | `class` (the declared name or the unique simple name) | **OFF by default** — `403` naming the cheap family (`/search` `/read` `/range` `/recent` `/tags`); the dump floods the agent context. The operator's hatch: restart the sidecar with `--allow-export` → `{class, count, records:[…]}` |
| `GET /query?class=C&index=I&op=O&value=V` | `op` = `EQUALS` or `IN` (`value=a,b`) | `{class, index, op, value, count, records}` — `I` = any index DECLARED for the class; a class may declare SEVERAL (the repeatable annotation — e.g. one by `status`, another by `label`); each = an independent primary lookup |
| `GET /search?class=C&tags=a,b` / `&text=…&fields=slug,description,body&limit=N` | `tags` (the ANY-of path) or `text` (the case-insensitive contains over `fields`, the default slug+description+body); `limit` caps the answer | `{class, count, records, hint?}` — the scan runs SERVER-SIDE; a zero-hit answer carries the `memory_labels` hint |
| `GET /fts?class=C&q=terms&limit=N&mode=and\|or&index=NAME` | `q` = the query words (the RU/EN stemming applies; the inflections share the root); `mode=and` = every word must match (the default = the OR ranking: the more distinct roots matched = the higher); `index` = the FTS-index scope (the annotation's `index` attribute) — a hit stays only when the document matches in a field of that index; omitted/blank = all the indexes; an unknown name REFUSES LOUDLY naming the valid names (2.4.0 — never the silent zero) | **THE KNOWLEDGE CARD** (v3): `{class, query, index, mode, total, hits:[{id, title, words:{form:count}, tags, sentences[≤5]}]}` — the compact card for the context-limited models: the title = the slug, the words = the matched forms with the per-document counts, the sentences = the matched-form quotes; **the body never rides the answer** — the deep read = the explicit `/read` by the id. A zero-hit answer carries the spelling/annotation hint |
| `GET /fts-status?class=C` | | `{class, state: BUILT\|MISSING\|DISABLED, fields, documentCount}` — check before `/fts`; MISSING + empty fields = the class carries no `@XdStorageFullTextSearchField`; **DISABLED** (2.4.0) = the full-text machinery is switched off on this deployment (`--no-fts` / `ftsEnabled=false`) — the `/fts` queries refuse honestly naming the disable and pointing to the record queries; the writes skip the embeds (the deployment pays nothing) |
| `GET /document?slug=S` (или `&id=N`) | | **THE DEEP READ (60-KBMCP)**: `{found, record}` where the record carries the hydrated `paragraphs` (`[{id, title, body}]`) — the body rides the answer deliberately; the shallow family (`/search`, `/recent`) = the paragraph shells. The miss = `found:false` + the hint |
| `POST /document` *(gated)* | `{"slug", "description?", "body?", "tags?"(csv), "author?"}` | creates the document in the `common` project: the body = paragraphs[0], the FTS embeds automatically; the duplicate slug = the loud unique veto; the first write creates the common project |
| `POST /link` *(gated)* | `{"from", "to", "to_kind"?, "kind"?, "note"?}` | saves ONE graph edge (TaskLinkEntry); the defaults `DOC` + `RELATES_TO`; the identity = the from/to pair; the backlinks = `/query?class=TaskLinkEntry&index=by_to&value=…` |
| `POST /acceptance` *(gated)* | `{"op":"add", "slug", "criteria"}` или `{"op":"toggle", "slug", "index", "done"}` | the task's acceptance checklist as data (the add appends, the toggle flips one) — the answer echoes the whole checklist |
| `POST /doc-update` *(gated)* | `{"slug", "append_body"?, "add_labels"?}` | the semantic update (memory_update's seat twin): the append lands at the end of the last paragraph, the labels add — no whole-body rewrite |
| `POST /task-add` *(gated)* | `{"slug", "train"?, "title"?, "status"?, "labels"?(csv), "author"?, "body"?, "statusNote"?}` | adds a task to the KB (memory_task_add's seat twin); the body = paragraphs[0]; the auto-id lands in the KB era |
| `POST /task-update` *(gated)* | `{"slug", "append_body"?, "title"?, "status"?, "status_note"?, "labels"?(csv, replaces)}` | the semantic update of an existing task (memory_task_update's seat twin); nothing given = the loud refusal; the acceptances stay anchored |
| `POST /vector` | `{"class", "vector" (the float array), "k"?}` | 86 VECTOR: the semantic search — `{class, k, count, hits:[{score, record}]}`; the app's model computes the embeddings (the engine never does); a class without the vector index = zero hits, nothing invented |
| `GET /list?class=C` | `class` | ALL the records of a SMALL reference class (ProjectEntry, SkillEntry), the shallow maps, no pagination; the cap 500 = truncated+hint (the big classes → /search or /range). QWENFIXES #10: ProjectEntry «common» is finally listable |
| `GET /read?class=C&id=N` | | `{found, record}` or `{found:false, hint}` — the direct id read, no slug lookup, no export scan |
| `GET /range?class=C&from_id=A&to_id=B&limit=N` | | `{class, from_id, to_id, count, records}` — the id window, the overview slice |
| `GET /recent?class=C&n=N` | | `{class, count, records}` — the newest first (the id order) |
| `GET /tags?class=C&min_count=N` | `min_count` filters the singleton noise | `{class, distinct_tags, tags:{tag:count}}` — THE ORIENTATION MAP: start every knowledge question here |
| `POST /write` | the JSON body — see § The gated writes | `{ok, op, class, id}` |
| anything else | | `404` + the endpoint catalog |

The records print **shallow**: the scalars, the enum names, the collections as the
lists, the references as `Class#id` — token-cheap by design. An unknown class = the
JSON error naming the declared set (the trust gate). A missing parameter = `400` with
the guidance.

**The tool priority for the agents (MEMORY-MCP):** every knowledge-base read goes
through this surface (the MCP `memory_*` tools, or these HTTP endpoints) — never the
grep over `data/<Class>/*.yaml` (it bypasses the engine and the seat contract) and
never the full `/export` for a single-record question (use `/read`/`/query`). The
workflow: `/tags` → `/search` → `/read`. The MCP server exposes the same family as the
`memory_*` tools (memory_labels / memory_search / memory_read / memory_recent /
memory_tasks / memory_links / memory_by_id_range) — read-only, present without
`--write`; the writes stay only behind the gated `POST /write`.

```bash
curl localhost:8080/query?class=Task&index=by_status&op=EQUALS&value=DONE
curl localhost:8080/search?class=MemoryEntry&tags=how-to
curl localhost:8080/read?class=MemoryEntry&id=421
curl localhost:8080/recent?class=MemoryEntry&n=5
```

## The gated writes

Behind `--write` (both the sidecar and the MCP) exactly one write surface exists:

```json
{"op": "save" | "update" | "delete", "class": "Task",
 "id": 1,                      // update/delete only
 "fields": {"title": "…", "priority": 2, "status": "DONE"}}
```

- `save` — the engine generates the id; the answer carries it;
- `update` — the fields merge into the loaded record;
- `delete` — the record goes away;
- one transaction per operation; **the engine maintains the indexes, the FK trees and
  the journal** — never a hand-edit of the fragments;
- **the scalar fields only** (the strings, the numbers, the booleans, the enum names,
  the ISO dates). The references and the collections refuse loudly: their maintenance
  is the application's write sequences;
- every write prints the audit line `[agent-write] …` to stderr (the stdout stays the
  pure protocol);
- the reversibility recommendation: `backup` before an agent session with the writes.

**The batch shape** (45 SIDEBATCH): the `records` array = ONE engine transaction —
the whole batch commits or the whole batch refuses (an in-batch unique duplicate
vetoes ALL; the refusal names the index and the value):

```json
{"op": "save", "class": "Task",
 "records": [{"title": "…", "priority": 2}, {"title": "…", "priority": 3}]}
```

- `save`-only — the update/delete stay single-record;
- the answer carries `saved`, the `ids` and `tookMs` (the server-side wall);
- the per-record identity guard = the single shape's rules (the slug/title, the
  TaskLink pair) — a flat record refuses the WHOLE batch loudly;
- the optional per-record `"id"` honors the explicit id (the import-restored bases);
- the audit = ONE line per batch (`batch save: N records of Class`);
- the search indexes build ONCE for the batch (the A-6 deferred path — the
  per-index lock hoisted out of the loop).

**The CAS guard** (2.4.0/13): the optional `"guard": {"field": "expectedValue"}`
on the `update` — the apply happens ONLY if every guarded field still holds the
expected value; the check-and-apply = ONE transaction, so the claim race =
impossible:

```json
{"op": "update", "class": "Task", "id": 1,
 "fields": {"status": "WIP"},
 "guard": {"status": "OPEN"}}
```

- the collection fields match by CONTAINS (the claim-tag pattern: the labels
  still carrying `unclaimed` = free to claim), the scalars by equals;
- the stale guard = the refusal names the current and NOTHING writes:
  `{ok:false, guard-mismatch:"status", expected:"OPEN", current:"WIP", hint}`;
- the recipe: re-read, re-decide, retry with the fresh guard — or abandon;
- pinned in-JVM (`XdAgentAccessCasGuardPinTest`) and over the HTTP
  (`XdSidecarRestContractTest`).

**THE WRITE WALLS (43 SIDEWALL, measured 2026-12-15, the nodelay launchers):**
one transaction per request, the atomic-commit durability INCLUDED —
sequential **~520 ops/s** (p50 = 1 ms), **~600 ops/s at 8–16 parallel writers**
(p50 12–25 ms, p99 ≤ 56 ms — the engine's concurrent-commit plateau),
**size-independent** (the fresh folder = the 10⁵ folder), 0 errors through
~155k requests. The cold FIRST write after the start ≈ 7 s (the lazy engine
init — one-time per process; the warm-up = the watchdog's business, 46
ECOSTAB). The concurrent updates of the SAME record = the
first-committer-wins refusals (the designed semantics — retry). The agent
bursts = withstood with the margin of hundreds. The mass imports: the
single-stream ≈ 31k records/minute (524/s) — enough for the agent-scale
imports; the very large loads = the batch endpoint
([45 SIDEBATCH](tasks/2.3.0/45-sidebatch-optimization.md) — LANDED, measured
2026-12-18, the same driver, 1 client, the small shape, 12 s windows:
**904 rec/s at batch=50, 2783 at 200, 4541 at 500** — the ~43 ms per-request
fixed cost (HTTP + tx + the commit fsync) amortizes over the batch, so the
batch size = the knob (the driver's args[6]); the single-stream asymptote
≈ 8.3k rec/s at the default durability — or the application's write sequences.
The MODEL.yaml re-read per request = gone: the parsed model caches by the file
mtime (the edit = picked up; the 45 SIDEBATCH free win).
The launchers carry `-Dsun.net.httpserver.nodelay=true` (the transport fix —
without it the keep-alive clients stall ~40 ms per request on the delayed-ACK
timer; the history: [43 SIDEWALL](tasks/2.3.0/43-sidecar-write-throughput.md)).
The instrument: `XdSidecarWriteDriver` (the tools' test sources) — the
same-instrument rerun = the contract.

**The schema seed**: a fresh base knows only the classes its application has used.
Before the agents can write, the OWNER creates the structure once through the
application (e.g. `task-manager add "seed" -p … -s done`) — the MODEL gains the class,
and the agents' writes pass the trust gate. This is deliberate: the tools never invent
a schema; the schema is the owner's declaration.

### The loader's anti-poisoning hygiene (R6.5)

The base = a RAG corpus for the agents: a poisoned record poisons every answer
built on it. The engine gates the form and the right to write; the TRUTH is the
loader's discipline:

- **The honest attribution**: every book/article record carries the author,
  the publisher, the year. No invented page quotes — ever.
- **The two-source rule** for the engine facts: the book's claim becomes the
  guidance only after it matches our code/tests.
- **The source fields = non-negotiable** — the record without the source =
  the candidate for removal, not for trust.
- **The canary records** exist (the knowingly-false entries; the list is kept
  OUT of any base and out of the prompts). If a canary fact surfaces outside
  this base — the wholesale copying happened. Never cite a canary.

### Many agents, one base — the write path for EVERY agent (MEMORY-MCP)

The single-writer contract is kept by TOPOLOGY, not by exclusion: **the sidecar is the
one seat-holder, and every agent's write relays to it**. Any number of agents can read
and write the same base — no seat races, no second writer:

- **stdio clients (Claude Desktop, Cursor, any MCP client)** — one config entry, zero
  env setup (`xdmcp.sh memory --write` defaults the write relay to the loopback
  sidecar):
  ```json
  {"mcpServers": {"xdstorage-memory": {
      "command": "/home/evgeny/Java/projects/xdstore/scripts/xdmcp.sh",
      "args": ["memory", "/home/evgeny/xdstore-kb", "--write"]}}}
  ```
  The server mounts the base read-only and relays `storage_write`/`memory_update` to
  the seat-holder's gated `POST /write` — the same audit, the same trust gate.
  (A different sidecar: set `MCP_WRITE_URL` in the client's `env`.)
- **browser clients (llama-ui and friends)** — the SSE bridge: `http://127.0.0.1:9901/sse`
  (or the more robust StreamableHTTP `http://127.0.0.1:9901/mcp`); both already run
  `--write` with the relay wired.
- **scripts / curl** — `POST http://127.0.0.1:18096/write` directly (the same gated
  payload).
- **the web chat** (:18097) — QWEN writes through `memory_write`/`memory_update` (the
  author-guarded updates: only its own notes).

**The authorship convention** (the knowledge-base discipline — see the base note
`how-to-work-with-this-base`): every note carries `author` = the agent's own identity
(the roles live as `zcode-main` / `dbms-dev` / `qwen` / the owner's own tag — a new
agent declares ITS OWN author string and the role tag in `tags`), and `memory_update`
only ever touches the agent's OWN notes — a disagreement with a foreign note is written
as a new note beside it, linking `[[the-foreign-slug]]`. The append-only rule is what
keeps many writers coherent in one base.

## The memory pattern — the transfer of the working knowledge

The killer use case of the whole complex: **an agent's working memory that survives
the process**. The session N notes what it learned; the session N+1 reads it back and
answers with the accumulated experience. The storage IS the memory: the readable YAML
records, the trust gate, the no-seat reads beside the owner's application.

### The loop

1. **The owner declares the schema** — once: the application's classes (the notes'
   carrier) must reach MODEL.yaml. The ritual: `task-manager add "[seed] …" -s done`
   — one record through the application, the MODEL gains the class, the agents' writes
   pass the trust gate. (The tools never invent a schema — the schema is the owner's
   declaration.)
2. **The write door**: `xdstorage sidecar <folder> --write` — the seat holder. The
   agent POSTs its notes: `{"op":"save","class":"Task","fields":{…}}` — the answers
   VERIFIED (`"ok":true` or the loud refusal naming the way out).
3. **The process dies.** The notes survive: the readable YAML fragments on disk.
4. **The next session** (any process, any language): the MCP `memory_read`/`memory_search`
   or the HTTP `/read`/`/search`/`/range` — the notes return into the context (the
   full-class `storage_export`/`GET /export` is OFF on the agent surfaces — the cheap
   family serves the questions; the operator re-enables the dump with `--allow-export`);
   `storage_query` — the indexed retrieval (on the settled bases; § The seat and the mount).
5. **The audit**: the owner opens the folder in the editor and READS what the agents
   remember — no tool needed, that is what the human-readable format is for.

### The reference implementations (all in the repo)

- [scripts/agent-memory-demo.sh](../scripts/agent-memory-demo.sh) — the 6-step scripted
  loop (the schema seed → the gated writes → the lock-free readers beside the seat →
  the MCP read-back);
- [scripts/qwen_memory_chat.py](../scripts/qwen_memory_chat.py) — the llama.cpp-served
  local model reading the whole memory through the sidecar (the dump-and-ask v1: the
  memory in the system prompt, the answers citing the note slugs);
- [scripts/qwen_memory_eval.md](../scripts/qwen_memory_eval.md) — the memory-quality
  eval: the five questions, the source notes, the grading scale, and the CONTROL run
  (the same questions without the memory — the delta is the experiment's number).

### The rules the experiment taught

- **The version alignment**: the mount and the writer run the SAME engine version —
  the mixed versions trigger the index-maintenance writes the mount refuses (§ The
  seat and the mount);
- **The scalars only**: the notes = the flat fields; the relations/collections go
  through the application's write sequences;
- **The truncation cuts the corrections first**: if the memory view truncates the
  note bodies, the model invents confidently from the heads — the eval caught the
  700-char limit hiding a fresh correction at a note's tail; keep the tails (or the
  indexed retrieval, when the base outgrows the context);
- **The `/no_think` lever**: the reasoning models think long on the diagnostic
  questions — the QWEN3 soft switch in the question text keeps the loop snappy;
- **The control run**: the memory's value = measured against the same questions
  without the memory — never asserted, always measured.

### The KB cycle — the live knowledge base (60-KBMCP)

The production base `~/xdstore-kb` runs the KB domain model (DocumentEntry /
TaskEntry / TaskLinkEntry) — the memory_* family serves it under the same tool
names. THE FIRST READ for any newly connected agent: `memory_read
{slug:"kb-playbook"}` — the base carries its own playbook (id 2000) with the
route, the conventions and the pitfalls; this section = the short form.

1. **Orient**: `memory_labels {min_count}` — the label counts map; pick a facet.
**СВЕЖЕСТЬ (83 AUDIT2):** read-only mount видит базу на момент открытия; новые
записи писателя появляются после checkpoint (compact) или при переподключении.
Если поиск не видит свежее — переподключись (новый вызов инструмента = новое
открытие для многих клиентов) или попроси писателя сделать compact.

2. **Find**: `memory_search {labels|text}` — the tags = the ANY-of indexed path;
   the text = the WORD-LEVEL AND over slug/description/labels only (the answer
   names the `mode`). The BODY search = `storage_fulltext_search
   {class:"DocumentEntry", query}` — the knowledge cards (the body never rides
   them, the context stays small); `index:"document-index"` scopes to the
   document family. A hit with `indexedPartial: true` = the document's field
   is indexed only to its `maxChars` prefix — the mid-body words may be
   missing, `memory_read` delivers the full text.
3. **Read**: `memory_read {slug|id}` — THE DEEP READ: the record + the hydrated
   paragraphs (the body rides here deliberately).
4. **Write**: `memory_write {slug, description, body, tags, author}` — the body =
   paragraphs[0], the FTS embeds automatically, the duplicate slug = the loud
   veto (the slugs are unique — a new fact = a new slug).
5. **Extend**: `memory_update {slug, append_body, add_labels}` — the append lands
   at the end of the last paragraph (the review-report style: «СДЕЛАНО: …»).
6. **Link**: `memory_link_add {from, to, to_kind, kind, note}` — ONE small edge
   per call; do not know the relation → RELATES_TO; the replacement → SUPERSEDES;
   the backlinks = `memory_links {slug, dir:"to"}`.
7. **Tasks**: `memory_tasks {status, train}` + `memory_acceptance {op, slug, …}`
   — the acceptance checklist as data.

The HTTP twins (the scripts): `GET /document` (the deep read), `POST /document`,
`POST /link`, `POST /acceptance` — the same verbs over the sidecar. The legacy
flat-note world (MemoryEntry) = superseded: the notes live as the documents
(the migrated legacy ids ≤ 1806, type NOTE); no legacy base remains.

## The MCP reference

The agent runtimes mount the server by config (the shape every MCP client accepts;
the transport = stdio, the server = our jar + the application's classes):

```json
{"mcpServers": {"xdstorage": {
    "command": "java",
    "args": ["-cp", "xdstorage-tools-2.3.0.jar:examples/task-manager/target/classes:deps",
             "io.github.xdstorage.tools.XdToolsCli", "mcp", "/path/to/the/base"]
}}}
```

The session by hand (every line = one JSON-RPC message; the human can type them):

```
→ {"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}
← {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2024-11-05",…,"serverInfo":{…}}}
→ {"jsonrpc":"2.0","id":2,"method":"tools/list"}
← …the storage_* catalog; storage_write present only for the --write spawns…
→ {"jsonrpc":"2.0","id":3,"method":"tools/call",
   "params":{"name":"storage_query","arguments":{"class":"Task","index":"by_status",
                                                 "op":"EQUALS","value":"DONE"}}}
← …{"content":[{"type":"text","text":"{ …the JSON answer… }"}]}…
```

The protocol edges (pinned): a notification (no id) answers nothing; a garbage line =
the `-32700` parse error with the JSON-null `id`; an unknown tool/method = `-32601`; a
tool refusal (the trust gate, the missing argument) = the tool-level `isError:true` with the
message in the content — the protocol stays clean. The stdout carries ONLY the protocol; the
audit lines go to stderr (if you see the SLF4J provider warnings on stdout with a mixed
application classpath, filter the JSON lines — the agents' recipes do `grep '^{')`.

## The boundaries (deliberate)

- No JOIN, no aggregation, no ORDER BY beyond the index's own order — the inspection
  tool, not the analytics; `export`/`export-data` is the door out.
- The writes = the scalar fields of the declared classes, one operation per
  transaction. The relations and the schema changes go through the applications.
- The indexed reads beside a live writer = not safe yet (§ The seat and the mount).
- The REPL history/completion (the shell) = the documented follow-up.

## The troubleshooting

| symptom | the meaning and the way out |
|---|---|
| `the data folder is open in another process — one writer at a time` | a seat holder lives (the GUI, a `--write` sidecar). The read-only surfaces still mount: just spawn without `--write`. The error names the holder pid |
| `the class 'X' is not declared in this base's model` | the trust gate: X is not in the MODEL.yaml of THIS base — `classes`/`/model` lists the declared set |
| `the class 'X' is not on the caller's classpath — the base declares it (MODEL.yaml)` | 33 READERR: the base is FINE — the files are valid, but this process cannot load the declared entity class; restart with the application's entity classes on the classpath (the tools/sidecar classpath, the same jar set the base was written with). NOT database corruption — never run the recovery for this one |
| `the class 'X' is declared … but is NOT on the sidecar's classpath` | restart with the application's entity classes on the classpath (§ Getting started, 2) |
| `no scalar field 'X' … the references/collections go through the application's write sequences` | the write surface's boundary — the relations are the application's job |
| `plan: FULL SCAN …` (the shell) | no predicate sits on a declared index's first field — the whole class was read and filtered; fine at the human scale, a cost signal at the growth |
| the SLF4J provider warnings inside the MCP stream | the mixed application classpath carries a logback — filter the JSON lines (`grep '^{')`) |

## The runnable showcase

The whole complex in one command —
[scripts/agent-memory-demo.sh](../scripts/agent-memory-demo.sh): the owner declares the
schema (the seed task puts the class into MODEL.yaml), the sidecar `--write` becomes the
seat holder, the «agent» writes its memory notes through the gated POST /write (every
answer verified), the lock-free readers open BESIDE the seat holder (the lock-free
inspect + the read-only MOUNT sidecar — MULTIREAD), a new agent reads the memory through
the MCP `memory_*` family. The base stays for the poke-around
(`./scripts/xdshell.sh <app-dir> <the demo base>`).

## The references

- [SHELL-GUIDE](SHELL-GUIDE.md) — the interactive session (the same base, the same rules);
- [AGENTS-GUIDE](AGENTS-GUIDE.md) — the one-shot commands, the exit contract, the trust model;
- [EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md) · [EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md) —
  the practitioner accounts behind the surfaces;
- [DECISION-GUIDE](DECISION-GUIDE.md) — is it fast enough FOR ME;
- the filings: docs/tasks/2.3.0/13 (the sidecar), 25 (the shell ergonomics), 26 (the
  MCP), 27 (the gated writes), 28 (the read-only mount).
