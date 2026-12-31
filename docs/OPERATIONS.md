# OPERATIONS — the senior-java estate runbook

*Task 17 A4. The audience = any agent or human operating the ecosystem. The
rule of this doc: every procedure = verified on the live estate (the drills of
2026-12-28); nothing here = theory.*

## The ecosystem at a glance

| Leg | Port | Process | Role |
|---|---|---|---|
| The writer (the seat holder) | :18100 | `XdToolsCli sidecar <folder> --port 18100 --write` under `sidecar_supervisor.sh` | the ONLY writable open of the base (the OS lock); the REST + the write seat |
| The MCP leg | :9912 | `XdToolsCli mcp <folder> --write` via `mcp_bridge_supervisor.sh` → mcp-proxy | the readOnlyMount + the write relay to the seat |
| The CORS bridge | :9913 | `python3 scripts/mcp_cors_bridge.py -u` | the browser clients; the client URL = `http://127.0.0.1:9913/mcp` |

The base folder: `/home/evgeny/xdstorage-bases/senior-java` (the override =
`SENIOR_JAVA_FOLDER` for the launcher).

## Daily operations

Everything goes through **one command** (from the repo root):

```bash
scripts/ecosystem.sh start|stop|status|restart
```

- `start` — refuses honestly if any supervisor loop or bare writer already
  runs (THE DEDUP: the stacked supervisor loops once respawned the legs from
  an old jar mid-window — 2026-12-28). The legs come up in the order: the
  writer → the MCP → the bridge, each probed before the next.
- `stop` — kills THE SUPERVISORS FIRST (both kinds: they respawn their legs in
  2s otherwise), then the legs, then the proxies; the force pass last.
  Reports `STOPPED clean` (0 processes) or names the leftovers.
- `status` — the process counts, the three ports, and the live probes
  (`fts-status` on :18100, `initialize` through :9913).
- `restart` = stop + start.

## The healthy state

```
sidecar supervisors: 1   mcp supervisors: 1   cors bridge: 1
:18100 LISTENING  :9912 LISTENING  :9913 LISTENING
{"documentCount":N,"state":"BUILT",...}
MCP via CORS: http=200
```

`documentCount` = the DISTINCT documents the FTS delta holds (the honest
count — the tombstoned base postings excluded; see the task 16/76b7d5c0
fix). It grows with the writes; `BUILT` = the index serves.

## The monitoring and the existing tooling

*The metrics/logs/alerts detail = [OBSERVABILITY.md](OBSERVABILITY.md) — the
`/metrics` fields, the log families, the alert conditions + the drills.*

The estate = TWO supervision layers (the honest inventory):

1. **The supervisor loops** (task 17 A1, the senior-java estate): the writer
   + the MCP legs restart on death (2s); the launcher = `ecosystem.sh`.
2. **`scripts/stack_watchdog.sh`** (task 2.3.0/46 ECOSTAB): the DEEP probes
   (the port up but the service dead = the detect + the restart), the zombie
   hygiene (the duplicate sidecars on one folder = the oldest killed, the
   seat-holder priority), the crash-loop quarantine (≥5 restarts/900s = the
   restarts stopped until `clear-quarantine`), the stale-jar guard (the jar
   mtime vs the process start). **RE-POINTED to the senior-java chain
   (18100/9912/9913, task 17 A4.5)** — the layers compose: the supervisor
   loops = the fast restart, the watchdog = the deep probes (the DEAD-BUT-UP
   = the port held while /health is dead — the case the restart loop cannot
   see; it CONT/TERM/KILLs — a SIGSTOPPED process swallows plain SIGTERM)
   + the crash-loop quarantine (≥5 restarts/15min = stopped until
   `stack_watchdog.sh clear-quarantine <svc>`) + the stale-jar guard. Run
   `stack_watchdog.sh` (the daemon, 60s) or `once`/`status`.

**The backup tool exists**: `scripts/run_all.sh <base-folder> [sidecar-port]
--with-backup` — the quiescent `backupTo` snapshot BEFORE the stack starts
+ the rotation (keep 7, `~/kb-backups/`). The phase C1 (the scheduled
backups + the restore drill) = industrializing this path.

## The failure playbook

### The writer died (the kill, the OOM, the crash)

**Auto-heals.** The supervisor loop respawns in 2s; the OS folder lock dies
with the process (a `FileLock`, not a file flag — no stale-lock cleanup
exists or needed); the restart opens the base and the recovery folds replay
the journals. **Verified: kill -9 mid-life → self-heal ≤ 12s, every COMMITTED
write survives** (the uncommitted tx = rolled back by the engine, per the
crash-safety pins). Nothing to do unless `status` shows the loop dead — then
`ecosystem.sh start`.

