## [Unreleased]

## [2.4.0] — 2027-01-01

### Added
- **The MCP audit fixes (the fresh-agent seat audit, 2026-12-30/31)**:
  **FIXED — the '?'-decoration silent param drop**: the tool schemas declared
  the optional parameters with the trailing '?' («hydrate?», «paragraph_from?»,
  «class?»…) — the strict MCP clients echo the property name verbatim, so the
  handler read the plain name and received the decorated one → every optional
  parameter on every tool silently dropped. The schema properties = the PLAIN
  names now (one factory fix heals all the tools); the drift pin normalized.
  **FIXED — the bridge parity**: memory_tasks relayed to the raw /query route
  in the bridge mode (the hydration and the board silently lost) — the seat
  gained the /tasks route carrying the full semantics, the relay maps to it.
  **FIXED — memory_write_batch honors class**: the batch was hardcoded to the
  documents while the schema declared the class — any declared class now
  resolves through the trust gate (the undeclared = the loud refusal).
  **FIXED — memory_write type/title restored**: the schema lost the params at
  a merge (16e59897 → e4442218); restored verbatim + the schema-drift pin
  guarding BOTH directions (the schema ⊇ handler and no phantom parameters)
  across all the write tools (XdMcpSchemaDriftPinTest).
  **FIXED — the export→import paragraph loss** (the rebuild incident):
  the import's reference resolution handed the parent the BARE id-only
  children — the cascade overwrote the imported paragraph bodies. The
  resolution loads the already-sitting target (the cascade re-save = the
  no-op); the round-trip pin reproduces the incident signature and guards
  it (XdStorageImportRoundTripPinTest).
  **FIXED — the allocator block-hole recycling** (the ghost-zone family):
  the Hi-Lo counter = the block water-mark — the restart resumed INSIDE the
  occupied region and every fresh write 400'd while the holes sat free.
  rescanAfterCollisions now rewinds the counter to the head — the scan
  reuses the holes of the passed blocks
  (XdStorageBlockHoleReusePinTest).
- **The task hydration**: `memory_tasks {hydrate:"body"}` inlines the capped
  paragraph bodies (the honest truncation marker) + the acceptances
  {criteria, done} into the list records; without it = the cheap shells.
  The bridge mode relays to the seat's /tasks route carrying the same
  semantics (XdTaskHydrationPinTest).
- **The paragraph content-hash + the integrity walk** (the collab
  kb-paragraph-content-hash): DocumentParagraphEntry.contentHash = the
  SHA-256 over the stored body (set by the write sequences, the optional
  import/backfill CLI verb `paragraph-hash-backfill`); the write-path
  collision detector refuses the mismatched content naming both hashes; the
  /inspect integrity walk names the wounded documents (the empty body, the
  hash mismatch); the legacy unhashed records = the content-comparison
  fallback (XdParagraphHashGuard, XdParagraphIntegrity).
- **The read-your-writes surface fixes** (the collab api-read-your-writes):
  the overview surfaces (memory_labels, memory_recent) carry the folded-lag
  hints pointing to the deep reads; memory_update resolves the slug through
  the record scan when the folded index misses (the deep-scan fallback);
  LIMITATIONS R6.6 documents the contract (XdReadYourWritesPinTest).
- **The full-text switch at the engine level** (the collab fts-disable-switch):
  `ftsEnabled(false)` in the config — the FTS-annotated classes skip the
  embeds and the term catalogues entirely (the write path pays nothing);
  the search/status refuse honestly naming the disable; the sidecar launch
  gains `--no-fts`. The measured effect: ×7.5 the swarm throughput, the RMW
  p50 −89% (the numbers: PERFORMANCE.md, the FTS-off mode). The disabled
  deployments re-enable + `fts-rebuild` to heal.
- **The coordinator write-path from non-seat sessions** (the collab
  api-interop-write-relay): the interop verbs (interop_log_write,
  interop_memory_write) relay to the seat holder — the coordination log
  works from every session, not just the seat; the model bootstrap declares
  the interop classes at the seat open (no canary records). The live
  verification: the interop records written from a non-seat session.
- **The wedge runbook + the evidence preservation** (the live wedge
  2026-12-31): the supervisor logs switched from truncate to APPEND (the
  restarts no longer erase the crash-loop evidence); stack_watchdog takes
  the THREAD DUMP before the kill (CONT → jcmd → the dump → TERM/KILL);
  OPERATIONS.md gains the wedge runbook (the symptoms, the diagnosis order,
  the recovery, the honest inconclusive post-mortem of the live case).
- **The base declarative contract (the owner's order 2026-12-30)**: every new
  base must declare WHAT it exists for, HOW to work with it, and HOW to work
  together. `base-init <folder> --purpose "…"` — the purpose REQUIRED (the
  honest refusal without it), lands as the common project's description, and
  creates the two standard guides (`api-guide`, `collab-protocol` — the state
  model: OPEN = queued, WIP = in progress with the owner named, DONE = closed
  with the verification, ARCHIVED; the parallel = the role labels + the plan
  documents). The birth ask: the first `memory_write`/`memory_task_add`
  accepts `purpose=` (lands at the birth) — without it the project births
  with the loud not-declared marker and the write answer carries
  `base_purpose_hint`; the surfaces (the initialize instructions, `/health`,
  the api map) carry the purpose and warn loudly on the absence. The guide:
  [BASE-CREATION-GUIDE](docs/BASE-CREATION-GUIDE.md).
- **The observability surface (task 17 B1–B3, docs/OBSERVABILITY.md)**:
  `GET /metrics` on the sidecar — the request counters (total/errors/byRoute),
  the write latency (count + avgMs), the per-class journal sizes (the fold-lag
  proxy); the ops logs — `~/xdstorage-logs/ops.log` rotated (10MB×5/100MB cap)
  with the family markers, WARN+ to stderr, the stdout never carries logs (the
  MCP protocol channel); the alert conditions in `stack_watchdog.sh` — the fold
  lag, the write latency, the relay failures/min, the metrics-unreachable (the
  episode-dedup flags, the env-tunable thresholds, the optional webhook).
- **The versioned deployment layout (task 17 A3)**: `ecosystem.sh deploy`
  assembles `deploy/current/` — the full runtime closure (the shaded jar, the
  classes, libs/), the VERSION file (the git sha + the build time), the
  previous deployment preserved for the rollback; the supervisors prefer it
  over target//.m2; the upgrade = deploy + restart.
- **`stack_watchdog.sh` re-pointed to the senior-java chain (task 17 A4.5)**:
  the deep probes (the DEAD-BUT-UP detection with the CONT/TERM/KILL — a
  SIGSTOPPED process swallows SIGTERM), the crash-loop quarantine, the
  stale-jar guard.
- **The relay fallback honesty (the Qwen review)**: a fresh-read relay failure
  answers the NOTICE + THE REAL LOCAL-MOUNT ANSWER (it used to answer the
  notice only — the promised answer never came); the write relay failure =
  the explicit "the write NOT executed" (the single-writer seat).
- **The operations scripts (task 17 A1+A2)**: `scripts/ecosystem.sh
  start|stop|status|restart` — the whole senior-java chain (the writer, the
  MCP, the CORS bridge) in one command; `scripts/sidecar_supervisor.sh` — the
  writer under the auto-restart loop (the OS lock dies with the process, the
  restart = the recovery folds; the kill -9 drill: the self-heal ≤ 12s, the
  committed records intact). The stop = the supervisors-first order (they
  respawn the legs in 2s otherwise); the start = the dedup refusal on the
  stacked supervisor loops. The drills = in the task file
  (docs/tasks/2.4.0/17-production-readiness.md).
- **The full API description woven into the MCP handshake**: the `initialize`
  response's `instructions` now carries the rendered api map — the structure
  (every class with its live count, the search indexes with the unique flags,
  the fulltext indexes with the NAMES), the five tool families with their
  when-lines and the full tool inventory, the search/read/write how-tos with
  the worked examples, the FTS guide (the parameters, the answer anatomy, the
  ranking, the honesty rules), and the traps. ONE SOURCE: the handshake render
  reads the same `apiMap()` the `storage_api_map` tool serves — they cannot
  disagree. ~9KB live; the compact static cycle remains as the fallback when
  the map cannot build. The agent needs zero discovery calls to start working.
- **`storage_api_map` — the one-call orientation (the FIRST tool in the list)**: an
  agent connecting to an unfamiliar base calls it once and gets the honest map —
  every class with its live record count, the search indexes (name → fields,
  unique), the fulltext indexes WITH THE INDEX NAMES (the annotation attribute
  the model rows never carried — scoping `storage_fulltext_search index=` used
  to be guesswork), the maxChars limits, the enum values, and the curated
  HOW-TO: the search paths (labels / fulltext / exact-field / deep read), the
  write discipline (the gated verbs, the automatic mirror embed, the slug
  identities), and the honest traps (the folded-view overview surfaces, the
  word-level-AND text search, the inflection-not-typo stems, the indexedPartial
  prefixes). **The dedicated `fts` section** documents the whole full-text
  surface in the same call: what the index is (the incremental embed, the
  RU/EN Snowball stems folding the inflections), the full parameter spec
  (query/class/limit/mode/index), the answer anatomy field by field (the
  cards' words/sentences/score/fuzzy/matchedStems/indexedPartial/bodyChars),
  the ranking contract (the distinct-stems count → the exact-over-fuzzy →
  the BM25), the per-index live documents counts and states, the honesty
  rules, and the worked example calls. The `how_to_search` steps carry the
  concrete example calls inline.
- **The honest index guard in `storage_fulltext_search`**: an unknown `index=`
  name refuses loudly naming the valid names (`valid_index_names` + the omit-
  it hint) — it used to answer the honest-looking ZERO, the false negative an
  agent trusts.
- **The honest playbook promise in the MCP `instructions`**: the base playbook
  (`memory_read {slug:"kb-playbook"}`) is advertised only when the record
  exists; the bases without it now point at `storage_api_map` instead of
  wasting the agent's turn on a `found:false`.
- **The capability visibility at the first contact** (the owner's ask «чтобы
  было понятно сразу — что есть такие классы и возможности»): the api map and
  the handshake render a MODELS section naming every jar model class with its
  in-base state (the record count or «not yet») and the one-line capability
  each; the undeclared classes are NOT hidden — the loud hint names how many
  jar model classes are not yet saved and that the first save on any surface
  declares the class. The lock-discipline pin covers the declare flip.
- **`SkillEntry` declared at the seat open**: the units-of-records class the
  AGENT-ACCESS-GUIDE promised for `storage_list` was invisible on every base
  that never saved a skill (the first-save declaration never fires for it).
  SkillEntry joins the seat sidecar's declareModelClasses at the open — the
  class enters MODEL.yaml, the by_slug/by_role indexes register,
  `storage_list` answers the honest empty instead of the trust-gate refusal.
- **The docWrite allocator collision hop replaced with the engine rescan**:
  the collision path cleared the doc id and hopped to the KB-era floor
  (2000+) — which walked the OCCUPIED KB-era region and exhausted on the
  migrated bases, while the engine's rescan-rewind (the block-hole recycling)
  would have found the free holes. The flow now: the collision → the id
  cleared → the engine auto-id generates with the rescan engaged.
- **The MCP common domain model additions**: `DocumentType` gains `BOOK` (the
  reading-list corpora) with the javadoc on every value; `TaskParagraphEntry`
  gains the `parent` back-reference (the child-side FK for the task
  paragraphs, symmetric with the document paragraphs).

### Fixed
- **The failed-tx index atomicity: the failed-commit rollback no longer runs in
  hash order** (the live incident 2026-12-31, the senior-java base — KB task
  failed-tx-index-poison): a transaction refused at the commit (the FK veto, a
  mid-phase failure) rolled its phase-1 resources back in the
  ConcurrentHashMap's HASH order — an INDEX resource could roll back before its
  DATA record was restored, the compensation failed ("reference cannot be null"
  family), the failure was logged-only and the rollback completed PARTIAL: the
  id-trees/FK-trees/cache kept the failed tx's mutations while the record data
  rolled back — the by-id loads answered «no such id» for existing records, the
  poison surviving restarts through the checkpoint. The rollback now enforces
  the same DATA-before-INFRA execution-order discipline the sibling
  `rollbackInternal` already documents as critical. The end-state contract
  pinned in `XdStorageFailedTxIndexAtomicityPinTest` (the by-id load, the honest
  insert refusal, the reopen — after any vetoed delete).
- **The FTS document count read 0 while the search answered**: `fts-status`
  and `fts-rebuild` counted every UPDATED document as gone — the status walk
  applied the delta tombstones to the delta's own postings, but a tombstone
  strikes the base side only (the update tombstones the old stems and
  re-embeds the same composite keys). The delta walk now counts unfiltered
  (the crash-window double dedups by the composite key). Pinned red-before in
  `XdStorageDeltaSegmentPinTest`.
- **`fts-rebuild` now rebuilds the searchText mirrors, not just re-embeds
  them**: the stored mirrors could be stale (the bodies restored through the
  paragraph-record repair path that never re-syncs the owning doc). Worse,
  the rebuild's own walk-load hands the record whose lazy paragraph
  collections materialize only through the getters — the naive in-place
  mirror rebuild ran against the unresolved shape and froze the body-less
  mirrors back. The rebuild resolves the lazy state through the getter walk
  and runs the entity's `syncSearchText()` (write-through onto the wrapped
  entity) before the re-embed; the classes without the builder re-embed
  as-is. Pinned red-before in `XdToolsFtsRebuildMirrorPinTest` (plus the
  doc-update mirror guard). The senior-java live pass: documents 0 → 53,
  the book bodies became full-text searchable.
- **The REST `/vector` endpoint was dead on arrival**: the engine's thread-bound
  `findNearest` requires an active transaction and the sidecar route never opened
  one — every call answered "method must be executed in transaction". Fixed: the
  read transaction wraps the call; a class without a vector index = the honest
  zero (`count:0, hits:[]`). Pinned in `XdSidecarRestContractTest`.
- **MVCC F1**: a SNAPSHOT reader could see a mixed record state (x=990 y=1000 z=1000)
  that no committed transaction ever produced. Fixed: the per-record version chain on
  the commit-serial grid + the storage-level snapshot-version registry — a snapshot
  reader resolves the newest version with commitSerial ≤ its own serial, at any depth
  of foreign commits.
- **MVCC F4**: a parent could enumerate a child already deleted (or not yet born) by
  another commit. Fixed, two layers: the resolver routes a real SNAPSHOT reader through
  the version chain on every branch (delete/insert/update — the legacy timestart-gate
  serving is gone), and the engine prunes every AutoSave collection element whose
  record is invisible in the reader's snapshot (R-58, enforced independently of the
  code generation; the trust boundary — undeclared classes — is never routed).
  INSERT SEMANTICS (deliberate change): records born after a snapshot reader's begin
  are invisible to it (docs/SNAPSHOT-CONTRACT.md).

### Added
- **The MCP agent-interop surface**: `interop_log_write` (the append-only
  coordination log between agents) and `interop_memory_write` (the shared working
  memory) — both searchable through one `agent_work_memory` full-text index; the
  reads = the existing `storage_query`/`storage_fulltext_search`, no new read tools.
- **`memory_write_batch` MCP tool**: the batch doc write = N records in ONE engine
  transaction, all-or-nothing (a flat record refuses the whole batch loudly).
- **The task-board example** (`examples/task-board/`): the kanban board over
  XdStorage — the tasks by priority, the links as arrows, the tags, the
  undo (the Swing undo framework), the WIP limits. 259 tests; the headless-
  testing pattern documented.
- **docs/PERFORMANCE.md**: the numbers-first performance page (the write
  path p50=12ms/max=45ms measured, the swarm reference, the client-side
  latencies per pattern).
- **The FK self-healing**: an armed foreign-key pair whose parent has MOVED
  ON dissolves at the commit gate (the FK resource index = the truth) — the
  false-positive vetoes of the referenced-child deletes are gone (the
  task-board soak = the regression guard).

### Fixed
- **The FTS stale-stem answers**: a search hit whose document no longer
  contains any of its matched stems = dropped (the replaced terms stop
  surfacing immediately; the index itself trims at the fold).

### Changed
- **The MCP transport = the streamable HTTP** (`POST /mcp` +
  `mcp-session-id`): the legacy `/sse` = gone from the current mcp-proxy —
  reconfigure the SSE-only clients to the `/mcp` endpoint.
- **The write-path optimizations** (the measured, docs/PERFORMANCE.md): the
  streaming journal publish, the accessible-once metadata members, the
  quoted-scalar direct appends — the write-timing max −70% (149 → 45 ms),
  the read p50 = 1.4 ms under the 16-agent swarm.

### Documentation
- **The javadoc debt cleared to zero (2.4.0/07).** Every doclint warning from the
  December waves is fixed — the release gate returned to `failOnWarnings=true`
  (verified: `mvn -Prelease javadoc:jar` passes strict), and the CI drift-watch
  baseline is emptied: any new doclint warning now blocks a push. The entity
  classes gained explicit documented no-arg constructors (the reflective-load
  contract stays identical).

## [2.3.0] — 2026-12-22

### Known limitations (honest, confirmed on this tree)

- **F1 — the SNAPSHOT multi-record read can see a mixed state.** A reader
  whose snapshot predates TWO commits of different records can observe a
  combination that no committed transaction ever produced (the pin:
  x=990 y=1000 z=1000; reproduces 3/3 with the disabled condition
  deactivated). The single-record reads are consistent; the multi-version
  read view = the 2.4.0 train's head task.
- **F4 — a parent can enumerate a child already deleted by another
  commit.** The FK churn stress: 300 of 7 306 read transactions saw a
  listed child missing (the reproducing run). The fix = the same
  multi-version read view (2.4.0).
- Both pins are `@Disabled` with the task references; the tasks 37/40 are
  REOPENED into the 2.4.0 train — a task closes only with a green
  deterministic pin.

### **BREAKING** — the tags vocabulary retired in favour of labels

