# XdStorage for AI agents — the tools, the JSON, the recipes

The practical guide for an AI agent (or its operator) adopting XdStorage as the local
memory store. The contract document: every command line here is a runnable string, every
exit code is the pinned contract. The prose-level story lives in the
[README](../README.md); the operational contract in [EMBEDDING](EMBEDDING.md); this guide is
the agent-facing distillation.

## 1. Adopt in one command

The whole path — build from source → author a schema → create a storage → write →
generate the wrappers → drive every CLI command → the adverse checks — is one fail-fast
script:

    bash scripts/agent-lifecycle.sh          # VOL=small (1,440 records); VOL=large for ×10

It is self-contained: nothing downloads from Central — the script installs the engine
from the working tree, builds the shaded CLI jar from the module, compiles the fixture
entities against the result. Every step asserts; the script dies loudly on the first
miss (18 assertions across six phases). The same script runs as a CI job
(`agent-lifecycle`) on every push/PR — the green job is the adoption path's continuous
proof.

## 2. The tools: one jar, the subcommand family, one exit contract

    java -jar xdstorage-tools-2.2.0.jar <command> [args] [--json]

The shaded jar is self-contained (`tools/xdstorage-tools`, on Maven Central as
`io.github.xdstorage:xdstorage-tools`). **The exit contract is uniform** — the agent
automates on it: `0` = success/no work · `1` = actionable findings · `2` = usage error ·
`3` = storage/generation failure. `--json` on `verify`/`inspect`/`recipe`/`schema-diff`
= the machine-readable output.

| command | what it does | the agent's reading |
|---|---|---|
| `verify <folder>` | the read-only integrity walk | exit 0 = open and move on; exit 1 = read the findings, run `recipe` |
| `inspect <folder> [--json]` | the survey: the per-class counts, the format marker | the memory-state reading (see §3) |
| `describe <folder> [--json]` | the MODEL.yaml: the classes, the fields, the types, the enum values, the relations, the indexes, the fragment/id-block notes | WHAT the data is before touching it; exit 1 = no model yet (the recipe: open the folder once with the entity classes on the classpath — the engine writes MODEL.yaml at the open) |
| `export-data <folder> <out>` | the RECORDS as JSON, per class, the fields as stored | a point-in-time snapshot read (no lock, no engine open); the counts match `inspect` on a healthy folder |
| `import-data <folder> <export-json> [--batch=N]` | the record-level RESTORE of an export-data snapshot: the ids preserved, one tx per batch (the default 50), the failed record aborts its batch (the class/index/cause in the report), the batches after it continue | **the FTS auto-embeds on every save** — the restored base is searchable right away; the folder must be free of the lock |
| `fts-rebuild <folder> [--batch=N]` | the bulk re-embed of the FTS-declaring classes (per the MODEL inventory): the load-all + the update() walk | the analyzer/tokenizer-change migration, the stale-index heal; the measured: 412 records ≈ 90 s at the batch 50 |
| `scripts/mcp-ping.sh [base]` | the per-layer MCP-chain verdict: the sidecar /health → the SSE bridge → the CORS initialize → the stdio tools/list | run WITHOUT the base = the HTTP layers only; the base arg = + the stdio layer (the folder must be lock-free) |
| `export-json <folder> <out>` | the SURVEY as a JSON file | the counts/verdict file-form — the records live in `export-data` |
| `backup <src> <dest>` | the quiesced self-contained copy | the per-agent fan-out (§5) |
| `recipe <folder>` | every finding → the concrete steps | the recovery plan (do not execute blindly — the destructive steps stay yours) |
| `migrate <folder> [flags]` | the migration recipe | dry-run first (the default) |
| `schema-diff <a> <b> [--json]` | the two-folder schema comparison | the pre-upgrade check |
| `compact <folder> [name]` | force-checkpoint every journal | after big batches, before copying |
| `generate-wrappers [flags]` | the build-time wrapper generation | the build step, not an agent tool |
| `sidecar <folder> [--port N] [--bind ADDR] [--write]` | the read-only HTTP over ONE open storage (AGENTSIDECAR 13): /health /model /inspect /export /query + the gated `POST /write` behind `--write`; the bind = the LOOPBACK by default | `curl` is the whole client — any language, no Java at the caller; the full contract: [AGENT-ACCESS-GUIDE](AGENT-ACCESS-GUIDE.md) |
| `mcp <folder> [--write]` | the Model Context Protocol server over stdio (MCPGATE 26): the storage_* tools an agent runtime mounts by config | the same trust gate; `storage_write` present only behind `--write`; the guide above |
| `shell [<folder>] [--write]` | the interactive session over ONE open storage (DBSHELL 14 + SHELLQL 25): open/close/status, classes/schema, the use-context with the bare f/g/c, the where-language (= != < > <= >= ~, the AND, the seek/full-scan plan), verify/backup in-session, edit behind `--write` | the fast poke around without the JVM starts; read-only by default — the hands read, the engine writes; **the full contract: [SHELL-GUIDE](SHELL-GUIDE.md)**; the entity classes of f/g/c/edit must be on the classpath (the rebuild-index contract) |