### `XdStorageInUseException` on the open

A second WRITER on the same folder refused — by design (the single-writer
contract). The lock holder = the running sidecar/MCP leg: find it
(`ps -eo pid,cmd | grep XdToolsCli`), stop through `ecosystem.sh stop` if the
new writer should take over. The `.xdstorage.lock` FILE on disk = harmless
after the holder's death (the OS lock = released with the process); do NOT
delete it manually.

### `the fresh-read relay failed (...) — answering from the LOCAL MOUNT`

The MCP leg's relay to the fresh writer timed out (the writer busy/dead);
the answer = the local-mount snapshot + the freshness caveat in the content.
Retry for the freshest view; if persistent → `ecosystem.sh status` (the
writer leg down?).

### `the KB write relay failed — the write NOT executed`

The write relay to the seat failed — **the write did NOT happen** (the
single-writer seat: the MCP never writes locally). Retry when the seat
holder is free; if persistent → `ecosystem.sh status`.

### The MCP client sees 0 tools / the NetworkError

- The browser clients must use `:9913/mcp` (the CORS bridge), never `:9912`
  (no CORS headers on the raw proxy).
- The `tools/list` = after `initialize` + `notifications/initialized` with
  the `mcp-session-id` header echoed (the session dance). The extraction
  trap: `grep -i mcp-session-id` also matches the CORS Expose-Headers line —
  match the header prefix exactly (`^mcp-session-id:`).

### The FTS answers zero / the count looks wrong

- Check `storage_fts_status {class}`: BUILT + the fields + the count.
- The body words live on `DocumentEntry.searchText` (the mirror of the
  paragraph bodies) — search the doc class, never the paragraph class
  (the honest zero carries the mirror hint).
- A wrong `index=` name refuses loudly with `valid_index_names` (2.4.0);
  omit `index=` for the cross-index search.
- The overview surfaces (`memory_labels`, `memory_recent`) = the FOLDED view;
  the fresh writes = visible to the deep reads immediately.

### The id-path write refuses («does not exists in index keys»)

The primary id-index divergence (the incident era). `rebuild-index` heals
the SEARCH indexes only. The proven healer = **the export-import rebuild**:
`export-json` → the fresh folder → `import-data` (the references, the
recursive collections, the dedup, the parent-last ordering — all in the
importer). See the task 16 file for the full incident anatomy.

### The upgrade (a new version)

```bash
mvn -f tools/xdstorage-tools/pom.xml package -DskipTests
# NEVER rebuild the jar while the chain runs — the running JVMs' classpath
# breaks (NoClassDefFoundError in the handlers; the 2026-12-28 trap)
scripts/ecosystem.sh deploy     # assemble deploy/current (the previous = preserved as deploy/<ts>)
scripts/ecosystem.sh restart    # the window: stop → the legs from deploy/current → the probes
scripts/ecosystem.sh status     # the probes green before the hands-off
```

The runtime NEVER touches target/ or .m2 — the legs run from
`deploy/current/` (verified via /proc/cmdline). **The rollback**: move the
preserved `deploy/<ts>` back to `deploy/current` + `restart`.

## The hard rules (the burned fingers)

1. **The supervisors die before the legs** — always (`ecosystem.sh stop`
   encodes it; manual ops must too).
2. **The jar rebuild = the maintenance window** — never a background step
   under the live chain.
3. **`MCP_UPSTREAM` = the FULL URL with the scheme** (`http://127.0.0.1:9912`)
   — the bare `:9912` = the per-request ValueError → the RST storm that
   looks like the dead port on a live LISTEN.
4. **The python servers run with `-u`** — the buffered stdout = the empty log
   during the diagnosis.
5. **The base stays UP** — the maintenance windows = short, the restarts =
   the same shapes, the probes green before the hands-off.
6. **The loader's hygiene** (docs/AGENT-ACCESS-GUIDE.md R6.5): the honest
   attribution, the two-source rule for the engine facts, the canaries kept
   out of the base.

## The index durability (the task 18 flip)

