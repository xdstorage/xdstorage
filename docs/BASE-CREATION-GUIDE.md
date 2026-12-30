# Creating a new base — the declarative contract

*Every base must declare WHAT it exists for, HOW to work with it, and HOW to
work together with the other agents. The contract is enforced at the birth:
the first write ASKS for the purpose, the surfaces warn loudly until it lands.*
(2.4.0 train; the collab task base-declarative-contract, the owner's order
2026-12-30.)

## The two creation paths

### Path A — the deliberate init (recommended for a fresh base)

```bash
xdstorage-tools base-init <folder> --purpose "what this base exists for"
```

- The purpose is **REQUIRED** — without it the command refuses honestly
  (exit 2, the recipe in the message). A base without a declared purpose is a
  liability, not an asset.
- The purpose lands as the **common project's description** — the base's
  identity card; every surface reads it from there.
- The init creates the two standard GUIDE documents (the idempotent re-run
  skips the existing slugs, the purpose updates):
  - `api-guide` — how to work with THIS base: the reads discipline
    (labels → search → read), the gated writes, the api map as the one-call
    orientation, the folded-view trap;
  - `collab-protocol` — how to work together: the roles, the zones, the state
    model, the interop announcements, the verification discipline (below).

### Path B — the organic birth (the first write asks)

The base also births through the first write (`memory_write`,
`memory_task_add`):

- with `purpose: "…"` — the purpose lands as the project description right at
  the birth; the write answer echoes `"base_purpose"`;
- without it — the project births with the loud **not-declared marker**, and
  the write answer carries `base_purpose_hint` (the recipe: pass `purpose=…`
  on any write, or run `base-init`). The declaration is accepted at ANY later
  write — the marker description upgrades in place.

The agent-facing contract (what a session sees at `initialize`, at `/health`
and in the api map): the purpose first, then the collab pointers; the absence
warns loudly — never a silent blank. Declare it before the serious writes.

## The state model (declared in `collab-protocol`)

The task statuses ARE the state — no separate tracker:

| status | meaning | how to tell |
|---|---|---|
| `OPEN` | QUEUED — nobody works on it | `memory_tasks {status:"OPEN"}` = the queue |
| `WIP` | IN PROGRESS — exactly one owner | the `status_note` names the owner and the start date («started 2026-12-30, role/session») |
| `DONE` | CLOSED — only WITH the verification | the `status_note` carries the date, the commit hash, the verification command and its result; DONE without the verification is not accepted |
| `ARCHIVED` | FROZEN — out of the working set | kept for the history |

THE PARALLEL work: the tasks carry the ROLE labels (who owns the kind of
work); the roles run in parallel on the disjoint zones; the coordination
lives in the PLAN documents (one entry point, the task index, the
verification journal) — not in the chats.

THE ZONES: each zone has exactly one writer; the cross-zone need = a NEW TASK
with the other role's label, never a direct edit; the exceptions live IN THE
TASK TEXT (the specific beats the general only when written).

THE ANNOUNCEMENTS: the interop log — `interop_log_write {author, slug,
message}`, the slug convention `collab-<task>-start` / `collab-<task>-done`.
THE VERIFICATION: the closing party writes the verification into the
status_note; the OTHER role re-verifies independently and appends the
verdict; a divergence = a new regression task.

## Running the base as a service (the ops shape)

The agent-facing deployment = three legs (the senior-java chain shape; the
ports and the folder are the script defaults):

```bash
scripts/ecosystem.sh start     # the sidecar (the --write seat, :18100)
                               # + the MCP with the write relay (:9912)
                               # + the CORS bridge for the browser clients (:9913)
scripts/ecosystem.sh status    # the processes, the ports, the probes
scripts/ecosystem.sh stop
```

**THE BASES THAT NEVER USE THE TEXT SEARCH pay nothing**: the sidecar launch
gains `--no-fts` (= `ftsEnabled(false)`) — the writes skip the embeds and the
term catalogues entirely, the full-text queries refuse honestly (`DISABLED`
+ the heal recipe), the records stay fully readable and writable. The
measured effect: ×7.5 the swarm throughput, the RMW p50 −89% — the numbers:
[PERFORMANCE](PERFORMANCE.md) (the FTS-off mode section). The re-enable +
`fts-rebuild` heals the index for the records written in the dark.

- The seat (the sidecar) is the ONLY writer holding the folder; the MCP mounts
  read-only and RELAYS the write verbs to the seat — including the interop
  verbs, so a non-seat session can coordinate.
- The seat sidecar declares the interop model classes at open
  (`AgentInterOpLogEntry`, `AgentInterOpMemoryEntry`) — the coordination log
  works from the first boot, no bootstrap records.
- The upgrades: `scripts/ecosystem.sh deploy` (the versioned
  `deploy/current/`, the previous preserved for the rollback) + `restart`.

## The embedded path (the Java application)

`XdStorageProvider.newOrGetFileStorage(...)` — the open over an empty folder
creates the base (see [GUIDE](GUIDE.md)). The declarative contract rides the
same primitives: the first write through the KB surfaces asks the purpose the
same way; `XdBaseContract.init(storage, folder, purpose)` is the programmatic
base-init.

## The honest limits

- The legacy bases (created before the contract) carry no purpose — the
  surfaces warn until `base-init` (or the first write with `purpose=`)
  declares it; nothing breaks, the ask just keeps riding.
- The overview surfaces (labels/recent) serve the folded view — the fresh
  writes may be invisible there until the fold; check the fresh writes through
  the deep surfaces (`memory_read`, the full-text search). See
  [LIMITATIONS](LIMITATIONS.md) R6.6.