Every command is read-only except `backup`/`compact`/`migrate`/`generate-wrappers` (the
explicit-write family). The shaded tools jar carries its own SLF4J NOP provider — the
invocations print the command's own lines and nothing else (DATACLI 83; the engine's
INFO logs stay out of the tools output). The read-only ones take no locks and leave the folder
byte-identical — pinned by the no-file-touched test.

## 3. Reading `inspect --json`: the live counts

```json
{ "folder": "…", "verdict": "OK", "formatVersion": "3",
  "classes": [ { "class": "Note",
                 "records": 40, "indexEntries": 40,
                 "journalRecords": 0, "estimatedRecords": 40 } ],
  "findings": [] }
```

- **`records`** = the checkpointed BASE files' count (the pinned meaning).
- **`journalRecords`** = what the commit journals carry on top (the replay-net
  estimate: the distinct UPSERT ids minus the DELETE ids, read from the journals'
  texts; the index journals excluded).
- **`estimatedRecords`** = `records + journalRecords` — THE number an agent should
  reason from.
- **On a LIVE folder** (the writer holds the lock): the `findings` carry `IN USE: a
  live storage holds the folder lock — the results are unreliable`. The live numbers
  are estimates; the closed-folder numbers are exact. The rule: **prefer the
  closed-folder inspect; on a live folder trust `estimatedRecords` + the IN USE
  marker, never `records` alone.**
- `verdict: WARNINGS` = readable with the findings as the context; `CORRUPT` = run
  `recipe` and follow it.

## 4. The trust model: what opens, what refuses

The data files carry class names the engine instantiates — the gate resolves the
OPENED FOLDER's declared classes only:

- **Your own classes always open**: every class you name through the public API vouches
  for its own object graph — the entity types reachable through its persisted fields
  (the nested collections, the back-links) are trusted automatically, cycle-safe.
- **A foreign class name refuses LOUDLY**, naming the class:
  `TRUST BOUNDARY: the data file references the class 'X' which is NOT declared in this
  storage…`. The refusal is the typed `XdStorageTrustBoundaryException` — a security
  decision, never disguised as damage.
- **The escape hatches**: `XdStorageConfig.builder().trustedClasses(Class…)` — the
  explicit registration for the types no closure can derive (the runtime subtypes
  behind an `Object`-declared field); `allowForeignClasses(true)` — the deliberate
  foreign-folder reads (a runtime-wide sticky flag: it does not revoke until the
  restart).
- **The containers and the JDK vocabulary are gated too** (2.2.0/61): a container
  block's class token names an undeclared class → the refusal BEFORE instantiation;
  the JDK `Collection`/`Map` types read in every format by type; a forged empty
  directory whitelists nothing.

The read-only inspection instantiates NOTHING — an agent can survey an attacker-crafted
folder and get findings, not code execution.

## 5. Several agents, one storage

- **ONE writer** (the application holding the folder lock) + **N lock-free
  inspectors** (the CLI, §2) — the supported topology.
- **The second writer refuses loudly** with the holder's identity:
  `XdStorageInUseException: … locked by another process (lock file says: pid=…)`. That
  pid is the coordination signal: wait for the holder's close, retry.
- **The exception surface is contracted (EXSURF 78):** the storage operations
  (`save`/`update`/`load`/`delete` and the reads) throw ONLY the checked
  `XdStorageException`; `commit`/`rollback` and the lifecycle throw ONLY the unchecked
  `XdStorageRuntimeException`; the collection loads answer an empty collection, never null.
  Catch `XdStorageException` around the operations and roll back — the flow works by contract.
  The full table: [EMBEDDING.md](EMBEDDING.md) § The exception-surface contract.
- **Search reads are READ COMMITTED over concurrent writes (2.2.0):** a `find`/`count`
  may include a record another agent has saved but not yet committed. For the
  strictly-committed state, search after the other agent's save settles (the folder
  lock in §5 sequences the writers anyway). The full query semantics (the types ×
  criteria matrix, the enum rules, the recipes): [SEARCH-GUIDE.md](SEARCH-GUIDE.md).
- **The child-search join and the independent children (2.2.0):** the join (a parent
  found through a value on its children) follows the children's updates in BOTH
  directions as of CHILDPROP 77 — a child's own `update` refreshes the referencing
  parents' search answers (via the FK relation tree), and the parent's own re-save
  keeps the children's copies (the reference stubs resolve to the real records).
  Deleting a child through its own `delete` refuses loudly at the commit (the FK
  veto) while the parent still references it — remove children through the parent's
  update. The full semantics: [SEARCH-GUIDE.md](SEARCH-GUIDE.md) § Searching
  through children.