- **(2.3.0/84, the owner's call: «избавиться от tags и перевести все АПИ на
  labels»)** the KB surfaces speak ONLY `labels` now: the MCP tool `memory_tags`
  → **`memory_labels`**; the `memory_search`/`/search`/`/query` parameter
  `tags` → **`labels`**; the sidecar route `/tags` → **`/labels`**; the
  /document write parameter `tags` → **`labels`**; the FTS cards answer
  `labels:` instead of `tags:`. THE MODEL FIELD WAS ALWAYS `labels` — `tags`
  = the legacy name of the retired MemoryEntry era; nothing was lost (the
  data = the labels all along, the API names caught up). MIGRATION: the
  clients rename the tool/param calls; the records need nothing.

### Added

- **The semantic search (2.3.0/86 VECTOR)**: `@XdStorageVector(dimensions =
  N)` on a `byte[]` field stores the application model's embedding through
  the blob store (the record YAML carries the hash; float32 LE, N × 4
  bytes); the per-class vector index answers the EXACT cosine kNN via
  `findNearest(Class, float[] query, k, tx)` — the hits ranked by the
  similarity, the dimension guard refuses the wrong-length queries by name.
  THE MODEL-AGNOSTIC CONTRACT: the engine never computes the embeddings —
  the vector comes from your model. The measured latency: ~9 ms per query
  at 1k vectors, ~64 ms at 10k (256 dims). The MCP tool
  `memory_search_semantic` + the sidecar `/vector` route. The honest
  boundary: the approximate-index round (HNSW) = the future increment for
  the million scale.

- **The sidecar admission control + the idempotency (2.3.0/85, from the
  external load test)**: the request queue is BOUNDED now (the cap 100, the
  `xdstorage.sidecar.queue-cap` property); the saturated server answers
  **503 + Retry-After** honestly instead of queueing silently (the external
  test measured the max latency 51 s at 32 clients and 148 writes committed
  AFTER their clients gave up — the retries created the twins). The
  `Idempotency-Key` header on `POST /write` makes the retry safe: the same
  key = the same stored answer, the acknowledged write executes exactly
  once (the replay = the `Idempotent-Replay: true` header, the
  byte-identical body; the failed attempt stores nothing). The window
  endpoints (`/range`, `/recent`) walk the id index instead of exporting
  the whole class. The error answers never leak the Java internals: the
  message-less exceptions render the honest generic text (the detail in the
  server log); the empty body answers the named refusal. Pins 2/0.

