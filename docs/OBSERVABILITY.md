# OBSERVABILITY — the metrics, the logs, the alerts

*Task 17 B1–B3. The subpage of [OPERATIONS](OPERATIONS.md). Everything here =
verified by the drills of 2026-12-29 (the acceptance = the injected fault moves
the signal).*

## `/metrics` — the writer's numbers (B1)

`GET http://127.0.0.1:18100/metrics` — the cheap always-safe JSON (no verify
walk, no model parse; served even when the server saturates — the observability
probes never back off, together with `/health`):

| field | meaning |
|---|---|
| `uptimeMs` | the writer process age |
| `counters.total` / `errors` | all the requests / the ≥400 answers |
| `counters.byRoute` | the per-path hits (`/fts`, `/write`, …) |
| `write.count` / `write.avgMs` | the committed writes + the honest average latency (the p99 histogram = the future follow-up) |
| `journalBytes.<Class>` | **THE FOLD-LAG PROXY**: the per-class journal directory size — the growing journal = the writes awaiting the next fold |

The honest boundaries: the exact FTS-delta document count needs the engine
exposure (the follow-up; the journal bytes = the proxy); the lock-waits = not
surfaced (the engine internals).

## The logs (B2)

The ecosystem processes log to **`~/xdstorage-logs/ops.log`** — the rotated
file (10MB × 5, 100MB cap; `ops.<date>.<i>.log`), WARN+ also rides stderr (the
supervisor logs = the liveness tail). The stdout NEVER carries logs — the MCP
leg's stdout = the JSON-RPC protocol channel.

The families = the logger names in the brackets: `[i.g.x.XdStorageFolderLock]`
= the lock family, the relay lines = `relay-failures.log` (below), the FTS
family = the `fts` loggers. The wiring: `scripts/config/logback-ops.xml`
deployed into `deploy/current/`, wired by the supervisors via
`-Dlogback.configurationFile`.

⚠ **THE PROVIDER SWAP**: the tools jar ships a NOP SLF4J provider (DATACLI
83 — the CLI = silent). The deployment STRIPS the NOP registration from the
deployed jar — the logback (libs/) becomes the backend and the ops config
applies. Without the swap the logs = silently swallowed (the live finding:
the ops.log never appeared until the strip).

**`relay-failures.log`** — the one line per the relay failure
(`<epoch-ms> <kind> <message>`), written by the MCP leg (task 17 B3) — the
rate-consumable by the watchdog.

## The alerts (B3)

`stack_watchdog.sh` = the alert engine (the daemon 60s / `once` / `status`).
The episode semantics: one ALERT per episode (the flag lives in
/tmp/stack-alerts/ until the condition clears → `alert cleared`), the optional
`ALERT_WEBHOOK_URL` (the JSON POST).

| condition | source | threshold (env) | default |
|---|---|---|---|
| the fold lag | `/metrics` journalBytes | `ALERT_JOURNAL_BYTES` | 5MB per class |
| the write latency | `/metrics` write.avgMs | `ALERT_WRITE_AVG_MS` | 500ms |
| the relay failures | relay-failures.log, the last 60s | `ALERT_RELAY_RATE_MIN` | 3/min |
| the metrics unreachable | the /metrics probe | — | the writer suspect |
| the writer death / DEAD-BUT-UP | the watchdog legs | — | the auto-restart |

The drill mode = the small thresholds: `ALERT_JOURNAL_BYTES=1
stack_watchdog.sh once` → the fold-lag fires on any journal; the normal
threshold run clears the stale flags. `stack_watchdog.sh status` lists the
FIRING alerts.

## The drills (the honest verification, 2026-12-29)

- **B1**: the two `/metrics` reads around a request → the total moved; the
  journals/the write block/the uptime present.
- **B2**: the restart → `~/xdstorage-logs/ops.log` appears with the engine
  INFO; the provider swap = the live finding (the config never loaded until
  the NOP stripped).
- **B3**: the fold-lag fired at the 1-byte threshold (the journal = 1277B
  after a real write); the write-latency fired at the 0ms threshold
  (the honest 190ms first-write); the relay-failures fired 3 ≥ 3 after
  killing the writer and reading through the MCP.

## The known wound (the B3 drill's discovery — the task C3)

The relay drill caught a REAL finding: **a committed write (ok:true) vanished
after kill -9 on the senior-java estate** — the recovery fold consumed the
journal without persisting the record (the reads false everywhere, the
fragments clean). THE SCRATCH BASE = CLEAN (the same write-path drill = the
record survives both the fold and the restart) — the delta = the estate state
(the wounded id-indexes / the ghost veto / the MCP co-mount). Filed as the
**C3's first finding** — the ecosystem crash soak (C3) = the mandatory
investigation before the industrial claim of the crash-safety on the wounded
estates. THE MITIGATION until then: the backups (C1) + OPERATIONS.md's
escalation path.