The search-index inserts = JOURNALED (the W-4b layer = ON since the flip):
the writes survive the writer death — the by_slug seeks answer after the
crash restarts (the replay-at-prepare). THE SYMPTOM OF THE OLD ERA (the
pre-flip bases): the slug reads = false while the by-id = found → THE
REMEDY = `rebuild-index <folder> <class> <index>` (the full heal, the
walk-complete). After any rebuild = restart the ecosystem (the index =
reloaded fresh). The index journals = the rotation by the size threshold
(16MB = the checkpoint fold).

## The backups and the restore

```bash
scripts/ecosystem.sh backup               # the HOT snapshot (the lock-free, live)
scripts/ecosystem.sh restart --with-backup  # the QUIESCENT full-fidelity copy at the stop
scripts/restore-drill.sh [snapshot-dir]   # the restore rehearsal + the parity + the RTO
```

The hot snapshot = the record-file read (the freshness = the base minus the
un-folded journals — the journalBytes recorded in the MANIFEST, the alert =
the fold lag). The quiescent = the backupTo folder copy = the full fidelity.
The restore = `import-data` (the drill = the proof). The rotation = keep 7;
the offsite = BACKUP_OFFSITE_DIR. The scheduled cadence = the operator's cron
(every slot costs a snapshot dir; the drill after any restore-path change).
THE CRASH-SOAK TOOL: `scripts/c3-soak.sh <base-folder> [cycles]` (the task
17 C3, the default 20) — the N cycles of [the committed write → kill -9 the
writer → the self-restart → the verify] on a base COPY (never the live
estate); the verdict = every committed write survives + the inspect clean
(the ORPHANED/SEARCH-INDEX journal notes = the designed un-checkpointed
litter = acceptable; the COUNT MISMATCH = the escalation to the rebuild +
the escalation path). RUN after any durability-code change.

## The escalation

The unhealable state (the ghost zone, the by_id divergence, the irreparable
index): the export-import rebuild = the last resort, proven on senior-java
(109 records, 0 failures, 2026-12-28). The old folder = kept as the backup
(`*-broken-backup`). The task 17 C1/C2 (the scheduled backups + the restore
drill) = the pending industrialization of this path.

## The honest boundaries

- The single writer per base = the design (the scaling = the per-base
  fan-out). LIMITATIONS.md = the contract.
- The overview surfaces = the folded view until the next fold.
- This doc covers senior-java; the other bases = the same shapes, the other
  folders/ports (`scripts/ecosystem.sh` = parameterizable via
  `SENIOR_JAVA_FOLDER`).

## THE WEDGE RUNBOOK — зависший сайдкар (живой случай 2026-12-31)

**Симптом**: порт держится, процесс жив, `/health` молчит (таймауты, не 503) —
десятки минут. Память и диск в норме. Отказов в логах нет (тишина = часть
симптома).

**ДИАГНОСТИКА (порядок обязателен — урок 2026-12-31: процесс убили БЕЗ дампа,
посмертная причина осталась нераскрытой):**
1. `jcmd <pid> Thread.print > /tmp/wedge-dump-$(date +%s).log` — ДО любого kill'а.
   Это единственная улика, переживающая смерть процесса. Если процесс в
   SIGSTOP — сначала `kill -CONT`.
2. `cat /home/evgeny/xdstorage-backups/../xdstorage-logs/ops.log` — хвост
   (тишина seat'а в окне = сама улика; у живого случая окно 04:59–05:08 не
   имело ни одной записи).
3. `ls /tmp/mcp-supervisor.log /tmp/sidecar-supervisor.log` —
   **с 2026-12-31 эти логи пишутся в APPEND** (пересборка `ecosystem.sh`).
   До этого рестарт обрезал их — crash-loop MCP (3 маунта за 13 мин в живом
   случае) стёр собственные доказательства.
4. `dmesg -T | grep -i oom` — OOM-killer фиксируется ядром.

**ВОССТАНОВЛЕНИЕ**: `kill -CONT` → дамп → `kill` → `kill -9` → супервизор
перезапускает ногу сам (≤12 с). Или `stack_watchdog.sh` — он теперь снимает
дамп перед kill'ом автоматически.

**РАССЛЕДОВАННЫЙ СЛУЧАЙ (неполный, честно)**: живой wedge 2026-12-31 ~05:00 —
seat молчал 90+ с при пустом WARN-логе; параллельно MCP-джава перезапускалась
3× за 13 мин (маунты 04:55/04:59/05:08) с `CORRUPT (5 findings)` верификатора.
Улики стёрты: supervisor-логи обрезаны рестартом, thread dump не снят, OOM
исключён (dmesg чист). Уроки зафиксированы: дамп до kill'а, append-логи.