- **The FTS delta segment (2.3.0/74-L2, the write-amplification cure)**: the
  per-record FTS write now lands in a small DELTA segment (kilobytes) instead
  of rewriting the whole term catalogue (31.6 MB at 78k records — the
  external load test measured 16→165 ms per save, 58→6 ops/s). The search
  reads the merged view `(base − tombstones) ∪ delta`; the retraction of the
  base postings = the tombstones applied once at the FOLD (every 500 records
  by default) — one big write amortized over many records. The folds are
  crash-safe both ways (the collector dedups the torn fold's duplicates).
  `fts-rebuild` after the upgrade is NOT required. The measured write cost:
  flat ×1.45 over 400 records (the linear world was ×10 at scale). The
  exited-class strip now persists through the nearest write operation (a
  read transaction never commits — the old defer-to-next-save never fired
  under the delta regime).

- **The paragraph image field (the KB model, the real-base proof)**:
  `DocumentParagraphEntry` gains `@XdStorageBlob byte[] image` + `imageMime` —
  one illustration per paragraph. THE REAL-BASE TEST (the apocalipsis KB):
  the Rider-Waite-Smith 1910 deck (78 cards, the Wikimedia Commons, the JPEG
  thumbs) and the Elder Futhark 24 (the gold-on-dark render) loaded as the
  gallery documents — one paragraph per card/rune, the bytes in the
  content-addressed side files, the records carry the hashes; then 86 tarot
  combination pairs (the threats, the success, the love, the money — the pair
  image composited on one canvas) + 20 rune combinations. The cold stop/restart
  cycle verified byte-exact, `verify()` = OK with zero blob findings, the FTS
  finds the galleries from the cold open. 188 blobs / ~33 MB, the records
  grew ~1 MB (the hashes only).

- **The blob foundation (2.3.0/82, the owner's directive: «хранилка умеет
  blob и картинки»)**: the `@XdStorageBlob(mimeType, lazy)` annotation on a
  `byte[]` field routes the bytes into a content-addressed side file
  (`blobs/<sha256[:2]>/<rest>`); the record YAML carries the bare SHA-256
  hash — the record file stays human-readable (a 64-char ref, not the byte
  wall), the dedup is free (the same screenshot in ten records = one file),
  the load materializes the bytes back eagerly (the cold reopen verified
  byte-exact). The 10 MB cap per blob (the bigger files = the file system's
  territory). The commit-journal replay carries the blob store — the replayed
  blob records re-materialize and the re-save re-writes the side file (the
  dedup no-op self-heals). The blob-less read contexts (the raw probes, the
  storage-neutral tools) degrade to the honest null field + the WARN instead
  of the «unreadable base file» refusal. The integrity loop closed:
  `verify(folder)` audits the blob layer (the corrupt content = the CORRUPT
  finding, the missing referenced file = CORRUPT, the orphan = the sweep
  warning), `sweepBlobs(folder)` deletes the orphans. **The lazy mode**
  (the explicit contract): `@XdStorageBlob(lazy = true)` loads the field
  `null` and remembers the hash — `materializeBlobs(instance)` fills the
  bytes on demand (repeatable, clone-safe via the (class, id) registry;
  an update() of an unloaded lazy field drops its reference — materialise
  first). Pins: the store 3/0 + the engine integration 3/0 + the verify
  layer 1/0 + the lazy 1/0. The first numbers:
  50×200KB — the folder −25% vs base64-in-YAML, the dedup ×29 (the same
  image in 50 records = one file), the save ×8 slower (the honest trade:
  the per-record file create + the hash — see BENCHMARKS-HISTORY).

- **The agent-UX wave (2.3.0/78, the real user's report)**: `memory_read`
  gains the paragraph paging (`paragraph_from`/`paragraph_limit` — the
  window with the totals and the honest `paragraphsTruncated` marker) and
  carries `bodyChars` (the whole-document size); the FTS cards carry
  `bodyChars` too — the context budget signal before the read (the user's
  longest note = 346K chars); `memory_write` sets `created`/`updated`;
  `memory_tags` on an EMPTY base answers the honest hint instead of the
  trust-gate refusal.

- **The FTS write-cost ladder (2.3.0/74, from the first real external user's
  report)**: the batch amortization — the catalogue persists through the
  caller's transaction, so N FTS saves in ONE transaction write it ONCE at the
  commit (the measured ~8× on the batched import; the pin holds the
  completeness and the rollback-clean contracts); the indexed-prefix policy —
  `@XdStorageFullTextSearchField(maxChars=N)` indexes only the field's first N
  characters for the long-body classes, `fullTextStatus` names the truncated
  fields and the hits mark `indexedPartial=true` when the document text
  exceeded the prefix. The catalogue-scaling design round (the delta segment)
  = the follow-up.

- **The full-text search engine (2.3.0/47, 55)**: the word-family search over the
  human-readable records — the root catalogue («пословесно»: the root → the
  cognate forms) with rebuildable postings derived from the records themselves;
  the ranked knowledge-card answers (`id + slug + the matched word forms with
  counts + tags + the matched sentences ≤5` — the body never rides the hit); the
  Damerau-Levenshtein fuzzy with the length tiers; the BM25 query-time ranking
  with the per-field attribution (all query-time over the catalogue — no index
  changes); the typo scan = the BK-tree pruned walk over the catalogue roots
  (67 follow-up — the O(roots) brute-force retired); the CLI twins (`shell ft`,
  `MCP storage_fulltext_search`) with the per-index scope (2.3.0/58).
- **The 2.3.0 tools wave**: `import-data <folder> <out> --batch=N` (the bulk
  import with the batch commits), `fts-rebuild <folder>` (the bulk re-embed +
  the atomic re-index), `mcp-ping` (the stdio handshake probe), `data-diff
  <a> <b> [--md]` (2.3.0/15 above), the CLI headers + the inspect parity
  (2.3.0/11 above).
- **The machine-object policy (2.3.0/53)**: `@XdStorageMachineObject` — the
  engine-machinery skip for the internal graphs; the B-tree round measured the
  marking ×5–7 on the machinery-heavy shapes (BENCHMARKS § machine-object).
- **The JOURNAL durable-writes mode (2.3.0/54)**: the per-commit journal barrier
  (~1 fsync/commit) between the OFF default (the page cache — process-crash-safe
  only, no power-loss protection) and the FULL mode (the fsync per written file,
  ~95× write cost).

- **The KB program (2.3.0/49, 58–63)**: the knowledge-base domain model
  (`io.github.xdstorage.model` — the documents with the paragraphs, the tasks
  with the acceptance checklists, the link graph, the projects/skills), the
  live-base migration (the two-folder route), the memory_* MCP retarget with
  the four gated verbs (write/update/link_add/acceptance), the sidecar KB
  routes, the shell KB commands, the in-base kb-playbook, the FTS index-scope
  (`find(cl, indexName, …)`), the bare-JRE build guarantee + the CI job,
  docs/DEPLOYMENT.md, the search mirrors (the one-pointer body search).

- **`data-diff <a> <b> [--md]`** (2.3.0/15): the data-level diff of two storage
  folders — the records per class by id, `+/−/~` kinds, the FIELD granularity on
  the changed (`was` → `now`), the console + markdown printers, the exit contract
  0 identical / 1 differences / 2 usage / 3 cannot-read. The capability unique to
  the human-readable-record engine (the binary blobs do not diff by field): the
  backup-vs-live audits, the pre/post-migration verification, the script forensics.

- **The tools-cli ergonomics** (2.3.0/11 TOOLSERG): the version + storage
  headers on every command (`tools: X, engine: Y` + `storage: <path>`; human
  = stdout, `--json` = stderr, `--print-path` forces stdout); the inspect
  parity summary (the per-class `parity` field — the TME9 index-miss
  self-reports, the verdict `PARITY MISMATCH` + the exit 1); the schema-diff
  `--json` forwarding fix; the false RECORDS-GONE finding on the FTS
  catalogue fixed (the `XdStorage*` namespace exemption).

- **The agent access complex** (2.3.0/13 AGENTSIDECAR + 26 MCPGATE + 27 AGENTWRITE +
  28 MULTIREAD): the base becomes a TOOL for the agent ecosystems without Java at the
  caller's side. `xdstorage sidecar <folder> [--port N] [--bind ADDR] [--write]` — the
  read-only HTTP (health/model/inspect/query/export; the records render shallow and
  token-cheap) with the gated `POST /write` behind `--write`; `xdstorage mcp <folder>
  [--write]` — the Model Context Protocol server over stdio (initialize/tools-list/
  tools-call; `storage_write` present only behind `--write`). The writes = the GATED
  CRUD on the declared classes (save/update/delete, one transaction per operation, the
  scalar fields through the engine — the indexes, the FK trees and the journal stay
  maintained; the audit line to stderr). The sidecar binds the LOOPBACK by default
  (`--bind` names the address). MULTIREAD: the sidecar/the MCP default to the READ-ONLY
  MOUNT — no writer seat: the owner's application keeps working beside the agents; the
  mutations refuse; the mount serves the committed snapshot as of the open. The full
  guide: [docs/AGENT-ACCESS-GUIDE.md](docs/AGENT-ACCESS-GUIDE.md) (the setup, the
  endpoints, the tools, the seat/mount semantics, the boundaries: the indexed queries
  beside a live writer stay the open cross-process round). The engine gains ONE flag:
  `XdStorageConfig.readOnlyMount(true)` (the no-seat mount; the mutations refuse) —
  the single-writer contract stands.
- **The knowledge-read family for the agents (MEMORY-MCP)**: the MCP server gains the
  SEVEN read-only `memory_*` tools — `memory_tags` (the orientation map: the tags with
  the record counts, `min_count` filters the noise), `memory_search` (by the ANY-of
  tags and/or the free text over the chosen `fields`, with the `limit` — the scan runs
  server-side, the answer is small), `memory_read` (the whole note by slug or by id —
  no slug lookup, no export scan), `memory_recent`, `memory_tasks` (the indexed
  status/train seeks; no arguments = the OPEN working set), `memory_links` (the
  forward links and THE BACKLINKS via `dir=to`), `memory_by_id_range` (the id window —
  the overview slice). The same ops serve the sidecar's HTTP (`/search`, `/read?id`,
  `/range`, `/recent`, `min_count` on `/tags`) — one ops engine, two surfaces. The
  answers carry the recommendation hints (a zero-hit search points at `memory_tags`,
  a read miss points at `memory_search`), and the tool descriptions carry the routing
  guidance — the agent never needs to grep the data YAML files or to pull the
  full-class export for a single-record question. The tools are present WITHOUT
  `--write` (the reads serve over the read-only mount; the writes stay only behind the
  gated `POST /write`).
- **The mount's deferred scan** (2.3.0/31 IDXCONC, the policy leg): when a search on
  the read-only mount hits an index tree that needs maintenance (a torn tree, an enum
  tree laid out by an older engine), the mount no longer performs the in-place heal —
  the rebuild writes tree files beside the live writer (the trees sit outside the
  atomic-write family). The query answers by the honest class scan instead, with the
  deferred plan named in the log; the primary-equality queries serve directly, the
  plans the scan cannot carry (the ranges, the shaping, the child criteria) refuse
  loudly naming the deferred plan, and the broken data still refuses as before. The
  heal belongs to the writer at its next open; the writer's heal path is unchanged.
- **The interactive storage shell** (2.3.0/14 DBSHELL + 2.3.0/25 SHELLQL): `xdstorage-tools`
  gains `shell [<folder>] [--write]` — one session over one open storage. The commands:
  open/close/status, classes/schema (off MODEL.yaml, no classpath), find/get/count/export,
  verify/backup in-session, edit behind `--write` (the scalar fields through the engine —
  the indexes, the FK trees and the journal stay maintained). Read-only by default.
  The ergonomics round (25): the `use <Class>` session context (the bare `f`/`g`/`c`),
  the command short forms, and the where-language — `field=value`, `!=`, `<`, `>`, `<=`,
  `>=`, `~` (the case-insensitive contains), joined by AND; the first indexed `=` seeks
  through the declared index's B-tree, the rest filters client-side, and every query
  prints its honest plan (`plan: seek … + N filter(s)` / `plan: FULL SCAN …`). The full
  guide: [docs/SHELL-GUIDE.md](docs/SHELL-GUIDE.md). The engine library untouched — the
  whole surface goes through the public API.
- **The enum range API with the explicit order contract** (2.3.0/01 ENUMRANGE, the
  2.3.0 tail of ENUMBOUNDS 73). A range over an enum-typed index field now serves
  with the order NAMED IN THE API: `XdStorageEnumRange.byName(from, to)` = the
  NAME-alphabetical bounded walk (the tree's own order — the fastest form; both
  bounds as two constants of one enum class or two name strings, one form per
  range), `.byOrdinal(from, to)` = the declaration-ordinal fetch-filter over the
  name-ordered walk (the scan-shaped plan, labeled honestly by `explain()`).
  The mixed bound forms, the cross-class bounds and the numeric bounds refuse at
  construction; the ambiguous plain-form bounds keep the 2.2.0 loud refusal — the
  message now names the API forms; the one-sided range bounds
  (`GT`/`GTE`/`LT`/`LTE` over an enum) keep refusing — no order form exists for
  them; the numeric bounds over an enum tree keep refusing (the genuinely foreign
  types). Pinned by `XdStorageEnumRangeTest` (8 cells, red-before) and the runner
  (`SearchGuideExamplesTest.enumRangeExplicitOrdersServe`); the guide:
  SEARCH-GUIDE §4's enum row + §6 (the runner blocks verbatim).
- **The range/IN operators through the child join** (2.3.0/02 CHILDRANGE, the
  2.3.0 tail of CHILDGAPS 76). The child criterion's operator set expands from
  {`EQUALS`} to {`EQUALS`, `IN`, `GT`, `GTE`, `LT`, `LTE`, `BETWEEN`} — evaluated
  as the per-record filters over the flattened copies (there is no child-side
  tree; `explain()` labels the plan honestly: «child filter over the flattened
  copies — the scan, not a walk»). The contracts mirror the primary range family
  exactly: a null copy never passes, a null bound and a foreign-type pair fail
  loudly, both `BETWEEN` ends inclusive, `IN` = the ladder membership over a
  Collection/array; an enum pair orders by name (the copies' stored shape — the
  TME9 law; `byOrdinal` is the primary-path feature). The `EQUALS` ladder and the
  76 declaration gates are untouched; the child criterion gained a human
  `toString()` (the no-@hash explain contract). Pinned by `XdStorageChildRangeTest`
  (7 cells, red-before) and the runner
  (`SearchGuideExamplesTest.childRangeThroughJoinServes`); the guide:
  SEARCH-GUIDE §5.2 + §4's child row.

- **The unique-index flag** (2.3.0/12 A-4): `@XdStorageObjectSearchIndex(...,
  unique = true)` vetoes the duplicate by the index's FIRST field at the write
  side — the named checked refusal («the unique index 'by_name' already holds
  'alpha' (record 4)»), the same-record update exempt (the own id), the delete
  frees the key, the null keys multiply (the SQL-standard semantics — the nulls
  are not indexed), the same-transaction duplicate refuses through the staged
  seek, and the index resource's write lock serializes the parallel savers (the
  post-commit holder is visible to the next save's seek). The flag lands in
  `MODEL.yaml` (the `unique: true` row) — the agent-readable inventory. Pinned by
  `XdStorageUniqueIndexTest` (7 cells, red-before); the guide: SEARCH-GUIDE §2.

- **The null-criterion search** (2.3.0/12 A-5): the standalone
  `XdStorageNullCriterion(field, inverted)` — **IS NULL** evaluates as the honest
  class scan (the null keys are not indexed — the index cannot see the rogues/
  interstellar; the `explain()` labels it `NULL_SCAN`), **IS NOT NULL** over a
  declared index field evaluates as the full index walk (the explain marks the
  walk); the undeclared-field directions scan honestly; the child join gains
  `IS_NULL`/`IS_NOT_NULL` (the absent copies ARE the null — the records without
  the child answer IS NULL); the unknown field refuses naming the class and the
  field; the mixed query form refuses loudly (the null scan = a dedicated plan).
  The honest null: `null` to `null`, never a string form. FOUND DURING THE ROUND:
  the primary-field null keys sit in the tree — the `EQUALS(null)` seek answered
  the null records all along (the guide §7's "not in the index" is precise for
  the secondary fields; the §4 null row now states both halves). Pinned by
  `XdStorageNullCriterionTest` (6 cells, red-before) and the runner
  (`SearchGuideExamplesTest.nullCriterionScanAndWalkServe`); the guide: SEARCH-GUIDE
  §4's null row.

- **The deferred-index batch save** (2.3.0/12 A-6; the design = the IDXTORN 32
  appendix, the owner's go): `save(Collection, tx, deferIndexes=true)` — the
  records land data-only (the id index, the journal, the FK and the AutoSave
  cascade maintain as usual), the unique pre-checks run BEFORE the build (the
  in-batch duplicates and the committed holders veto the WHOLE batch — the
  recorded deferred-mode granularity), then the one-shot build lands with the
  per-index resource lock hoisted out of the loop; the indexes serve in the
  caller's transaction as soon as the call returns. LANDED measured: 1.13× on
  the 500-record/tx bulk (the honest attribution: the ≥2× ceiling needs the
  in-tx rebuild variant — the deep leg recorded in 32's appendix). Pinned by
  `XdStorageDeferredSaveTest` ×3 (red-before).

- **The commit journal self-recovery on garbage-after-EOF** (2.3.0/36 MCPWRITE): a
  kill mid-journal-append no longer strands the base. The recovery semantics (the
  evolved contract, the automation of the live incident's manual surgery): a torn
  tail (no sentinel after the damage) is discarded with the exact serials lost; a
  record-body damage inside a CLOSED batch skips the WHOLE batch with a loud WARN
  naming the loss, and the LATER batches replay; the residual middle stacks (the
  multi-generation garbage the batch-level recovery cannot classify) self-heal by
  the descending sentinel-prefix scan — the journal is truncated to the last clean
  prefix and rewritten, so the next open is clean. Only a batch disagreeing with
  its own trailer, and a journal with no clean prefix at all, still refuse. The
  REAL incident journal (14 torn generations) is committed as the test fixture —
  it opens and replays. LANDED WITH ITS MORNING FIX: the resync primitive reported
  the skipped-line count at end-of-file instead of the promised «no sentinel found»
  (the true torn tail was masked as a skipped batch and mis-accounted), and the
  interim forward-serial verdict refused the skip-and-continue flow the evolved
  semantics call for (a first-batch damage left the base closed). Pinned by the
  WAL suite (16 cells: the trailers, the torn tails, the skip-and-continue, the
  self-heal), the real torn-journal fixture, and the real-crash-folder twin
  (the id-index journal's damaged first batch: the batch is skipped whole, its
  own record is lost from the id index, the neighbours serve, the base opens).

### Changed

- **`storage_export` / `GET /export` are OFF on the agent surfaces** (MEMORY-MCP): the
  full-class dump flooded the agent context (355+ records for one question). The MCP
  server no longer lists the tool (the call refuses honestly), the sidecar endpoint
  answers `403` naming the cheap family (`/search` `/read` `/range` `/recent` `/tags`),
  and the web chat harness lost its last per-call full-export use. The operator
  re-enables the dump for the audits with `--allow-export` on the sidecar; `export-data`
  (the CLI) is unchanged. The memory family's answers carry the recommendations, so an
  agent never needs the dump.

### Fixed

- **The read-only mount writes nothing (2.3.0/77, the real user's report)**:
  the first open after the writer closes used to persist the recovery — the
  coordinator-journal compaction (tx-commit.yaml), the v2 fold
  (tx-journal-v2.log), the marker creation, the orphan sweep and the
  per-resource checkpoint/settlement — so two concurrent read-only mounts
  could race the same journals. Variant A: the mount's recovery = the
  IN-MEMORY classification; every first-open write = the first WRITER open's
  work. The pin: the writer's journals byte-identical through the mounts.
- **The exact matches outrank the fuzzy ones (2.3.0/76, the real user's
  report)**: at the same matched-word count the BM25 idf favored the RARE
  fuzzy root — the query «рукой» ranked the note with «щукой» (the Damerau
  neighbor) above the note carrying the exact word. The rank now places the
  exact hits before the fuzzy at every tier. The Russian stem-family tears
  (the «-ой» instrumental, the «файл/файлы» split, the short stems) = the
  in-house Snowball stemmer round (2.3.0/79, no external dependency).
- **The FTS posting-key collision + the exited-class shells + the multi-word
  memory search** (2.3.0/73): the catalogue leaf keyed its postings by the
  BARE id while the id spaces are per-class — the two classes' documents with
  the equal id silently replaced each other's posting on the shared roots;
  the postings now key by the composite `class#id` (the write, the reader,
  both retractions; the legacy bare keys resolve until `fts-rebuild`). The
  classes that lost their FTS fields (the searchable text moved to the
  owner/mirror class) no longer answer the shell cards: the load-at-open
  strips their stale postings and the class-scoped find answers the honest
  zero. The memory_search multi-word text matches as the word-level AND over
  the fields (the answer names the mode) — the phrase-shaped zero is gone.
- **The ID-allocator collision wall** (2.3.0/47): the import-restored bases held
  the ids occupied without the Hi-Lo bookkeeping — the auto-id hit the
  forever-collision; now the counter self-heals (the head-scan, the load-probe,
  the prefetch-before-increment, the density contract) and the auto-id save
  retries on the collision families.
- **The wrapper-FQCN postings** (2.3.0/47): the before-image `load()` answered
  the generated wrapper, the FTS postings named the wrapper class, and the
  resolve/status silently dropped the hits while `fts-rebuild` destroyed the
  index (412→0); fixed via the entity-class resolution + the atomic re-index.
- **The catalogue hardening (2.3.0/47)**: the (class,id) record identity over
  the path-string ids, the static-init NPE in the analyzer, the plain postings
  — the seven-defect sweep of the revived word-family engine.
- **The missing-entity-class read error names the class, not the database**
  ([33](docs/tasks/2.3.0/33-read-error-ux.md) READERR): a read of a base whose
  declared entity class is not on the caller's classpath used to die with
  «invalid state of database: error by reading resource …» — the
  corruption-looking message that sent three debugging rounds in the wrong
  direction. The read now raises `XdStorageClasspathException` naming the class
  and the remedy («open with the application's entity classes on the classpath»);
  the genuine corruption keeps its «invalid state» message (the distinction is
  pinned). The named subtype passes through the EXSURF wrap as-is.

## [2.2.1] — 2026-12-08

### Fixed

- **The old enum-index folders heal in place at the first search** (2.3.0/08 TME10–12).
  A folder whose enum search index was laid out by a pre-2.2.0-RC engine (the keys in the
  enum's declaration order) served WRONG single-status answers under the fixed engine
  (EQUALS(DONE) = 0 of 143 on the measured folder; 96% of the records write-locked) while
  verify() and the inspection said OK. The engine now DETECTS the misordered layout at the
  first use of the index (a per-leaf sortedness check against the serving comparator — the
  misorder betrays itself inside every leaf), WARNS loudly, and the FIRST find through the
  index REBUILDS it from the records in place (the SEARCHREBUILD machinery: the record ids
  and timestamps untouched, the heal durable across the reopen). The write path does not
  route: a write to an unreachable record refuses with the application's guidance until a
  status search heals the folder. Pinned red-before by TmeGoldenRebuildPinTest (5/5 red on
  the unrouted engine, the filed numbers) on the golden folder
  (examples/task-manager/src/test/resources/tme9-golden — its pins flipped to the healed
  answers, the README notes the retirement day came). UPGRADE NOTE: every folder with an
  enum-indexed field written before 2.2.0-RC MUST be migrated — the first search through
  each enum index heals it in place, or re-populate the folder.
- **The inspection compares the counters now** (2.3.0/08 E12-a): a class whose records are
  fewer than its index entries (data/<Class> removed while the indexes remain) is a
  RECORDS GONE finding with the verdict upgraded past OK — the report held both numbers
  and never compared them. Pinned by XdStorageRecordsGoneLoudPinTest.

### Known limitation (open)

- **2.3.0/08 E12-b**: the search over a folder whose data directory was removed STILL
  ANSWERS the records (measured: EQUALS = 2 of 3 with data/<Class> fully gone) — a serving
  mechanism survives the data-file deletion and is undiagnosed; the loud-fail wiring is in
  place, the pin disabled with the task reference until the mechanism round lands.

- **First-committer-wins now holds on every read way, update and delete** (2.3.0/09
  MVCCFCW; the independent load suite PR #198 + the PR #199/#200 review). The read
  evidence was the wall-clock moment of the read, but a SNAPSHOT reader is served
  `prevObject` — the version before a foreign commit that happened between the reader's
  snapshot and the read; both conflict gates (the staging + the commit-time
  revalidation) compared the stamp against the foreign commit and passed the stale
  write: a loser's committed-looking write silently discarded the winner's commit on
  all 15 «read way × storage policy» cells. The read stamp now matches the SERVED
  version (`readEvidenceStampFor`: `commitTimeNano − 1` for a served previous version;
  the read moment when no commit has happened — a foreign staged-and-aborted stage
  causes no false conflict). The write evidence belongs to the data the instance
  carries: the re-read ways that hand back an unrefreshed memoized instance (by id,
  the class/predicate scans, the search, the watch) preserve the earliest read
  evidence — a re-read never re-arms a stale write; the re-hydrating ways
  (by-reference, SINGLE's scan/predicate) refresh the data and let the derived write
  compose. The delete is id-addressed and refuses on the earliest read. The
  transaction's birth evidence is identity-keyed (the generated entities delegate
  hashCode to mutable state) and dies with the transaction (a strong-ref leak fixed).
  Pinned red-before by `XdStorageMvccFirstCommitterWinsPinTest` (30 cells),
  `XdStorageReadCommittedRereadEvidencePinTest` (27 cells: the refused matrix, the
  re-hydration facts, the delete form, the SNAPSHOT twins),
  `XdStorageNoFalseConflictPinTest` (9) and `XdStorageReadEvidenceStampTest` (5);
  the review probes `XdStorageReviewProbeTest` (26 cells) green. KNOWN LIMITS (separate
  tasks): a SNAPSHOT reader whose snapshot predates TWO commits of one record is served
  the middle version (a torn snapshot, F1) and a stale parent list may list a child a
  foreign commit deleted (F4) — the single-`prevObject` read view; both cells disabled
  with the task reference in the load suite.
- **A rolled-back stage no longer hides a live record from an older snapshot reader**
  (the same task; the first CI run of the fix triaged): `rollback()` nulled the record's
  `prevObject`, and a SNAPSHOT reader whose snapshot predates the record's last commit
  resolves through exactly that field — under load contention such a reader saw a LIVE
  record as missing ("account acc-NN is missing"; READ_COMMITTED unaffected — its
  snapshot gate is off). The rollback now leaves `prevObject` pointing at the restored
  committed state, the same post-commit convention as commit(). Pinned red-before 2/2
  by `XdStorageRollbackPrevObjectPinTest`.

## [2.2.0] — 2026-12-07

**The release-notes disclosures**: the open flake watch = `BTreeResourceCacheIntegrationTest.testIntegration_HeavyParallelLoad_NoDeadlocksOrTimeouts` (the lock-contention backpressure under 15-worker load, no corruption; green ×3 in the 2.1.0 RC; tracked in [FLAKY.md](docs/history/FLAKY.md)). The upgrade note for the enum-indexed folders built by the pre-TME9 engines: the on-disk index layout of that generation stays misordered — re-populate the folder or rebuild the index (the details in docs/tasks/2.3.0/07, the RC fork recorded). The on-disk format generation is unchanged (v3 — no migration needed from 2.1.x).

### Added

- **The task-manager example is an application now** (TMEXAMPLE,
  [2.3.0/05](docs/tasks/2.3.0/05-task-manager-example.md)) — `examples/task-manager`: one
  command per process with text or one JSON document (the exit status and the error code,
  `schema` as the machine-readable contract, `inspect` and `recipe` without the lock), a
  shell that reads a batch, a Swing window; every change one transaction; the wrappers
  generated at build time, no `gencode/` at run time. 185 tests on the real engine, among
  them a soak of 16 seeds × 250 commands over a folder reopened after every command. The
  build produced eight findings about the engine 2.2.0 — a search index that fails ordinary
  transactions by the state of the storage, the aftermath of a commit veto that survives a
  same-JVM reopen, a rolled-back update that leaves the open instance without its index
  entry — filed in the task with their shapes; none is fixed in the engine here.
- **The agent adoption guide ships with the distribution** (AGENTS-GUIDE,
  [58](docs/tasks/2.2.0/58-agents-guide.md)) — `docs/AGENTS-GUIDE.md`: the
  tools/JSON/recipes distillation for an AI agent (or its operator) adopting
  XdStorage as the local memory store; every command line a runnable string, every
  exit code the pinned contract, the claims cross-checked against the pins.
- **The search engine guide ships with the distribution** (SRCHGUIDE,
  [72](docs/tasks/2.2.0/72-search-guide.md)) — `docs/SEARCH-GUIDE.md`: the mental
  model (the B+tree pair per index, the flattened child copies), the query reference,
  the type × criteria matrix, the child-search join, the enum semantics, the MVCC
  posture, the lifecycle recipes and the FK-vs-join disambiguation; every code
  example runs in the suite (`SearchGuideExamplesTest`) — the guide cannot drift
  silently.
- **The YAML emitter indent cache** (WRITEATTR, [64](docs/tasks/2.2.0/64-write-serialization-attribution.md)) — the emitter's per-level indent loop (`writer.append("  ")` per level per line) = 11.2% of the fk_on cascadeSave CPU (the write-path sub-leaf attribution: the stack-level exclusive decomposition of the 1310 samples). The cached per-level indent strings (the lazy-growing list) replace the loop with one append per line. **Measured: cascadeSave children=10 fk_on +58%** (111.4 → 176.3 ops/s); the yaml golden fixtures byte-stable. The scalar escape fast-path rides the same sitting (the scan-before-replace: the apostrophe-free strings concatenate directly — within the measured noise, kept for the pattern).
- **A type-mismatched search no longer crashes with the NPE** (IDXPT 39 stream B,
  [39](docs/tasks/2.2.0/39-multi-index-point-search.md)) — a search criterion whose
  value type mismatches the stored index values (a numeric bound over a string field,
  or vice versa) reaches the mixed-key compare's string fallback, which renders the
  seek template via the key's `toString()` — and the key's `objectId` is `null` on
  every seek template by construction. The toString null-guard (`String.valueOf`)
  makes the fallback compare stably; the seek answers honestly (typically empty for
  the incomparable values) instead of the NPE. The range hydration probe recorded:
  the per-object layout's range cost = the per-record file I/O (the batch
  hydration inapplicable; FP-9 the lever); the positioning descent = the 2.3.0
  scaling improvement (the defer recommendation). Pinned by
  `XdStorageMixedTypeSeekPinTest` ×3.
- **The infra-record visibility wait is event-driven** (VISBUDGET,
  [31](docs/tasks/2.2.0/31-visibility-budget-redesign.md)) — the waiter parked on the
  record's monitor wakes on the owner's commit/rollback (the notification; the 5 ms
  poll-spin is gone); the timed slice = the owner-crash fallback; the budget = the
  `visibilityWaitBudgetMs` config knob (0 = the caller's transaction timeout, the
  default). The fallback policy unchanged (the budget expiry = the «serving absent»
  WARN). Pinned by `XdStorageVisibilityNotificationPinTest`.
- **The live-folder inspection carries the journal-committed records**
  (MULTIAGENT, [59](docs/tasks/2.2.0/59-multi-agent-concurrency.md)) — the inspect used
  to answer «records: 0» on a LIVE folder whose whole written state sat in the commit
  journals (the bases not checkpointed yet): the wrongest possible answer for the
  memory-store agent. The inspection now reports `journalRecords` (the replay-net
  estimate read from the journals' own texts: the distinct UPSERT ids minus the DELETE
  ids) and `estimatedRecords` = the base + the journal; `records` keeps its pinned
  base-files meaning; the `IN USE` honesty rides along. Pinned by
  `XdStorageAgentLiveCountsPinTest`.
- **The agent adoption walkthrough is runnable end-to-end** (AGELIFE,
  [57](docs/tasks/2.2.0/57-agent-lifecycle-it.md)) — one fail-fast script
  (`scripts/agent-lifecycle.sh`, VOL=small|large) that walks the whole path: build
  everything from source → author the entities → create the storage → write a
  1,440-record nested universe → generate the wrappers → drive all the CLI commands
  through the shaded jar → the adverse checks (a REAL shape change regenerates the
  stale wrapper; the trust gate's postures incl. the loud named refusal of an
  injected `com.attacker.Evil`). Nothing downloads from Central — the build-from-source
  proof is part of the scenario. The walkthrough surfaced two engine defects — both
  FIXED in this train (see §Fixed above); its asserts are strict (a verify warning on
  the healthy folder, or a strict-read refusal of the app's own classes, is a
  regression). A third finding is filed with the disposition pending: the self-typed
  `@XdStorageAutoSave` collection breaks the on-demand wrapper generation (the loud
  write failure; see the task file).

- **The tools artifacts ship on Maven Central alongside the library** — the operations
  CLI (`io.github.xdstorage:xdstorage-tools`, a self-contained shaded `java -jar`) and
  the build-time wrapper generator (`io.github.xdstorage:xdstorage-codegen-maven-plugin`);
  the release pipeline builds, signs and deploys both from the standalone `tools/` modules,
  the tag sanity check covers their versions, and the CI gate builds/tests them on every
  push.

- **The search-index journal durability contract (SRCHJNL,
  [48](docs/tasks/2.2.0/48-search-index-journal-durability.md))** — the search-index
  journal never synced in any mode (the lossy window = the file's whole life); it now
  honors `durableWrites` like the main journals (the flush+fsync on the durable path;
  the measured price ≈ 5.5 ms per append on the explicit opt-in shape; the defaults
  unchanged). **THE LATENT DEFECT FOUND AND FIXED**: the journal's sentinel token was
  built with `isSentinel=false` — the recovery replay returned 0 records BY
  CONSTRUCTION since the journal landed (found by the durability pins).
- **The INDEX-resource recovery findings (IDXREC,
  [55](docs/tasks/2.2.0/55-index-resource-recovery.md))** — the recovery matrix
  recorded: the while-open power-loss shape (the journals-only copy) was ALREADY
  covered by the index-journal replay (the regression guard pinned); **THE REAL GAP =
  the checkpointed torn index base + the checkpoint-emptied journal** — the boundary
  corruption parses as a silent EMPTY index (the records vanish without a refusal),
  the mid-sentinel corruption refuses loudly. **THE REBUILD LANDED (2026-12-04, the
  maintainer's word)**: the torn id-index base with nothing to replay now REBUILDS
  from the data fragments (each fragment read through the engine's own data-resource
  machinery — the data side's own recovery applies first; a destroyed data side
  refuses loudly, cause-chained; the rebuilt entries journal like any index write —
  durable across the reopen). A class that never held records rebuilds to the healthy
  empty index (the old contract refused that cell loudly, wrongly). The search trees
  stay the loud family (derivable, but the tree rebuild = the filed follow-up).
  Pinned by `XdStorageIndexRecoveryGapPinTest` ×5 (red-before: the loud refusal).
- **The agent memory-store surface (`XdAgentStore` + `xdstorage-tools`**
  ([18](docs/tasks/2.2.0/18-agent-integration-surface.md),
  [16](docs/tasks/2.2.0/16-tools-cli.md)) — the read-only folder inspection
  (`inspect`: the per-class counts, the format marker, the findings — no engine open,
  no locks, no writes; the folder stays byte-identical), the dependency-free JSON
  form (`toJson/fromJson`; the shape pinned by the golden fixtures), the recovery
  recipe (`recipe`: every verify finding mapped to the concrete steps), and the
  operations CLI (`xdstorage-tools`: verify/inspect/export-json/backup/recipe,
  `--json`, the exit codes 0/1/2). The positioning: XdStorage as the memory/state
  store for AI agents — the readable YAML records, git-committable (a plain `cp -r`
  copy is self-contained since 2.2.0), the honest boundaries (not a vector store, no
  SQL). The core interfaces (IXdStorage / IXdFileStorage) are untouched — the agent
  surface composes the public entries from its own namespace
  (`io.github.xdstorage.agent` + `tools/xdstorage-tools`).
- **The trust boundary on the open path**
  ([37](docs/tasks/2.2.0/37-data-folder-trust-boundary.md)) — the entity resolution
  resolves the OPENED FOLDER's declared classes only; a foreign class name in a data
  file refuses LOUDLY, naming the class (previously: any classpath-present class was
  instantiated silently — the external evaluation's finding). The escape hatch for the
  deliberate foreign-folder reads: `XdStorageConfig.builder().allowForeignClasses(true)`.
  The read-only agent inspection instantiates nothing and needs no gate.
- **The recovery recipe automation**
  ([19](docs/tasks/2.2.0/19-recovery-recipe-automation.md)) — `recipe <folder>` maps
  every verify finding to the concrete recovery steps (the task-23 matrix classes;
  the backup-first step). The destructive `--execute` automation = the documented
  follow-up.
- **`cacheRecordsCap`: the record-cache eviction skeleton** ([05](docs/tasks/2.2.0/05-w4d-memory-train.md),
  W-4d step 1) — a per-data-resource cap over the record cache; the default 0 = no
  eviction (today's behavior). The eviction samples the least-recently-accessed records
  and removes only those WITHOUT a transaction's staged state (the locked records are
  pinned; the B+tree infrastructure caches are never capped); an evicted record's body
  stays durable in the resource's base+journal pair. The disk-anchored reload (the
  eviction's second half) has landed: a read that misses an evicted record re-anchors
  to the resource's base+journal through the same idempotent open machinery, and the
  retention contract drops the resource's cache contour on its LAST transaction release
  (the next transaction re-prepares from disk; the resource object stays registered).
  Pinned by the seed-model equivalence property (the capped arm answers identically to
  the uncapped one) and the retention contract test; the flag stays OFF until the N50K
  probe measures and the maintainer decides the default.
- **`atomicCommits(true)`: the cross-resource commit marker — a crash during a commit
  leaves the transaction all-or-nothing** ([50](docs/tasks/2.2.0/50-commit-marker-cross-resource-atomicity.md),
  [the design](docs/analysis/COMMIT_ATOMICITY_DESIGN.md)). Phase 1 appends every touched
  resource's journal batch as <em>prepared</em>; ONE record is then appended to
  `tx-commit.yaml` at the folder root — the commit point, fsynced under `durableWrites`
  before the commit returns. Recovery applies a prepared batch only when its transaction
  is in the commit journal (skipped and counted otherwise — the transaction is lost whole,
  never half applied); batches written before 2.2.0 and compensation batches replay as
  before. Default OFF (byte-for-byte today's behavior; the soak-then-flip protocol). The
  commit journal compacts at open below the lowest serial still held by any resource
  journal; `verify()` reports it as `commit-journal`; `backupTo` carries it; the
  fail-point seam observer (`XdStorageCommitSeams`, engine-internal) pins the atomic
  seams — including a REAL process kill between two appends of one commit.
  **DISCLOSED DEFAULT CHANGE: `atomicCommits` flipped to ON (2026-11-30, the option-B
  soak — the flipped main's nightly ×3 is the validation; a marker-attributable red =
  the revert of the flip commit). Every commit now appends ONE small record to
  `<folder>/tx-commit.yaml`** — the folder gains a file kind (the older libraries
  ignore it and replay as before, no worse; `verify()` reports it; `backupTo` carries
  it).
- **The wrapper classes can be generated while the application is built — run on a JRE,
  from a read-only working directory** ([08](docs/tasks/2.2.0/08-fp3-jre-aot.md), FP-3).
  `xdstorage-codegen-maven-plugin` (`generate-wrappers`, bound to `process-classes`; the
  standalone module `tools/xdstorage-codegen-maven-plugin`) and the command-line
  `io.github.xdstorage.tools.GenerateWrappers` write three wrappers per entity class into
  the application's own classes with a manifest — the engine's own entity classes included
  — and the engine takes them from there: no compiler, no `./gencode`. A build-time wrapper
  is accepted only for the class as it is loaded (a fingerprint of the class and the engine
  version, checked when the wrapper is taken); a stale one is compiled over on a JDK and
  named on a JRE. The quickstart runs the whole story without Docker (`run-on-jre.sh`: 39
  wrappers inside the jar, a jlink image without the compiler, `QUICKSTART-OK` from a
  read-only working directory and inside a sandbox whose whole root is read-only) and
  packages it in a `Dockerfile`. Measured, one variable (BENCHMARKS § Cold start): a
  process that saves and reads once takes 2.0× longer without build-time wrappers
  (491 → 246 ms) — the javac bill sits on the first *load*; the first save is unchanged.
- **The property-based testing estate** ([03](docs/tasks/2.2.0/03-property-based-tests.md)):
  7 jqwik classes / 13 properties over the engine invariants — CRUD round-trips ×3
  storage policies, B+Tree random operation sequences (the observable contract + the
  structural invariant walk per sequence), the journal replay equivalence (the
  copy-replay = the checkpoint = the direct path), the MVCC two-thread snapshot/FCW
  choreography, the container jungle (the nested lists/maps/arrays with null cells),
  the scalar matrix (BigDecimal scale-exact, Date, enum, Class, the honest nulls), the
  no-tx facade sweep (16 tx-bound methods), count ≡ load.size, the plan/exec
  agreement, the verify/reopen integrity net. The seed-model pattern: every case is a
  pure function of its integer seed (the failing seed reproduces exactly; jqwik
  shrinks). ~13 s in the quick-gate.
- **`explain` is tx-free by design, documented** — the one facade method that works
  without a transaction (the plan is static index metadata; GUIDE § Query plans +
  EMBEDDING), pinned by the property estate.
- **`IXdFileStorage.backupTo(Path)` — a backup that stands on its own**
  ([15](docs/tasks/2.2.0/15-backup-api.md)). Closes the storage and copies its folder to a new or
  empty directory, rewriting the record paths inside the copy to the copy's own location. A
  folder copied by hand keeps pointing at the original — opened elsewhere it answers with the
  original's files, or with `null` once the original is gone. The copy passes
  `XdStorageProvider.verify` and answers every query the source did with the original moved
  away; reopen the source to keep working. Pinned with four threads committing while the copy
  is taken: no transaction is cut in half.
- **`schema-diff` and `migrate` — two command-line tools for the operator**
  ([17](docs/tasks/2.2.0/17-migration-schema-diff.md)). `XdStorageSchemaDiff` compares the
  structure two folders store — or a folder's and the live classes — field by field and
  index by index, as text or `--json`; a folder that stores no structure has nothing to
  compare, and the tool says so instead of listing its classes as new. `XdStorageMigrate`
  brings a 1.x folder to the form this library opens by default: `*.json` files (XML under
  the 1.x name) are renamed to `*.xml` at any depth, every YAML file gets its end-of-file
  sentinel, and the result is opened with the default configuration and verified;
  `--dry-run` changes nothing. Both give their verdict as the exit status. EMBEDDING §
  Schema migration has the contracts.

### Changed

- **A runtime that can deliver no wrapper class refuses to open a storage — by name, at
  startup** ([08](docs/tasks/2.2.0/08-fp3-jre-aot.md)). Until 2.2.0 a JRE died in an unnamed
  `NoClassDefFoundError: javax/tools/…` at the first use of a class, and a read-only working
  directory went on with *dummy* wrappers behind one ERROR line (broken
  `equals`/`hashCode`). Now `newOrGetFileStorage` fails with `XdStorageRuntimeException`
  carrying the cause and the fix — "no pre-generated wrapper is on the classpath and this
  runtime has no Java compiler …", "the working directory is not writable …", "… it is
  STALE …" — before the storage folder is locked. The check compiles nothing, so a JDK
  without build-time wrappers works exactly as before; `./gencode` is created when a
  storage is opened (it is the runtime path's own precondition) instead of when the
  generator class is loaded, and never when the wrappers were generated at build time.
- **Supported platforms are stated by what has been run, and Windows joined CI**
  ([04](docs/tasks/2.2.0/04-os-dependent-paths.md)) — EMBEDDING § Supported platforms now
  separates tested (Linux x86_64, Temurin 17 and 21) from not tested (macOS; Java 8–11 as
  runtimes) and from *a CI leg exists* (Windows x86_64: the non-stress suite on
  `windows-latest`; its first run, 2026-11-27, failed in 25 tests and its second, on
  2026-11-28, in one — every cause in the tests themselves and fixed; the leg keeps
  reporting only until a run is green). The
  audit of 88 file, charset and lock sites found no OS-dependent code path in the engine;
  the one debug write that used the platform charset and a hard-coded `/tmp` now writes
  UTF-8 into the temp directory.

- **The default transaction timeout raised `3000` -> `15000` ms**
  (`defaultTransactionTimeoutMillis`, the no-arg `beginTransaction()`): the first
  transaction on a cold JVM pays the runtime wrapper-codegen (a javac invocation),
  which exceeded the old 3-second budget and produced timeout rollbacks on the very
  first save. The infra-visibility wait no longer caps at 3 s — it follows the
  transaction's own timeout. Disclosed config-default change; pass an explicit
  timeout to keep the old behavior.
- **Every commit-journal batch carries its commit serial and its transaction**
  ([06](docs/tasks/2.2.0/06-journal-wal-txid.md)) — one comment line before each sentinel
  (`# xdstorage-meta serial=17 tx=<id>`). Additive: the sentinel line is unchanged, journals
  written by earlier versions read unchanged, and an earlier library skips the line and
  replays a 2.2.0 journal as before. The replay reports what it read up to, and a trailer that
  disagrees with its own batch refuses the journal.


- **Every console tool became an XdToolsCli subcommand (TOOLSCLI,
  [56](docs/tasks/2.2.0/56-toolscli-consolidation.md))** — the four main-jar console
  classes (`XdStorageSchemaDiff`, `XdStorageMigrate`, `GenerateWrappers`, `Compact`)
  moved into the `xdstorage-tools` module as subcommands of the ONE entry point
  (`XdToolsCli`), with the uniform exit contract: 0 = success/no work, 1 = actionable
  findings, 2 = usage error, 3 = storage/generation failure (the legacy standalone
  codes remapped: compact/generate-wrappers 1→2 and 2→3; disclosed). The main jar no
  longer ships any main-class (`public static void main` = 0 across the library
  sources) and drops the Compact checkstyle suppression. The shaded
  `xdstorage-tools-2.2.0.jar` runs end-to-end: `java -jar xdstorage-tools-2.2.0.jar
  verify <folder> [--json]` — no classpath recipe needed.
- **The on-disk records are canonical YAML (CANYAML,
  [53](docs/tasks/2.2.0/53-canonical-yaml-indent.md))** — the one fatal deviation from
  the standard YAML is gone: the writer now emits **space indentation (two per level)**
  and **LF line endings**, so every 2.2.0 folder reads directly in python-yaml, yq, the
  IDE plugins and every AI-agent toolchain (the acceptance: a new-format folder passes
  `yaml.safe_load` file-by-file). The collection/map/array cells moved under explicit
  `items:`/`entries:` blocks — the second deviation the standard parsers rejected (the
  cells previously sat at the same indent as their sibling `class:` key). The ≤2.1.x
  folders (the tab indentation, CRLF) read as-is through the tolerant tokenizer — the
  style and the width are detected per file, a mixed-indent file refuses loudly naming
  the line — and migrate lazily to the canonical form on the rewrite (the PORTREL
  pattern); `verify()` names the unmigrated files (`TAB-INDENTED FILE`). The measured
  cost of the readability: the cold-load throughput −10..12% (the indent bytes through
  the parse — the task-25 wins intact; the regex/trim leaves stay gone).
- **The read-time snapshot removed — read-only transactions stop paying the alias-safety
  clone tax (READSNAP, [22](docs/tasks/2.2.0/22-lazy-read-snapshot.md))** — every cold
  record materialization cloned the record as a pre-transaction rollback snapshot; the
  restore-layer investigation proved the snapshot vestigial for the domain path (the
  wrapper registry is per-transaction — the callers never mutate the canonical; the
  foreign serving reads the pristine `prevObject`; the rollback heals via the staged-
  clone discard), so the clone was dead weight. Removed from the read path entirely;
  the snapshot still populates at the mark for the staged flows (whose rollback restore
  — also fixed this train: the content-restore arguments were reversed and inert since
  2.1.0 — now copies in the right direction). Measured (one machine, one session, the
  canonical cold-load shapes): scan_cold +7% at N=5k, +3..11% at N=50k; the warm reads
  unchanged.
- **The journal append path stops paying per-commit metadata syscalls (JOURNALAPPEND,
  [24](docs/tasks/2.2.0/24-journal-append-syscalls.md))** — the append-path file state
  (existence + size) is tracked in memory (keyed per path, cleared at every storage
  open), `mkdirs` runs once per directory, and the append-lock identity is
  canonicalized once per path instead of per append (the hidden multiplier — a realpath
  syscall per commit — the PROFILE ledger attributed to its `_lxstat` share). The
  crash semantics are untouched: the journal file is created and appended exactly as
  before, and the durable fsync gating is unchanged; a journal deleted from under a
  live storage (outside the single-writer contract) now fails the commit LOUDLY
  instead of being silently recreated. Measured (one machine, one session, asprof
  ctimer, write_heavy N=5k): ops +59.2% (298,234 → 474,874), CPU per op −43%, the
  metadata-syscall profile share 30.7% → 0.8%.
- **The YAML scalar machinery stops compiling regexes per scalar (PARSEALLOC,
  [25](docs/tasks/2.2.0/25-parse-allocation-reduction.md))** — the tokenizer's quoted-
  scalar unquote compiled a `Pattern` per scalar (`replaceAll("''", "'")`), the per-line
  trim chain allocated the line twice, and the journal trailers compiled a `Pattern`
  per batch. The literal replace, index-bound trims (the exact `String.trim`
  semantics) and the hand-rolled trailer split change nothing in the format — the
  written bytes are identical, all golden scalar pins green. Measured (same protocol,
  scan_cold N=5k): the cold-scan rounds +61% (246 → 397); the regex leaves gone from
  the profile (284 samples → 0), `StringLatin1.trim` 140 → 0. The remaining cold-load
  cost is GC-dominated — the binary-format work (FP-9, task 33, GO) stays the next
  layer.
- **Storage-relative recorded paths (PORTREL, [52](docs/tasks/2.2.0/52-portrel-storage-relative-paths.md))** —
  the engine no longer records the open-time folder spelling. The id-index values and the
  search record ids are storage-relative tails (`data/<Class>/…`), resolved against the
  folder actually opened (a one-time absolute anchor computed at open). A folder copied by
  hand (`cp -r` while closed) now stands on its own — it can no longer redirect its
  reads/writes into the original (the two-writers hazard is gone by construction); a
  relative-opened folder survives a working-directory change; folders move and rename
  freely; a container volume's copy opens on the host. Legacy folders (2.0.0–2.1.x recorded
  spellings: absolute, CWD-relative, backupTo-rewritten) open and read through the same
  tail cut, and each value migrates lazily to the storage-relative form on that record's
  next write; `verify()` names the unmigrated legacy spellings (`RECORDED PREFIX`) and the
  copy-redirect shape (`REDIRECT SHAPE`) as warnings. The format marker is unchanged — the
  change is additive at the string level, no version bump.
- **The B+tree lock waiters wake on release instead of polling** ([01](docs/tasks/2.2.0/01-consistency-core-standard-primitives.md),
  the consistency-core step 1): `XdStorageReadWriteLock`'s blocking acquisitions waited in
  15 ms sleep-poll loops (a waiter re-tried every 15 ms; the average acquisition under
  contention paid ~7.5 ms of pure polling latency). The waiting now stands on
  `ReentrantLock` + `Condition.await` — a waiter wakes the moment a holder releases
  (a ≤50 ms fallback cap bounds a lost signal). The state machine is 1:1 — the per-thread
  reader counters, the reentrant writer, the lone-reader upgrade, the downgrade, the
  deadline semantics, the metrics and the loud timeout messages are unchanged; the
  lock-site API is unchanged. The full RRWL/StampedLock migration stays the flagged
  follow-up (the R-28 fair-RRWL wedge ledger binds it to non-fair + the upgrade-path
  audit; the storm families ×10 as its gate).
- **The default transaction timeout raised `3000` -> `15000` ms**
  (`defaultTransactionTimeoutMillis`, the no-arg `beginTransaction()`): the first
  transaction on a cold JVM pays the runtime wrapper-codegen (a javac invocation),
  which exceeded the old 3-second budget and produced timeout rollbacks on the very
  first save. The infra-visibility wait no longer caps at 3 s — it follows the
  transaction's own timeout. Disclosed config-default change; pass an explicit
  timeout to keep the old behavior.

### Fixed

- **The task-manager example's engine findings are fixed** (TMEFIX,
  [2.3.0/06](docs/tasks/2.3.0/06-tme-findings-fix.md); the shapes in
  [05](docs/tasks/2.3.0/05-task-manager-example.md)): the example took its
  search indexes back — the end-to-end suite runs 185/0 green with the `tag`
  and `proj` indexes on (CliFlowsTest 13/13, the soak 16 seeds × 250 commands).
  The findings: **E1+E2 (one defect)** — a B+tree parser stub (`readReference`:
  the no-arg constructor, t=0) could be registered as the canonical tree
  instance and poison every later cache-record restore; the commit's overlay
  apply then inserted into the t=0 tree and the first split computed
  `keys.get(t-1)` == `get(-1)` — the filed `IndexOutOfBoundsException: Index:
  -1`. The registry now refuses instances violating their class's own
  construction invariant. **E3+E4** — a rolled-back update/delete (and the
  veto aftermath) now restore the search-index state: the DELETE and the
  UPDATE's old-key paths register the proper delete-compensation
  (`registerIndexKeyDeleteForRollback`) for both the key tree and the
  search-tree composite key. **E7** — an FK pair no longer outlives the parent
  move: the ownership dissolution at the `registerForeignKey` choke point
  (one-parent-per-child only), the outcome DELETE orientation split (the
  child-anchored relation dissolves blindly instead of arming a phantom
  waiter), the declaration follows the move on update, and a stale declaration
  self-heals at the referenced object's delete (the move-to-none edit).
  **E5** — `verify()` on a folder held by THIS JVM names the holder and says
  the results are a mid-write snapshot. **E6** — the persistence scanner's
  loud «data loss on reload» warning now fires only for data-shaped fields; a
  live-wiring shape (interface-typed, volatile) is quiet. E8 (the per-process
  id blocks) = the documented correct behavior, excluded by the maintainer.
- **The enum-keyed search index no longer loses entries after the reload** (TME9,
  [2.3.0/07](docs/tasks/2.3.0/07-tme-open-index-gap.md) — P0, found by populating the
  Task Manager with 147 real tasks): the four comparison ladders used an enum's natural
  `compareTo` (the DECLARATION order) for the live-enum pairs and the name-string
  alphabetical order for the reloaded keys — ONE TREE, TWO ORDERS. The single-key
  seek descended into the wrong leaf and lost the first-inserted entries (the
  `by_status` EQUALS answered 3 of 5 while the IN union saw all 5 — the pinned
  `IN = the union of the per-value EQUALS` parity broken; the dashboard undercounted
  145/3 vs the true 147/5). The enum keys now take the name-string order
  unconditionally — live or restored — making the documented contract hold. The 71
  coverage matrix gained the enum growth+reopen cell it lacked. FORWARD-CONSISTENT:
  the folders whose enum-index trees were built by the pre-fix engine keep the
  misordered layout on disk and need a re-population or a rebuild (the note in 07;
  the RC decision recorded there).
- **The tools CLI gains the data access and the model metadata** (DATACLI,
  [2.2.0/83](docs/tasks/2.2.0/83-datacli-describe-export.md)): the storage folder
  carries its own **MODEL.yaml** — written by the engine inside the folder lock (the
  skeleton at the creation, refreshed at every open, grown when a class saves for the
  first time; an old folder gains it lazily): the classes, the fields with the types
  and the roles, the enum values in the declaration order, the relations
  (parent-reference → / auto-save collection →), the indexes, the fragment layout and
  the id-block semantics, the «read freely — write through the application» contract.
  The new **`describe <folder> [--json]`** serves it (the text and the machine forms;
  exit 1 = no model yet, with the recipe). The new **`export-data <folder> <out>`**
  returns the RECORDS as JSON, per class, the fields as stored — a structure-only
  snapshot read that never resolves or instantiates the classes named in the files
  (the trust boundary stays load-bearing); the counts match `inspect` on a healthy
  folder. `export-json` keeps its survey role (the counts/verdict — the records live
  in `export-data`; the docs mark the difference; no alias — the survey name stands).
  The shaded tools jar ships its own SLF4J NOP provider: the invocations print the
  command's own lines only (the E6 noise discipline; the L-3 artifact ban honored —
  the provider is the tools' own class, no backend artifact in any scope).
- **A reopened storage's search-tree identity is classloader-safe** (BTREEID,
  [2.3.0/03](docs/tasks/2.3.0/03-btreeid-string-identity.md) — pulled into the
  release work): `XdStorageBTreeId` compared identities by the `Class` object — a
  classloader-scoped identity. The engine's own reads stabilize through the
  class-metadata registry, but an application querying a reopened storage through a
  RELOADED entity class (the redeploy, the plugin isolation — the same FQCN through
  a new classloader) built tree identities that missed every identity persisted
  through the previous loader: the finds answered empty while the index files sat
  intact on disk. The identity now compares the class NAME (the FQCN) — the same
  contract the structure records already follow; the persisted form never carried
  the loader identity, so no storage migration is needed. The investigation also
  corrected the filed repro: the "the reopen misses" observation was two test
  artifacts (a wrong-folder reopen and a shared-FQCN cross-test pollution), both
  fixed in the pin — the isolated dual-classloader reopen serves deterministically.
  Pinned by `XdStorageSearchReindexEndToEndTest.reopenServesTheRebuiltIndex`
  (un-disabled) and the CROSS-PROCESS probe
  (`XdStorageBtreeIdCrossProcessMain` forked by
  `crossProcessReopenServesThroughFreshJvm`): a fresh JVM opens a folder written by
  another process, serves the finds through its own entity Class, and lands a write
  cycle of its own identity.
- **The exception surface is now a guaranteed contract** (EXSURF,
  [78](docs/tasks/2.2.0/78-exception-surface-contract.md)) — a pre-release breaking
  hardening: `save`/`update`/`load`/`delete` and every read throw ONLY the checked
  `XdStorageException`; `commitTransaction`/`rollbackTransaction` and the lifecycle
  (`beginTransaction`/`shutdown`/`close`) throw ONLY the unchecked
  `XdStorageRuntimeException`; every collection-returning load/find answers an EMPTY
  collection, never null; and after any failed operation inside a transaction the
  transaction stays cleanly rollback-able (the catch → rollback flow pinned). The
  enforcement = one boundary: the provider wraps every storage instance in the
  exception-surface proxy (the operations wrap any runtime escape cause-chained; the
  unchecked bucket normalizes; the already-checked named failures pass unchanged).
  The type tree consolidated: `XdStorageConnectionException`,
  `XdStorageTrustBoundaryException` and `XdStorageWrapperGenerationException` moved
  under the checked root (the consumers catching these specific types keep working;
  the consumers catching `Exception` are unaffected; the consumers who relied on the
  UNCHECKED escapes of these types through the operations must catch
  `XdStorageException` now — the pre-release moment is exactly when this is free).
  The dual `throws XdStorageException, XdStorageConnectionException` clauses
  collapsed across the API; the raw-throw census (39 sites) classified and the
  operation-reachable sites retyped cause-chained. Pinned by
  `XdStorageExceptionSurfaceContractTest` ×11 (the signatures, the bucket hierarchy,
  the behavioral families, the empty collections, the rollback flow — red-before on
  the violated cells).
- **The child-search join now follows the children's updates in BOTH directions**
  (CHILDPROP, [77](docs/tasks/2.2.0/77-child-join-propagation.md)) — an independent
  child's own update never reached the parents' flattened join copies (the old value
  kept answering, the new never did), and re-saving the parent DROPPED the copies
  (the loaded AutoSave collection materializes the children as id-only reference
  stubs, and the index-record rebuild wrote their null fields over the copy). Fixed
  with two mechanisms: the child-alone update refreshes the referencing parents via
  the FK relation tree (child id → parent ids, the staged overlay included; per
  parent: the fresh read + the own-index rebuild — one level, the reverse lookup
  only, never a scan), and the reference stubs resolve to the real child records
  (the transaction's staged state serves first) in all four child-element paths of
  the index-record build. Deleting a child alone was probed and is correct by
  design: the commit-time FK check vetoes loudly while the parent still references
  it (pinned). The embedded children's path untouched. Pinned by
  `XdStorageChildSearchJoinMatrixTest` (the propagation pins red→green, the matrix
  14/14).
- **The child-criterion path now normalizes like the primary path and refuses the
  undeclared names loudly** (CHILDGAPS, [76](docs/tasks/2.2.0/76-child-criterion-gaps.md))
  — the child compare ran through raw `instanceof String` checks on both sides: an
  enum child field answered empty in BOTH forms, a numeric child field never
  matched, a numeric-typed criterion value never coerced, and an unknown
  childFieldName answered silently empty. Fixed with three engine moves: the ladder
  `EQUALS` operator (the same normalization contract as the primary path — the
  natural compare, the numeric pair, the `String.valueOf` fallback; the old
  `CONTAINS` name survives as a deprecated alias — it always was exact equality),
  the child-join attach gate widened to enum fields (the builder's isSimpleType gate
  silently dropped every enum child field — the flattened copy never carried the
  status at all), and the triple loud validation at `search`/`count`/`explain`: an
  undeclared child field name, child class or child criterion field refuses before
  any tree access, naming the part and the annotation to fix. The range/IN operator
  expansion through children is filed for 2.3.0.
  Pinned by `XdStorageChildSearchJoinMatrixTest`, the runner's child examples and
  the operator unit pin (all flipped red→green).
- **The enum criteria beyond EQUALS: IN answers both forms, RANGE refuses loudly in
  both** (ENUMBOUNDS, [73](docs/tasks/2.2.0/73-search-enum-bounds.md)) — the IN
  membership compared with the raw `equals`, so the name-string list answered
  silently empty on an enum field (the restored enum value never equals a String);
  the elements now compare through the same ladder as EQUALS and both the constant
  list and the name-string list answer the same records (numeric-looking strings
  coerce against numeric fields too). The RANGE family over an enum-declared field
  refused inconsistently — the enum-object bounds answered silently EMPTY (the
  tree's name-alphabetical key order vs the enum's declaration-ordinal filter order
  disagreed), the string bounds loudly. Both forms now refuse LOUDLY with the reason
  named: a range answer over an enum would guess an order; filter enums by
  EQUALS/IN. The explicit order-contract range API is filed for 2.3.0. Pinned by
  the runner's enum examples and the range-suite unit pin (flipped red→green).
- **An index annotation added to an existing class now actually re-indexes**
  (SRCHREINDEX, [74](docs/tasks/2.2.0/74-search-reindex-e2e-pin.md)) — the guide's
  "add the annotation → run the structure update" recipe did not work end-to-end in
  ANY layer: the ADDED-index drift registered no updater (the drift loop compared
  only the old structure's index map, the drift consumed itself, the index stayed
  empty forever); the update-first re-index primitive threw "does not exists in
  index keys" for never-indexed records; the record walk hands the UNMODIFIABLE lazy
  wrapper whose generated class carries no index annotations, so both search calls
  silently no-oped against an empty index map while the updater reported SUCCESS;
  and the search-tree writes staged into the migration's autonomous transaction did
  not survive its commit. Fixed: the added-index branch registers the updaters, the
  re-index primitive is insert-then-update, the watcher unwraps the wrapper to the
  entity, and the whole re-index commits in the updater's own internal transaction
  (the torn-tree-rebuild carrier); the structure updaters' new resources may join
  the migration transaction again (the commit/rollback refusal stays). The e2e pin
  (the dual-classloader harness, the search shape): the pre-update finds answer
  empty, the update reports the re-indexer, the EQUALS/GTE/IN finds serve all
  pre-existing records. The reopen durability over a dual-classloader entity is the
  filed tail [2.3.0/03](docs/tasks/2.3.0/03-btreeid-string-identity.md).
- **A torn search-index pair self-repairs from the data fragments at the first
  find** (SEARCHREBUILD, [62](docs/tasks/2.2.0/62-search-tree-rebuild.md)) — a
  search tree damaged outside a real power loss (a broken copy, a partial restore;
  the atomic write covers the real power loss) refused every `find()` loudly while
  the record loads kept serving. The first find now detects the torn-IO family,
  rebuilds the pair from the data fragments (walk-first: a destroyed data side
  still refuses loudly with the trees untouched), and serves the rebuilt index —
  durable across the reopen, the pair rule (either tree torn = both reset). The
  five-typed upgrade state (a different failure family) keeps its manual recipe.
  Pinned by `XdStorageSearchTreeRebuildPinTest` ×6 (red-before on the loud
  contract).
- **A storage's whole resource graph leaked into every thread that ever wrote through
  it** (IOTLLEAK, [67](docs/tasks/2.2.0/67-io-codec-threadlocal-leak.md)) — the IO
  factories cached their codecs in instance ThreadLocals, and the cached writer
  strongly references the services locator which references the factory back, which
  owns the ThreadLocal (the ThreadLocalMap's key): the value→services→factory→key
  cycle made every entry ETERNAL, so each open→load→shutdown cycle retained the
  storage's whole resource/cache graph (~9.2 MB per cycle at 5k records — measured;
  an agent application cycling many storages on one JVM marched to the OOM). The
  codecs are stateless shells (their metadata caches are the class-level concurrent
  maps), so the factories now hand out a fresh instance per call. Measured after:
  13.5 KB/cycle residual (the GC noise); the scan_cold benchmark jumped 233→419
  rounds at 5k and 8→40 at 50k — the leak was the cold-scan ceiling. Pinned by
  `XdStorageIoCodecRetentionPinTest` (the identity pin + the structural no-ThreadLocal
  ban; both red-before).
- **The cold-load text decode now takes the ASCII fast path** (UTF8COLD round 2,
  [63](docs/tasks/2.2.0/63-utf8-cold-decode.md)) — a byte range with no byte ≥ 0x80
  decodes identically in ISO-8859-1 and UTF-8, and the single-byte decode (a bulk
  byte-copy on the compact-string JVMs) is a multiple cheaper than the UTF-8 per-byte
  state machine. All 13 engine read chains (the data files, the index resources, the
  journals, the verifier) decode through the new scan + conditional decode; any
  non-ASCII byte routes the whole payload to the standard UTF-8 decode, so the
  read semantics are byte-identical for every input (pinned by the deterministic
  fuzz `XdStorageTextDecodePinTest`: the 0x7F/0x80 boundaries, the 2–4-byte forms,
  500 seed cases; plus the Cyrillic/mixed round-trips). Measured on the leak-free
  tree: scan_cold **+7.4%** at 5k records, **+5%** at 50k.
- **A commit could crash with `ArrayIndexOutOfBoundsException` while serializing a live
  B+tree node** (NODESNAP, [66](docs/tasks/2.2.0/66-nodesnap-snapshot-race.md)) — the
  R-43 snapshot contract (the readers take the list monitor, the mutations hold it) was
  broken on BOTH sides: the FKWRITE-21 leafscan's raw-iterator insert cursor
  (`keyIt.add`) and the split/delete `iterator.remove()`s mutate the RAW LinkedList
  without the monitor, and the MVCC cloner (`cloneCollection`) walked it without one
  since its inception. A commit-phase dump or clone of a node being concurrently mutated
  (the storm shape: the 8-worker nested-transaction press) raced the walk mid-list —
  the commit failed with the AIOOBE (or silently emitted the null-tailed torn node
  file). Found by the CI gate red (run 128128350679) on the nested-transaction stress;
  the A/B proved it pre-existing on main since the leafscan round. The list monitor is
  now held at ALL 14 iterator mutation sites (the insert cursors, both split transfers,
  both delete paths) and the cloner snapshots under it (the R-43 mirror); the tight
  per-op holds keep the lock order acyclic. Pinned by
  `XdStorageNodeListSnapshotRacePinTest` ×3 (red-before: 96 AIOOBE crashes in the dump
  leg pre-fix; the storm 1/12 pre-fix → 0/12 post-fix).
- **The trust gate no longer refuses a folder's own NESTED entities** (AGELIFE-57
  finding #1, [57](docs/tasks/2.2.0/57-agent-lifecycle-it.md)) — the strict posture
  (the default) trusted only the `data/`+`indexes/` directory names (the top-level
  classes) and the structure-record stems, so a fresh-JVM read of a nested graph
  (a parent with `@XdStorageAutoSave` children) refused its own classes with a
  TRUST BOUNDARY error buried as the «unreadable base file» cause. Now the classes
  the application NAMES through the public API vouch for their own object graph: the
  entity types reachable through their persisted fields are trusted at the metadata
  build (cycle-safe on the `@XdStorageParentObject` back-links). Pinned by
  `XdStorageTrustBoundaryNestedGraphPinTest` (red-before). The gate stands: a foreign
  name still refuses, named; the declaration/allowance flows stay for the polymorphic
  subtrees and the genuinely foreign folders.
- **verify no longer reports COMMIT JOURNAL TORN on a healthy reopened folder**
  (AGELIFE-57 finding #2, [57](docs/tasks/2.2.0/57-agent-lifecycle-it.md)) — after a
  clean shutdown the open-time compaction drops every commit marker (nothing retains
  a serial) and rewrites `tx-commit.yaml` to the designed EMPTY form; the verifier's
  sentinel check treated the contentless journal as a torn tail, so the normal
  write → read → verify cycle verified WARNINGS every time. The verifier now
  distinguishes the retained-nothing form (OK) from a journal with content whose
  last block lacks the EOF sentinel (still torn — the interrupted-marker semantics
  stand). The compaction contract is unchanged. Pinned by
  `XdStorageCommitJournalEmptyVerifyPinTest` (red-before).
- **A self-typed `@XdStorageAutoSave` collection no longer breaks the save**
  (AGELIFE-57 finding #3, [57](docs/tasks/2.2.0/57-agent-lifecycle-it.md)) — an
  entity whose AutoSave collection carries its own type died at the save: the FK
  engine's parent-reference lookup matched ANY field whose `valueClass` equals the
  parent class, and for a container that is the ELEMENT type — the COLLECTION went
  down the parent-reference path (the id-field read answered «object is not an
  instance of declaring class»; the null-parent-id branch fed the raw ArrayList into
  the observable-wrapper generation, which emitted the uncompilable generic source).
  The fix: a parent reference is a DIRECT object reference — the filters skip the
  collection/map/array shapes; the observable-wrapper entry refuses a container input
  loudly (the defense in depth). The bug class is wider than the self-typed shape:
  any child with a collection-of-parent field and no direct back-link hit it. Pinned
  by `XdStorageSelfTypedCollectionSavePinTest` (red-before: the probe stack).


- **The folder an application just wrote refused to reopen when an entity embedded a value
  object or an enum** ([37](docs/tasks/2.2.0/37-data-folder-trust-boundary.md)) — the trust
  gate's set is the data/ and indexes/ directory names, and an embedded type never owns a
  directory; the next session's first read named the application's own class in the refusal,
  and the resource layer reported it as "an unreadable base file". The types an application
  class embeds now join the trust set with it — the closure of its fields' declared types,
  generics included, as exact names — the trust set takes concurrent additions without
  losing names, and the refusal is the message the caller sees (its own
  `XdStorageTrustBoundaryException` as the cause of the checked exception, never the
  "unreadable base file" wording). Found by the agent-line review; red-before in both
  formats on main 5a52efd; pinned by `XdStorageTrustBoundaryEmbeddedTypesPinTest` and the
  third test of `XdStorageTrustBoundaryPinTest`. Still open in 37: a runtime subtype of a
  declared field type, the directory-name anchor, the YAML containers reader outside the
  gate, the XML reader's JDK container vocabulary.
- **The trust-gate follow-ups from PR 135** (TRUSTBDY2,
  [61](docs/tasks/2.2.0/61-trustbdy-followups.md)) — all four findings implemented and
  pinned: the YAML CONTAINER blocks bypassed the gate (an undeclared class inside a
  container token was instantiated before any check — the constructor ran 52× on the
  probe while the read answered OK); a forged empty `data/<Class>/` directory
  whitelisted a JDK class by its folder name (the forgeable anchor is dead — a
  directory corroborates a spelling only when the JVM side walked the class); the JDK
  `Collection`/`Map` types read by TYPE in both formats (the `Collections$SingletonList`
  XML-only refusal is gone); and the explicit registration surface
  (`XdStorageConfig.builder().trustedClasses(Class…)`) for the runtime subtypes no
  closure can derive. A record whose class is not its resource's entity class refuses
  loudly — never a cache-poisoning null key. Pinned by the TRUSTBDY2 pins (the gates
  ×3 green).
 **A reopened multi-key B+tree answered only its first leaf's pairs** — the keyed-descent
  find walks the leaf chain via `next` references, and on a REOPENED tree those next
  values are parser stabs (references without bodies): the walk read through the stab as
  an empty leaf and stopped at its null next. The stab is now materialized in the walk
  (the R-53 discipline). Found by the PR-gate storm red; red-before 4 of 51 pairs
  (deterministic), pinned by `XdStorageBTreeReopenedMultiFindTest`
  ([38](docs/tasks/2.2.0/38-find-readlock-leak.md)-adjacent storm hardening).
- **A commit that overlapped a `checkpoint()`, a `shutdown()` or a `backupTo` is no longer
  lost while it reports success** ([51](docs/tasks/2.2.0/51-shutdown-checkpoint-commit-race.md))
  — the shutdown checkpoint of a data resource could fold its journal while a commit of
  another thread was between its phases: the base was written without that transaction
  and its redo record deleted; the commit returned success, and the record was gone at
  the next open. The data resource now takes its commit lock before the fold, as the
  index resources always did. Two more holes of the same edge closed: `shutdown()` let the
  writes in flight finish before its checkpoint (it waits up to the default transaction
  timeout; a write still in flight then is cut the way a crash cuts it, with one WARN),
  and the transaction's own `commit()` is refused after the shutdown like every other
  call — it used to run a whole commit into the shut storage. Found by the Windows leg
  (`XdStorageBackupUnderLoadStressTest`, one committed pair of sixteen missing from a
  backup copy); pinned by `XdStorageShutdownCheckpointRaceTest`.
- **A lock wait that timed out under load is reported as the lock conflict it is, no longer
  as a `NullPointerException`** — `XdStorageReadWriteLock` read its holder field twice while
  building the timeout message, and a holder that released the lock between the two reads
  turned the message into an NPE ([51](docs/tasks/2.2.0/51-shutdown-checkpoint-commit-race.md),
  found on the way). Two stress families read that NPE as an anomaly and went red; the
  timeout itself — backpressure under the suite's load — is unchanged.
- **The B+tree read latch can no longer leak through a walk-throw, structurally** — the
  long-standing R-35 "open" hole (a tree-read-latch leak when a descent throws before
  its lock-coupling point) was audited with deterministic probes and found COVERED at
  HEAD by piecemeal guards; the stale "open" comment is retired, and the three tree
  walk entries (`find`, the range walk, the key-type restore) now carry a
  release-on-unwind delta guard (`readHoldCount`) that enforces the release-on-throw
  invariant structurally — a future walk reshuffle cannot silently reopen the hole.
  Pinned by `XdStorageBTreeReadLatchLeakTest` ×4 (the corrupt-node walks leave the
  tree writable from another thread) ([38](docs/tasks/2.2.0/38-find-readlock-leak.md)).
- **The FK/multi-index lookups no longer scan the whole tree** — `find` on a
  multiple-key B+tree ran a full leaf-chain walk (O(all pairs)) per lookup; the keyed
  descent (`O(log n + d)`: the first separator `>= key` lands at the leftmost subtree
  that can hold the key, the sorted-chain walk stops at the first greater key)
  replaces it. The FK write degradation is now FLAT in the tree size: cascadeSave at
  100k relations is 8× faster (160× → 20× vs FK off), parentUpdate is inside the ≤2×
  band at every size, the FK reads stay free (BENCHMARKS § FK A/B, the post-fix set
  2026-11-23).
- **Terminal leaves of duplicate ranges no longer grow unbounded** — a multi-index
  insert that walked the leaf chain to the duplicate range's terminal leaf added
  pairs with no split check (the only split ran on the descent's landing leaf), so a
  leaf could hold 27+ keys at a maximum of 2t−1. The split now fires on the leaf the
  chain branch mutated, and the insert retry loop adopts the deadline+backoff budget
  (the R-54 pattern) so honest splitting survives parallel hot-key storms. The two
  duplicate-invariant tests disabled for years because of the overflow («переполнение
  ноды») are re-enabled with their full structural scans green.
- **Lazy fields declared as `Set`, `ArrayList`, `HashMap` or any other collection/map
  subtype stayed unfilled after the first getter access**
  ([35](docs/tasks/2.2.0/35-lazy-getter-collection-check.md)) — the
  `@XdStorageLoadByGetMethod` codegen asked the type question backwards
  (`returnType.isAssignableFrom(Collection.class)`), so only a `Collection`-, `List`- or
  exactly-`Map`-declared field took the per-element load; every other declaration fell
  into the single-object branch, loaded nothing and set the loaded flag — the children
  read as bare reference stubs (every field `null`). A null lazy map no longer throws
  either. Pinned by `XdStorageLazyGetterTypeDispatchTest` (the per-element load pins +
  the cold-reopen real-storage pin).
- **The XML reader no longer processes DTDs — the external-entity hole (XXE, CWE-611) is
  closed** ([36](docs/tasks/2.2.0/36-xml-reader-xxe-hardening.md)) — all four parse sites
  created a bare StAX factory. On the stock JDK parser a crafted XML-format folder could make
  the reader fetch a remote DTD and send a local file back to it (reproduced before the fix:
  the parser requested `/evil.dtd`, then `/leak?x=<the file's content>`), expand entities into
  stored values and read external parameter entities from disk. A `<!DOCTYPE>` is now refused
  with one clear error instead of being obeyed or skipped; files written by the engine contain
  no DTD and read unchanged. YAML storages are not affected — their reader parses no XML.
- **A string with a line break no longer corrupts the record, and the text `null` is a string
  again** ([40](docs/tasks/2.2.0/40-yaml-string-newline-null.md)) — the YAML format is
  line-based and escaped only the apostrophe: saving any multi-line text wrote a raw line
  break inside the value, and after the reopen the whole record file was refused as
  truncated (`… no EOF sentinel … refusing to serve a partial database`); a `char` holding a
  line break came back as `'`. Separately, the four characters `null` read back as a null
  field, a null list element, a null map value — and as a map key it dropped the whole entry.
  A string with a line break is now stored in a line-safe form (double quotes with the
  escapes `\n`, `\r`, `\"`, `\\`); every other string is written exactly as before, and a
  folder written by an earlier version reads identically. The commit journal and the
  search-index journal store their strings through the same rule. Pinned by
  `XdStorageYamlStringScalarRoundTripTest`, `XdStorageYamlScalarTest`,
  `XdStorageMultiLineStringReopenTest` and the widened property model.
- **A commit journal damaged in its middle is refused instead of silently emptied**
  ([06](docs/tasks/2.2.0/06-journal-wal-txid.md)) — a record that failed to parse was treated
  as a torn tail: one warning, and every later commit in that journal was dropped unseen. On
  the code before the fix a journal with a damaged first batch and two complete ones after it
  logged `discarding 0 record(s)` and then served none of the three records. A torn tail — a
  crash mid-append, no sentinel after the last batch — is still discarded, and the warning now
  names the exact commit serials lost and counts a record cut before its serial line. A
  failure with further complete batches after it makes the resource refuse to open:
  `… is CORRUPT in batch N [serial=… tx=…] … Refusing to replay the journal …`.

- **`UUID` and `java.time` fields are stored — they were dropped silently at every save**
  ([41](docs/tasks/2.2.0/41-simple-types-uuid-java-time.md)) — `UUID`, `Instant`, `LocalDate`,
  `LocalDateTime` and `Duration` were not simple types to the engine: a record with such a
  field was written **without the field**, with no error, and a search index over one of them
  produced a tree that could not be read back (`invalid state of database`). They are simple
  types now, stored in their canonical text forms, and an index over one compares by value
  (a range over `Instant`s follows time, over `Duration`s — length). A folder written by an
  earlier version needs no conversion — the values were never in it; the fields read `null`,
  as before — but an index over such a field in an old folder stays unreadable until its
  search tree is rebuilt. GUIDE § Field types now lists what a field may hold; adding a
  type remains an engine change, not an application's.
- **A parent's commit no longer waits out a nested transaction that runs on another thread**
  ([12](docs/tasks/2.2.0/12-nested-transactions-load-safety.md)) — a nested transaction is
  bound to its thread; when a parent committed while its nested transaction was running
  elsewhere, the parent waited for that transaction's whole timeout (60 s in the stress
  shapes), holding its record locks all the while. After 5 seconds the nested transaction is
  now swept like an abandoned one: rolled back, and the parent with it. The feature's NOT
  RECOMMENDED status is unchanged — lifting it or deprecating the API is the maintainer's
  decision; the design note and the evidence are in the task file.

## [2.1.5] — 2026-11-30

### Fixed

- **A failing entity accessor no longer silently half-fills a loaded entity** — the
  reflective field accessors swallowed every failure (log-and-continue; the getter
  answered null), so an entity class with a throwing setter/getter loaded as a
  HALF-FILLED object during the graph fill (the read materialization and the rollback
  restore). Inside the fill the accessor failures now PROPAGATE (the strict-fill flag,
  scoped to the fill's subtree; the lenient paths keep the old contract). Pinned by
  `XdStorageStrictFillLoudnessTest` ([02](docs/tasks/2.2.0/02-loud-failures-no-quiet-self-heals.md)).
- **The search results' silent null-skips are now COUNTED** (`searchNullSkips` engine
  counter) — a matched record whose object fetch answered null is the designed MVCC
  invisibility, but the same null is what index damage produces; the counter gives the
  operator the spike visibility ([02](docs/tasks/2.2.0/02-loud-failures-no-quiet-self-heals.md)).
- **A reopened storage's multi-key index lookups returned only the first leaf's pairs**
  (the wrong-results class: after a storage REOPEN, `find`/`has`/FK and secondary-key
  lookups on a multi-key B+tree silently missed every pair beyond the tree's first leaf —
  verified on the v2.1.4 tag: 4 of 51 pairs returned on a 51-pair index). The keyed
  search descent walks the leaf chain via next-node references; on a reopened storage
  those references are parser stubs without bodies, and the walk read through the stub
  as an empty leaf, stopping at its null next. The walk now materializes the stub
  before reading it. No data was lost — the pairs were on disk, unreachable by the
  lookups until the next write rebuilt the in-memory structure. Pinned by
  `XdStorageBTreeReopenedMultiFindTest` (red on v2.1.4, green after).

## [2.1.4] — 2026-11-28

### Fixed

- **The targeted-delete storm's "Б+ ДЕРЕВО СЛОМАЛОСЬ" red was the TEST's own purge-pool
  race, not the engine** — the stress test's workers pulled values from a
  `CopyOnWriteArrayList` with a check-then-act pair (`isEmpty()` then `remove(0)`);
  when the pool drained to zero two workers raced and the loser threw
  `ArrayIndexOutOfBoundsException`, which the transient-refusal filter (correctly)
  reported as a structure anomaly. The probe that caught the actual stack came from
  the PR-gate red; the pool is now a `ConcurrentLinkedDeque` with the atomic
  `pollFirst()`. The B+tree's delete/update retry loops moved from the attempt-count
  budget to the deadline+backoff budget the find/insert paths already used (the storm
  patience stops depending on attempt counting).

- **The B+tree read latch can no longer leak through a walk-throw, structurally** — the
  long-standing R-35 "open" hole (a tree-read-latch leak when a descent throws before
  its lock-coupling point) was audited with deterministic probes and found COVERED at
  HEAD by piecemeal guards; the stale "open" comment is retired, and the three tree
  walk entries (`find`, the range walk, the key-type restore) now carry a
  release-on-unwind delta guard (`readHoldCount`) that enforces the release-on-throw
  invariant structurally — a future walk reshuffle cannot silently reopen the hole.
  Pinned by `XdStorageBTreeReadLatchLeakTest` ×4 (the corrupt-node walks leave the
  tree writable from another thread).
- **A commit that overlapped a `checkpoint()`, a `shutdown()` or a `backupTo` is no longer
  lost while it reports success** — the shutdown checkpoint of a data resource could fold
  its journal while a commit of another thread was between its phases: the base was written
  without that transaction and its redo record deleted; the commit returned success, and
  the record was gone at the next open. The data resource now takes its commit lock before
  the fold, as the index resources always did. Two more holes of the same edge closed:
  `shutdown()` lets the writes in flight finish before its checkpoint (it waits up to the
  default transaction timeout; a write still in flight then is cut the way a crash cuts it,
  with one WARN), and the transaction's own `commit()` is refused after the shutdown like
  every other call — it used to run a whole commit into the shut storage. Found by the
  Windows leg (`XdStorageBackupUnderLoadStressTest`, one committed pair of sixteen missing
  from a backup copy); pinned by `XdStorageShutdownCheckpointRaceTest`.
- **A lock wait that timed out under load is reported as the lock conflict it is, no longer
  as a `NullPointerException`** — `XdStorageReadWriteLock` read its holder field twice while
  building the timeout message, and a holder that released the lock between the two reads
  turned the message into an NPE. Two stress families read that NPE as an anomaly and went
  red; the timeout itself — backpressure under the suite's load — is unchanged.
- **A targeted delete of a duplicate pair now finds the pair wherever it sits in the
  duplicate's span** — duplicates of one key span several leaves of the leaf chain, and the
  targeted-delete descent landed in the first leaf only: deleting a pair whose home is a
  later leaf threw "does not exists" for an existing pair on a quiet tree (no concurrency
  needed), and the retry loop then exhausted its budget loudly, because the sound predicate
  kept confirming the pair's existence. The miss branch now walks the whole key range under
  deep locks (the mirror of the insert path's chain peek), rebalances the leaf it lands in,
  and only then decides between a retry and the honest refusal.
- **Terminal leaves of duplicate ranges no longer grow unbounded** — a multi-index insert
  that walked the leaf chain to the duplicate range's terminal leaf added pairs with no
  split check (the only split ran on the descent's landing leaf), so a leaf could hold 27+
  keys at a maximum of 2t−1. The split now fires on the leaf the chain branch mutated, and
  the insert retry loop adopts the deadline+backoff budget (the R-54 pattern) so honest
  splitting survives parallel hot-key storms. The two duplicate-invariant tests disabled
  for years because of the overflow («переполнение ноды») are re-enabled with their full
  structural scans green.
- **The FK/multi-index lookups no longer scan the whole tree** — `find` on a multiple-key
  B+tree ran a full leaf-chain walk (O(all pairs)) per lookup; the keyed descent
  (`O(log n + d)`: the first separator `>= key` lands at the leftmost subtree that can hold
  the key, the sorted-chain walk stops at the first greater key) replaces it. The FK write
  degradation is now FLAT in the tree size: cascadeSave at 100k relations is 8× faster
  (160× → 20× vs FK off), parentUpdate is inside the ≤2× band at every size, the FK reads
  stay free.
- **Lazy fields declared as `Set`, `ArrayList`, `HashMap` or any other collection/map
  subtype stayed unfilled after the first getter access** — the
  `@XdStorageLoadByGetMethod` codegen asked the type question backwards
  (`returnType.isAssignableFrom(Collection.class)`), so only a `Collection`-, `List`- or
  exactly-`Map`-declared field took the per-element load; every other declaration fell into
  the single-object branch, loaded nothing and set the loaded flag — the children read as
  bare reference stubs (every field `null`). A null lazy map no longer throws either.
  Pinned by `XdStorageLazyGetterTypeDispatchTest` (the per-element load pins + the
  cold-reopen real-storage pin).
- **The XML reader no longer processes DTDs — the external-entity hole (XXE, CWE-611) is
  closed** — all four parse sites created a bare StAX factory. On the stock JDK parser a
  crafted XML-format folder could make the reader fetch a remote DTD and send a local file
  back to it (reproduced before the fix: the parser requested `/evil.dtd`, then
  `/leak?x=<the file's content>`), expand entities into stored values and read external
  parameter entities from disk. A `<!DOCTYPE>` is now refused with one clear error instead
  of being obeyed or skipped; files written by the engine contain no DTD and read
  unchanged. YAML storages are not affected — their reader parses no XML.
- **A string with a line break no longer corrupts the record, and the text `null` is a
  string again** — the YAML format is line-based and escaped only the apostrophe: saving
  any multi-line text wrote a raw line break inside the value, and after the reopen the
  whole record file was refused as truncated (`… no EOF sentinel … refusing to serve a
  partial database`); a `char` holding a line break came back as `'`. Separately, the four
  characters `null` read back as a null field, a null list element, a null map value — and
  as a map key it dropped the whole entry. A string with a line break is now stored in a
  line-safe form (double quotes with the escapes `\n`, `\r`, `\"`, `\\`); every other
  string is written exactly as before, and a folder written by an earlier version reads
  identically. The commit journal and the search-index journal store their strings through
  the same rule. Pinned by `XdStorageYamlStringScalarRoundTripTest`,
  `XdStorageYamlScalarTest`, `XdStorageMultiLineStringReopenTest` and the widened property
  model.

## [2.1.3] — 2026-11-23

### Fixed

- **The concurrent targeted delete of a duplicate pair no longer throws "does not
  exists" for an existing pair** (the DUPRACE race: the targeted-delete descent vs a
  concurrent sibling's borrow/merge — the miss now re-descends via the retry loop when
  the tree still holds the pair, the sound predicate paid only on the miss). Found by
  the property-campaign-era concurrent suite on the CI 2-vCPU runner.
- **The multi-scan chain walk is now chain-atomic (the R56SCAN race)**: a concurrent
  split/merge during a scan no longer produces a mixed pre/post-structure view (the
  double-emitted or missed keys). The STRUCTURE EPOCH (bumped by every structural
  primitive) is captured before the walk and validated after — a mismatch triggers a
  retry with a resettable viewer (the discard + the re-walk on the fresh chain,
  bounded 3 attempts, the final attempt without the retry). Found by the code audit,
  filed from the CI gate run 2026-11-23 (the jdk21 leg passed simultaneously = the
  race evidence). Pinned by the gated choreography test
  `XdStorageBTreeWalkSplitRaceTest`.

## [2.1.2] — 2026-11-23

### Fixed

- **Null map VALUES were silently dropped from persistence** — the unwrap-and-clone
  path dropped the entry before the writer; the YAML writer/reader both encode null
  values. Found by the property campaign, pinned by the CRUD round-trip property.
- **Primitive-typed arrays (`int[]`, `long[]`, ...) made the resource UNREADABLE
  after reopen** (`ClassNotFoundException: int` — the raw component name resolved via
  the class registry). Found by the property campaign, pinned by the container-jungle
  property.
- **Nested generic collections (`List<List<T>>`, `List<Map<K,V>>`) were silently
  DROPPED from persistence** (the metadata scan's silent catch swallowed the
  ClassCastException on the nested generic element). Found by the property campaign,
  pinned by the container-jungle property.
- **Nested-container ITEMS were written as empty object blocks** (the reader restored
  empty containers — the write side did not recurse into nested collection/map/array
  blocks). Found by the property campaign, pinned by the container-jungle property +
  the file-truth probe.

## [2.1.1] — 2026-11-22

### Fixed

- **commons-lang3 `3.8.1` → `3.18.0`** — [CVE-2025-48924](https://nvd.nist.gov/vuln/detail/CVE-2025-48924)
  (uncontrolled recursion in `ClassUtils.getClass()` → a denial-of-service `StackOverflowError`;
  every commons-lang3 line before 3.18.0 is affected, including the `3.8.1` pin of 2.1.0/2.0.0).
  The engine's own exposure was minimal (basic helpers only, no hostile class-name inputs on
  the engine's paths) — the bump is the published-CVE patch discipline, not a reported exploit.
  This patch carries exactly this one fix: the full suite (1345 tests) green on the bump,
  nothing else changed.

## [2.1.0] — 2026-11-22

The train's user-facing changes; everything below has landed on the train and ships with
the 2.1.0 release.

**Release notes (the release-time disclosures):** upgrading from 2.0.0 runs the automatic
on-disk layout migration (the folder marker is stamped `formatVersion=3` — a 2.1.0 folder
cannot be opened by 2.0.0; back the folder up first, see the Breaking entry below; the
format generations are recorded in the header above). Known flake row at release
(documented, load-specific, no structure corruption):
`XdStorageBTreeResourceCacheIntegrationTest.testIntegration_HeavyParallelLoad_NoDeadlocksOrTimeouts`
(`@Tag integration`) — lock-contention backpressure under full-suite load only; see
[FLAKY.md](docs/history/FLAKY.md).

### Breaking

- **On-disk layout change** ([51](docs/tasks/2.1.0/51-layout-migration-upgrade.md)):
  indexes and B+Tree files relocated to a dedicated `indexes/` subdirectory. The
  migration runs automatically at open — a 2.0.0 folder is migrated in place (the old
  layout is not preserved; the data fragments stay in `data/`, the stacked journals are
  settled lazily by the journal-naming chain). The layout generation is stamped:
  after the migration the folder marker reads `formatVersion=3` — **a 2.1.0 folder
  cannot be opened by 2.0.0** (the newer-format gate refuses loudly; before this stamp
  both generations wrote `formatVersion=2` and the refusal claim was aspirational).
  The migration is crash-tolerant: a crash mid-migration is completed at the next open;
  an unmovable file (a Windows lock) refuses the open loudly instead of continuing with
  a silently empty index. **A 2.0.0 user must back up their folder before upgrading**
  (the standard `cp -r` while closed). See EMBEDDING "Upgrade from 2.0.0".
- **Index journals relocated into `data/<Class>/journal/`**
  ([54](docs/tasks/2.1.0/54-index-journals-to-data.md)): the id-index and search-key
  commit journals are DATA CARRIERS (the sole durable location of the un-checkpointed
  id→fragment addressability between checkpoints) and now live with the class's data
  instead of inside the derived-index `indexes/` directory. All of a class's commit
  journals — the fragments, the id-index, the search-key — sit in one place
  (`data/<Class>/journal/`); the journals found at the older spellings (the 2.1.0-dev
  `indexes/<Class>/journal/` or the siblings) settle into the data location automatically
  at the resource's first prepare.

### Added

- **`verify(folder)`** ([26](docs/tasks/2.1.0/26-verify-integrity-walk.md)) — a read-only
  integrity walk over a storage folder (the after-a-power-loss recipe, mechanized): per-file
  EOF-sentinel state and entry counts, journal state and torn-tail detection, per-class data
  objects vs id-index entries, the format marker, orphaned journals, stale `.tmp` litter, and
  a live folder lock (reported IN USE, never refused). Verdict `OK` / `WARNINGS` (damage the
  engine tolerates by design) / `CORRUPT` (truncated v2 files, unparseable files, count
  mismatches). Never repairs, never opens a storage, never takes the lock; corruption is
  detected on copies in the test suite — the folder is byte-identical after a verify.
- **B2** — read-only transaction commit path, verified and pinned by tests: no-change
  transactions commit through a cheap release path (no 2PC record iteration, zero file
  write-outs); measured 0.63–0.74 ms/op per read transaction at N=5000–40000 on the Hash path
  (the PERF study §5.3 ~25 ms figure no longer reproduces — BENCHMARKS.md addendum).
  Contract coverage: committed-count metrics, snapshot isolation under a concurrent writer,
  rollback-only still throws, a parent still waits for an open nested read-only transaction.
- **FP-1 phase 1** — query power pack, range primaries: `GT`/`GTE`/`LT`/`LTE`/`BETWEEN`/`IN`
  on the primary criterion, evaluated as an ordered bounded walk of the index B+tree with early
  termination (selective ranges run ~15× the scan they replace; lower-bound-only and wide ranges
  cost like a scan — GUIDE § Search engine has the operator table and plan/fallback matrix).
  Contract: `BETWEEN` bounds are inclusive (`XdStorageRange`); nulls never satisfy a range
  operator; mixed-type bounds fail loudly.
- **FP-1 phase 2 (FP-1b)** — result shaping: `ORDER BY` on the primary index value (native key
  order on the ordered walk; explicit in-snapshot sort on the scan path; ASC/DESC with nulls as
  the greatest value and a stable sort for equal keys; secondary-field ordering explicitly
  unsupported — the index orders by key trees, not arbitrary fields), `LIMIT`/`OFFSET` pagination
  after ordering (negative arguments fail loudly at construction; `LIMIT 0` is a legal empty
  page; on a single-criterion ascending range walk the limit is pushed down — the walk stops when
  the page is complete, ~25% ahead of the unbounded same-window range), and
  `count(cl, indexName, query[, tx])` — the record-level count of snapshot-visible matches
  without building the result collection (ignores the shaping, SQL `COUNT` semantics; `count(q)`
  is exactly `load(q).size()` on the same snapshot). Keyset/cursor pagination is the filed
  follow-up for the `OFFSET` re-walk cost.
- **EXPLAIN** ([25](docs/tasks/2.1.0/25-explain-query-plan.md)): `storage.explain(Class,
  indexName, query)` — the read-only query plan (`XdStorageQueryPlan`): INDEX_SEEK /
  INDEX_RANGE_WALK / SCAN, the id-index type, the range bound shape, the post-filter
  criteria, the degradation reason (including the FP-1a "range on a Hash id index → scan"
  fallback) and the `ORDER BY`/`LIMIT`/`OFFSET` shaping summary. Extracted from the routing
  classification the execution lives by — the plan cannot disagree with it — and it never
  executes anything. GUIDE § Query plans; DECISION-GUIDE § the runtime face of the cost model.
- **FP-11** — decision-guide page (comparison vs MapDB/Xodus/RocksDB/Chronicle/EclipseStore)
  + runnable example app.
- **AUTOSAVE** ([22](docs/tasks/2.1.0/22-autosave-cascade-children.md)) — the
  `@XdStorageAutoSave` field annotation: cascade-save of independent-policy children on
  parent save/update, in the caller's transaction with triggers/observers/id-generation and
  rollback identical to explicit saves; cycles terminate, duplicates dedup, removed children
  stay persisted (loudly documented — cascade-delete is out of scope). Shapes: collections,
  single references, arrays, and MAP values with an id-field (keys are never candidates).
  GUIDE § Cascade save and § Foreign keys + EMBEDDING carry the contract;
  `XdStorageAutoSaveCascadeTest` pins it.
- **Referential integrity — foreign keys** ([42](docs/tasks/2.1.0/42-foreign-keys.md)) —
  relations between a parent and its independent-policy children (annotated with
  `@XdStorageAutoSave` on the parent's field and `@XdStorageParentObject` on the child's
  back-reference) are backed by persistent front/reverse B+tree indexes: the entries are
  created and cleaned in the same transaction as the objects, the trees double as the
  parent↔child navigation index, and **deleting a child that is still referenced by
  its parent (or a parent that still has live children) is refused loudly at commit**.
  Flag: `enableForeignKeys` (default ON). GUIDE § Foreign keys carries the full rules and
  the measured cost; BENCHMARKS § FK A/B the canonical numbers.
- **BENCH** — the benchmark estate unified: `scripts/run-benchmarks.sh [quick|full|sweep]`
  is the one entry point under a documented conditions protocol (quiet-load gate, WARN-console
  benchmark logging config, YAML format, JSON results + run manifests); the CORE scenarios
  (read-only tx, journal on/off, durableWrites on/off, commit-batch scaling, FP-1 shapes)
  live in `XdStorageCanonicalBenchmark` with machine-readable `@Param` dimensions;
  `docs/BENCHMARKS.md` is the single canonical baseline (generated, traceable to archived
  result sets); the nightly smoke asserts the final scenario list.
- **D-1/D-4** — JaCoCo coverage report in CI; JMH regression alert in the nightly.
- **Track T** (MASTER-PLAN) — formal test groups: every stress/integration class carries
  JUnit 5 `@Tag("stress")`/`@Tag("integration")`; the `release` profile excludes by tag
  (filename patterns stay as a backstop until 3.0), while `quick-gate` keeps its documented-flaky
  name list (the two structural tags cannot express it). The naming↔tag pairing is enforced in
  both directions by `XdStorageTestGroupingContractTest` in the default run. Vintage cleanup:
  JUnit 4 left the build — and the audit found the two JUnit-4-only serialization tests had been
  silently dead all along (no vintage engine was ever configured); migrated to JUnit 5, they now
  run in every suite. Gap-fill suites (T-3a) landed for the dark packages — `structure`
  8%→54%, `trigger` 73%→88%, `index` 75%→100% — pinning the trigger contour, Hi-Lo/UUID id
  contracts, index-cache and object-model semantics, and discovering four engine defects on
  the way (structure-resource journal replay NPE after reopen, id-addressability after a
  structure update, auto-generated ids unreachable by id after reopen, and the
  `UUID_GENERATOR` field property never auto-generating) — each documented with an
  acceptance-grade disabled test in docs/tasks/2.1.0/06; the facade happy/failure-path
  audit (T-3b) landed as `XdStorageFacadeMethodAuditTest` (11 gap-fill tests; its finding —
  `load(Class,id)` returns null on a missing id while load-by-reference throws — is the
  documented contract).

### Changed

- **Documented API surface** ([28](docs/tasks/2.1.0/28-javadoc-coverage.md)) — every public
  method of the main tree carries javadoc (full contract prose on the published API tier —
  facade, config, annotations, query model, exceptions/metrics/id-generation SPI, with the
  EMBEDDING.md gotchas on the methods themselves; class-level + contract one-liners on the
  machinery tier), the Tier-1 packages gained `package-info` overviews, and the release
  profile's long-deferred doclint promise (RELEASE-PLAN §3) is closed: the release build now
  runs `doclint=missing,syntax` with `failOnWarnings=true`, so the published javadoc jar can
  never silently regress. Coverage gate: `mvn javadoc:javadoc -Ddoclint=missing` green.

- **Journal file naming and placement** ([24](docs/tasks/2.1.0/24-journal-file-naming.md)) —
  journal files live in the `journal` SUBDIRECTORY of their resource's directory
  (`data/<Class>/journal/<base-without-ext>-journal.yaml`, `structure/journal/...`), named with
  a suffix on the extension-less base — a class folder holds only bases, and no stacked
  extensions (`Order-1.yaml` no longer carries an `Order-1.yaml.journal.yaml` twin). Older
  namings are migrated automatically: a 2.0.0-era stacked-named journal (and the pre-subdirectory
  sibling spelling) is replayed and moved into the journal directory at its replay
  (un-checkpointed commits survive the upgrade); when several namings are present the
  journal-directory file wins and the superseded twins are removed (WARN). A journal of a
  resource the session never touches keeps its old name until that resource's next prepare —
  content-safe either way. The journal content stays YAML; journaling itself remains
  YAML-format only (an XML storage refuses `journalWrites` loudly at open, unchanged).

- **Index journaling (W-4a/c)** — the hash id-index commits are journaled
  ([32](docs/tasks/2.1.0/32-w4-write-path-implementation.md), design in
  [W4-DESIGN.md](docs/history/W4-DESIGN.md)): the O(N)-per-commit full-file index rewrite becomes an
  O(delta) append; measured small-write cost at 50 000 objects: **64.9 → 0.13 ms/tx** (the
  write-scaling wall across the design point is gone). A clean shutdown now checkpoints
  every journal — after a clean close, a power loss loses nothing even with
  `durableWrites=false`. Flag: `indexJournalWrites` (default ON after a green full-suite
  soak; `false` restores the legacy full-file rewrite).
- **The README is a landing page** (landed,
  [29](docs/tasks/2.1.0/29-readme-landing-restructure.md)) — the first screen answers
  what-it-is / when-to-take-it / when-not, carries a worked example (entity sketch + save +
  query + reopen) copied line-for-line from the green quickstart test, the comparison mini-table
  vs the close relatives, and the honest write-throughput limitation **with the fix plan**
  ([docs/history/W4-DESIGN.md](docs/history/W4-DESIGN.md)). The deep reference moved
  section-for-section to [docs/GUIDE.md](docs/GUIDE.md) (the README halved); the quickstart
  example's stale known-defect note (BUG-E, fixed in this train) was corrected.
- **Benchmarks in context** (landed,
  [30](docs/tasks/2.1.0/30-benchmarks-context.md)) — BENCHMARKS.md § In context states what the
  numbers measure (ACID multi-resource commits of typed graphs, not raw KV ops) and frames the
  canonical baseline against the field with sourced, dated public figures (RocksDB, Chronicle Map,
  LMDB, MapDB — marketing claims labeled); every canonical scenario family gained an "in real
  terms" reading; the write numbers carry the same limitation + fix-plan link as the README.
  The write-path analysis and the W-4 design round landed on the same train
  ([31](docs/tasks/2.1.0/31-write-path-analysis-design.md),
  [32](docs/tasks/2.1.0/32-w4-write-path-implementation.md) — [W4-DESIGN.md](docs/history/W4-DESIGN.md)).

- **W-4b — search-key logical-op journal** ([49](docs/tasks/2.1.0/49-w4b-search-key-journal.md)):
  search-index key-tree mutations append O(delta) redo per search tree instead of rewriting
  the touched node files — the last O(N) wall in the indexed write path. Flag:
  `searchIndexJournalWrites` (default ON after the soak).
- **W-4c — checkpoint on clean shutdown** ([48](docs/tasks/2.1.0/48-checkpoint-on-shutdown.md)):
  every commit journal is checkpointed at `shutdown()` — after a clean close, a power loss
  loses nothing even with `durableWrites=false`.
- **Track L (MASTER-PLAN) — logging through the SLF4J API; log4j2 test-only.** The library
  now logs via `slf4j-api` — the only logging artifact in its dependency tree (65 KB, no
  dependencies of its own; previously `log4j-core` 2.23.1 (~1.8 MB + CVE surface) arrived
  transitively with a bundled config that logged the engine's per-operation INFO to the
  consumer's stdout). **`log4j-core` is no longer provided** — the backend is the
  application's choice: logback, log4j2 via `log4j-slf4j2-impl`, `slf4j-jdk14`, or none.
  Example consumer configurations (log4j2 + logback, quiet and diagnostic-verbose) ship in
  `docs/examples/`; see EMBEDDING.md § Observability. **Migration:** code that relied on
  log4j2 arriving transitively declares a backend explicitly; an application without any
  backend sees at most SLF4J's single documented "no provider" notice.
- **Quiet-by-default level discipline** (Track L-2). The engine's per-operation INFO lines
  (save/delete/commit/rollback/prepare traces) are demoted to DEBUG; INFO remains for rare
  lifecycle events (storage open/close, journal checkpoint). This addresses the log spam
  observed around the 2.0.0 release: a consumer with a backend now sees lifecycle events
  only, and a consumer without one sees nothing.
- **Nested transactions are NOT RECOMMENDED for load-heavy use** (decision 2026-10-26):
  the nested commit/rollback machinery is a known critical-under-load path; flat
  transactions with explicit compensating code are the recommended pattern. The rework is
  scheduled for 2.2.0 (optional task). The isolation stress test is excluded from the
  gate/release profiles (it stays in the nightly and the RC protocol).
- **The facade load stress test moves to 2.2.0 for investigation**: the failure-cause
  analysis and the write-performance improvement paths for the facade flow are planned
  (docs/tasks/2.2.0/13); the test is excluded from the gate/release profiles.
- **The canonical baseline refreshed for the 2.1.0 feature set** ([43](docs/tasks/2.1.0/43-benchmark-refresh.md)):
  the 2026-11-21 run (23 trials, machine profile pinned, `enableForeignKeys` disclosed) is the
  new reference in BENCHMARKS.md. The honest delta vs 2026-10-24 separates machine drift from
  code (the old revision re-run today): the reads are flat; **the one real code regression is
  `saveAndDeleteIndexedShipWithCrew` at −24%** — the price of the correctness wave (the
  overlay staging + the search-key journal), tracked in the W-4 ledger with the rest of the
  post-release performance backlog.
- **The foreign-key cost is measured canonically** ([50](docs/tasks/2.1.0/50-fk-cost-benchmark.md)):
  the JMH A/B (`enableForeignKeys` on/off + an un-annotated control) is published in
  BENCHMARKS.md § FK A/B and DECISION-GUIDE — the honest verdict is that the FK **write**
  shapes run outside the engine's ≤2× constant-factor band (cascade-save 23–160×, child delete
  12–73×, parent update 1.4–12.5×, scaling linearly with the FK-tree size), while the **read**
  path is free (~1.0×). Enable foreign keys for integrity-critical graphs, not for hot write
  loops; the O(relations) scan behind the linear scaling is the first W-4c post-release item.
- **JDK 21 joins the CI matrix** ([27](docs/tasks/2.1.0/27-jdk21-ci-matrix.md)): the suite is
  verified on Temurin 17 (the gate) and 21 (a parallel CI leg: quick-gate on push/PR, the full
  suite nightly); the shipped bytecode stays Java 8 (`release=8`). See EMBEDDING § JDK matrix.

### Fixed

- **Concurrent writers no longer collapse on the shared index trees** (the TREEOVERLAY
  program, [53](docs/tasks/2.1.0/53-tree-overlay.md)): B+tree key mutations (id-indexes,
  FK trees) stage into the writing transaction's overlay — invisible to others until the
  commit — and apply as a batch at the commit; the commit acquisition order across the
  resource bands is **total** (the tie-break by the resource id), which removed the
  acquisition-deadlock family (the 2.0.x behavior: 10 concurrent writers decayed to
  ~1 tx/s through 12–20 s lock-timeout cycles). Measured (FKBENCH, task 50's conditions):
  10 writers **121–158 tx/s, p99 84–113 ms**, no t=1 regression; the whole stress family
  (MassFill purge audits, the B+tree stress, reopen-after-checkpoint) green ×3.
- **Commit-time conflict revalidation — the lost-update window is closed**
  ([53](docs/tasks/2.1.0/53-tree-overlay.md) LOSTUPD-2): first-committer-wins previously
  fired at stage time only, so a foreign commit landing inside the stage→commit window won
  silently. Phase 1 now re-validates the records the transaction read against the true
  last-commit timestamps: the loser fails **loudly** (the conflict names the record and the
  foreign commit) with the stored data intact — retry = a fresh read in a new transaction.
  Content-based semantics: staged-but-aborted foreign work causes no false conflicts
  (pinned by `XdStorageCommitTimeRevalidationTest`).
- **Mixed-type keys in one index tree no longer throw `ClassCastException`** (A2.3,
  [53](docs/tasks/2.1.0/53-tree-overlay.md)): id-index and FK trees compare keys tolerantly
  (numeric coercion both sides, string fallback) across find/descend/range — a tree holding
  both `Long` and `String` keys (e.g. an FK relation between a UUID-id parent and an
  auto-`Long`-id child) is usable. The typed **range queries keep a designed loudness**: a
  range bound whose type is foreign to the declared field type fails with a clear
  `XdStorageRuntimeException` at query construction (the accidental CCE it replaces was
  worse), and `IN` stays equals-membership. Pinned by `XdStorageMixedKeyFindTest`.


A defect discovered by a train's own work ships with the train that discovered it — the
reopen/defect family below was found and fixed on this train (BUG-B is the one carried
limitation; see Known issues at the end of this section):

- **BUG-A** ([15](docs/tasks/2.1.0/15-commit-journal-replay-npe.md)) — a structure update can
  no longer strand the folder: journal/data records embed `java.lang.Class` values that raw
  `Class.forName` could not resolve for application-loaded entity generations → null identity
  → a replay NPE that made the folder unopenable. Class resolution now goes through the
  metadata registry (any classloader), unresolvable journal upserts are skipped loudly
  (documented recovery), and the codegen shared loader bridges application code sources.
- **BUG-C** ([17](docs/tasks/2.1.0/17-auto-generated-id-reopen-addressability.md)) — numeric
  ids are addressable by id after a reopen: the hash id-index resource's `clInfo` describes
  the RECORD class (`XdStorageHashIndexRecord.objectId`, declared `Object`), so record keys
  loaded from YAML stayed raw strings and every numeric-id lookup missed after reopen
  (String ids masked it for years). Keys are now typed on cache fill; no migration needed
  (on-disk index records were always correct).
- **BUG-D** ([14](docs/tasks/2.1.0/14-uuid-generator-field-property.md)) — `UUID_GENERATOR`
  now generates: the property never activated auto-generation (all three gates covered: both
  id-index resources at save time + the writer's four write-out sites, unified into one
  helper); the mux validates `UUID_GENERATOR` to String ids loudly.
- **DUPKEYS** — MULTI B+trees (duplicate keys AND duplicate (key, record) pairs, the FK
  index trees) are correct: the targeted `delete(key, value)` no longer misses pairs lying
  left of an equal separator (the descent went right on equality; separators are
  non-strict bounds, so duplicates legally sit on both sides) — it searches every candidate
  subtree between the equal separators. Contract: `delete(key, value)` removes ONE
  occurrence (the tree is a multiset); `delete(key)` removes the earliest entry of the key;
  `update(key, value)` replaces every record of the key; duplicates keep insertion order;
  record matching is `equals`, then `Comparable` (incomparable types no longer throw a CCE).
  Thread safety: a MULTI-tree mutation is exclusive — it holds the tree write lock for the
  whole operation and first drains the leaf-chain walks in flight (readers stay parallel to
  each other), so the left-side borrow/merge can neither deadlock against a chain reader nor
  silently skip and leave an underfilled node. The full structural invariant set
  (occupancy, balance, separator bounds, parent pointers, leaf chain, no orphan node, no
  leaked lock) is verified after every operation by `BTreeDuplicatesPropertyTest` (both
  modes, t=2/3/5), `BTreeDuplicatesScenarioTest` and `BTreeDuplicatesConcurrencyStressTest`.
- **PWRLOSS** ([23](docs/tasks/2.1.0/23-power-loss-recovery.md)) — the power-loss story is
  now a verified matrix, a documented recipe, and an explicit default decision: every file
  class × truncation point × config ends in a clean open with a WARN or a loud sentinel
  refusal — **never a silently-partial open** (`XdStoragePowerLossRecoveryMatrixTest`); the
  after-a-power-loss recovery recipe lives in EMBEDDING.md. **The `durableWrites` default was
  re-decided and KEPT OFF**: the fsync write cost (measured ~8× at decision time; the
  canonical 2026-11-21 baseline measures ~95× — the non-fsync path got 24× faster since)
  would falsify the published throughput envelope; the recovery recipe + the one-line
  `durableWrites(true)` escalation cover the durability-sensitive embedder (EMBEDDING §
  After a power loss). Checkpoint-on-clean-shutdown shipped on this train as W-4c (Changed
  above).
- **BUG-E** ([18](docs/tasks/2.1.0/18-bug-search-index-key-types-after-reopen.md)) — FIXED:
  search-index key types are restored at reopen. After a close/open cycle, range, `EQUALS` and
  `count` on a **numeric** search index crashed (`Long` bound vs raw-`String` persisted keys and
  records inside the B+Tree node files). The fix walks each search tree ONCE per reopen
  (CAS-guarded, same lock discipline as the read walk) and restores the key values to the indexed
  class's primary index field type, the object pointers to the entity id-field type, and the index
  records' `primaryIndexValue`/id — the type authority is the declared field type (the BUG-C
  lesson, now a shared `XdStorageKeyTypeRestore` utility). No migration: on-disk keys were always
  written typed. String-keyed indexes were unaffected, which is why every earlier reopen
  regression missed it. Discovered by the FP-11 example app; its quickstart asserts range + count
  after the reopen again.

### Known issues (carried)

- **BUG-B** ([16](docs/tasks/2.1.0/16-id-addressability-after-structure-update.md)) — open,
  refined: the codegen wrapper identity is NAME-based, so two live generations of one entity
  FQCN collide on one wrapper class. Filed with the exact reproduction; generation-aware
  wrapper identity is the design decision to make. Everything else from the defect train
  (BUG-A/C/D/E, DUPKEYS, PWRLOSS) is fixed in this release.

## [2.0.0] — 2026-10-21 (first public release)

The 2.0 engineering campaign is journaled in detail in
[OPTIMIZATION-PLAN.md](docs/history/OPTIMIZATION-PLAN.md) (engine, R-1..R-59),
[SRE-OPTIMIZATION-PLAN.md](docs/history/SRE-OPTIMIZATION-PLAN.md) (S-1..S-5, W-1..W-3, O/C phases),
[CODEGEN-OPTIMIZATION-PLAN.md](docs/history/CODEGEN-OPTIMIZATION-PLAN.md) and
[PERFORMANCE-RECOMMENDATIONS.md](docs/history/PERFORMANCE-RECOMMENDATIONS.md). Highlights below.

### Breaking

- **Package and Maven coordinates renamed**: the library moves from the never-published
  `org.flib.xdstorage` namespace to **`io.github.xdstorage`** — groupId `io.github.xdstorage`,
  artifactId `xdstorage`, root Java package `io.github.xdstorage` (subpackages keep their
  relative structure). Every `import org.flib.xdstorage.…` becomes
  `import io.github.xdstorage.…`; nothing was ever published under the old coordinates,
  so there is no dependency-graph migration — only import renames.
- **`FilesFormat.JSON` removed** (A2/F-5): the constant silently wrote XML content into
  `.json`-named files (the "default" factory is an XML implementation). Code passing
  `FilesFormat.JSON` must switch to `FilesFormat.XML` or `FilesFormat.YAML`. A 1.x folder
  written through the old constant is an XML-format folder with a `.json` extension —
  migrate by renaming `*.json` → `*.xml` inside `data/` and `structure/` and reopening with
  `FilesFormat.XML` (recipe in [EMBEDDING.md](docs/EMBEDDING.md) § Compatibility).
- **YAML readers reject files without the EOF sentinel by default** (S-1). 1.x-era YAML
  folders open with `XdStorageConfig.builder().acceptMissingEofSentinel(true)`; 2.0-created
  folders are unaffected.
- **Version scheme**: pom version moves `2.0` → `2.0.0` (strict semver from now on).

### Added

- **Commit journal** (W-1..W-3): append-only per-transaction journal with O(delta) appends,
  prepare-replay, size-threshold checkpoint, failed-commit compensation; per-transaction
  materialization budget (`txMaterializedObjectsCap`) with loud failure instead of unbounded
  heap; `journalWrites` defaults ON (DATA classes; B+tree infrastructure excluded after a
  soak-caught reopen divergence fix).
- **Operability** (S-phase): exclusive cross-process folder lock (`.xdstorage.lock`); JVM
  shutdown hook + daemon-worker option; loud `XdStorageRuntimeException` after `shutdown()`;
  stale `.tmp` sweep at open with a file-count summary; `XdStorageMetrics`
  (`storage.getMetrics()` / JVM-wide `engineEvents()`).
- **API freeze** (A2): on-disk format marker `.xdstorage.meta` + startup INFO
  ("opened/created storage X, format vN"), legacy-1.x detection and loud rejection of
  folders written by a newer library; `getVersion()` on the public storage interface and
  `XdStorageProvider.getVersion()` (semver from the Maven-filtered version resource).
- **Release engineering** (E-1..E-4, D-3): Apache-2.0 LICENSE, this CHANGELOG, semver
  `2.0.0`, pom metadata (description/url/scm/licenses), `release` profile (sources +
  javadoc jars, GPG signing, Central Portal publish, release-only enforcer rules),
  reproducible builds (`project.build.outputTimestamp`), tag-triggered release workflow,
  Dependabot.

### Changed

- Engine defaults from the configuration study: worker threads **t=64**, fragment size
  **frag=128** ([PERFORMANCE-RECOMMENDATIONS.md](docs/history/PERFORMANCE-RECOMMENDATIONS.md)).
- Wrapper codegen hardened to the JavaBean specification
  ([CODEGEN-OPTIMIZATION-PLAN.md](docs/history/CODEGEN-OPTIMIZATION-PLAN.md)).
- Test suite: ~706 tests (up from ~120 at the 2.0 campaign start), stress/JMH families
  included; benchmarks and baselines in [BENCHMARKS.md](docs/BENCHMARKS.md); flake ledger in
  [FLAKY.md](docs/history/FLAKY.md) (one documented, tolerated full-suite-load row → Track B3).

### Fixed

- **Track A flake families** (R-54..R-58): facade-storm, GraphPhantom and Xml purge flakes
  resolved — 10/10 all-stress gate, full suite green; 13 regression pins (`333e864`).
- **StackOverflowError on deep B+trees** (R-59): iterative leaf-chain walk in
  `node.read/find`.
- **Reopen divergence** (R-53): commit journal now covers DATA classes only (B+tree
  infrastructure exclusion), caught by a 24h soak.
- Full engine journal: R-1..R-59 in [OPTIMIZATION-PLAN.md](docs/history/OPTIMIZATION-PLAN.md).
  (The reopen defect family BUG-A/C/D/E and the FK/defect-train fixes of 2.1.0 live in the
  [Unreleased] section above — they were discovered and shipped after this release.)

## [1.x] — historical (never tagged)

Pre-history: no tagged releases; on-disk format v1. Notable arcs from the git log: XML
storage core, B+tree secondary indexes and hardening, search engine, YAML format
introduction, wrapper codegen (simple/unmodifiable/observable), resource cache, MVCC
snapshot isolation, PostgreSQL support removed. 1.x folders open in 2.0 per the
compatibility matrix in [EMBEDDING.md](docs/EMBEDDING.md).

[2.0.0]: https://github.com/xdstorage/xdstorage/releases/tag/v2.0.0