- **The fan-out per agent**: `backup src dest` — each agent gets its own
  self-contained copy; zero contention on the source.
- **The hand-off**: the writer closes → the next writer opens. The multi-writer is
  explicitly out of scope (the design round = tasks 09/20).

## 6. The recovery recipes

- `recipe <folder>` = the automated first step: every verify finding → the concrete
  steps (the backup-first rule included). The destructive steps stay with the operator.
- **The torn id-index** opens REPAIRED (2.2.0/55): the journal replays; the emptied
  journal → the index rebuilds from the data fragments (durable). No manual repair.
- **A torn SEARCH tree self-heals** (2.2.0/62, landed): the first `find` detects the
  torn-IO family and rebuilds the tree pair from the data fragments — walk-first (a
  destroyed data side still refuses loudly), either tree torn = both reset, durable
  across the reopens. No manual repair, no backup restore for the search side. The
  recipes: [SEARCH-GUIDE.md](SEARCH-GUIDE.md) § The lifecycle recipes.
- **A torn commit-journal tail** opens clean (the last unterminated block discarded —
  that transaction never reached its point of no return). An EMPTY commit journal =
  the healthy retained-nothing state (verify knows it).
- **The tab-indented legacy files** (pre-2.2.0): verify names them; the rewrite at the
  next write migrates them to the canonical space indent.

## 6a. The old enum-index folders (pre-2.2.0-RC) — heal at the first search

A folder whose enum search index was laid out by a pre-2.2.0-RC engine opens with a loud
WARNING («the tree is laid out in an order that disagrees with its serving comparator») and
the FIRST `find` through that index rebuilds it from the records in place — ids and
timestamps intact, durable across the reopen (docs/tasks/2.3.0/08 TME10–12). Until that
first find: the single-status searches answer wrongly and the unreachable records refuse
their writes (the application names them and the way out); the union/IN paths serve.
`inspect` reports the folder's record/index counts per class and flags a class whose
records are gone while the indexes still list entries (RECORDS GONE). Known open: the
search may still answer records from a surviving source after the data directory is
removed by hand (E12-b, the task file) — do not treat such an answer as the records
being whole.

## 6b. The restart trap and the FTS class drill (QWENFIXES 68, from id=2008)

**The stack restarts UNDER an agent session**: the watchdog (ECOSTAB) restarts the
dead services — an agent mid-work sees the dead tools for a minute and the MCP client
hits the reconnect (in some clients = the session toggle, the operator's action). The
signal: the launcher writes `/tmp/xdstore-stack-state` (`RESTARTING …` at the run's
start, the watchdog logs `RESTORED` per service); `/tmp/stack-watchdog.log` = the full
history. On the dead tools: wait ~60s, reconnect, retry — the base itself survives
(the journals + the self-recovery; the write in flight = cut as a crash cuts it, one
WARN names it).

**The write visibility on the read mounts**: a record written through the write seat
lands in the commit journal — the read-only mounts (the MCP children opened earlier)
see the base AS OF THEIR OPEN until the checkpoint (`compact`). An agent that writes
and then re-reads through a DIFFERENT process: run `compact` (the maintenance) or
re-open the mount. The same-session reads see the writes immediately.

**Which class under which search (the FTS class drill)**: the documents (the
experience/the guide/the note) → `DocumentEntry` — its `searchText` mirror covers
THE PARAGRAPH BODIES too; the tasks → `TaskEntry` (`title/labels/searchText`); the
paragraphs are NOT indexed separately (the search pointer = the owner class). The
empty answer = try the other class (or the class-less fulltext through the sidecar
`/fts`), not «the base has no such thing».

## 7. The limitations

- The live-folder counts are ESTIMATES (see §3); the closed-folder numbers are exact.
- Enum RANGE bounds refuse loudly in both forms (the name-alphabetical tree order vs
  the declaration ordinal would disagree — [SEARCH-GUIDE.md](SEARCH-GUIDE.md) § The enum
  semantics; the order-contract API = 2.3.0/01). EQUALS and IN answer in both the
  constant and the name-string forms.
- The multi-writer = out of scope (09/20).
- The runtime `allowForeignClasses` flag is sticky until the JVM restarts — set it once
  at the startup, not per-folder.

## 8. The sources (the writer's cross-checks)

Every fact above cross-checks against: `java -jar xdstorage-tools-2.2.0.jar --help`
(the command catalog), the task-56 contract pins (`XdToolsCliContractPinTest`), the
task-59 live-counts pins (`XdStorageAgentLiveCountsPinTest`), the task-57 lifecycle
script (the runnable adoption), the task-37/61 trust pins, the task-55 recovery pins.
The guide's claims = the pinned claims; when a pin changes, this guide changes.
