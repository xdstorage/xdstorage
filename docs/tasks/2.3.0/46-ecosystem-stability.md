---
title: "[2.3.0][ECOSTAB] The shared-memory ecosystem stabilization — the deep health probes (the port-up-but-dead detection), the zombie-instance hygiene, the crash-loop escalation, the backup-before-risky-ops discipline; so the base never dies mid-work"
labels: [2.3.0-train, agents, ecosystem, stability, reliability, p1]
status: done (2026-12-20: страж переписан — DEEP HEALTH (HTTP-пробы: sidecar /health JSON-ok, CORS initialize end-to-end, webui страница, bridge = живость supervisor'а + end-to-end), ZOMBIE HYGIENE (дубликаты sidecar/supervisor — старший убит, сироты доложены), CRASH-LOOP ESCALATION (≥5 рестартов за 900с → карантин /tmp/stack-quarantine-<svc>, clear-quarantine вручную), STALE-JAR GUARD (mtime jar vs старт процесса), + once/status/clear-quarantine подкоманды; DRILL: scripts/ecosystem-drill.sh — kill -9 всех сервисов → PASS=5 FAIL=0 (sidecar восстановлен mid-write с journal self-recovery); --with-backup в run_all (квисцентный снапшот до подъёма, ротация 7). Acceptance выполнен полностью — см. чеклист)

## Summary

The ecosystem = 4 services + the watchdog (run_all.sh / stop_all.sh /
stack_watchdog.sh): the sidecar (the seat-holder :18096), the supervised MCP
bridge (:9900), the CORS wrapper (:9901), the webchat (:18097). The RECOVERY
layers exist (the watchdog restarts the port-down services every 60 s; the
bridge supervisor respawns the proxy; the journal self-recovery = 36; the
graceful stop = the contract order). The death modes the current layers MISS:

1. **THE PORT-UP-BUT-DEAD**: the watchdog checks the LISTENING socket only —
   a hung JVM (the deadlocked handlers, the exhausted executor) holds the
   port and answers nothing; the watchdog = happy, the agents = dead. FOUND
   LIVE 2026-12-15 (the SIDEWALL round: the bench sidecar held :18190 while
   refusing every request for minutes).
2. **THE ZOMBIE INSTANCES**: the session-spawned duplicates — the same base
   folder served by TWO sidecars (the second = the seat-refusal death loop),
   the forgotten fill/load drivers hammering the base for an hour (FOUND LIVE
   2026-12-15: the zombie fill driver spun ~600 s of refused requests against
   the bench base, the load average 9). The kill discipline = the [.]-bracket
   patterns ONLY (the self-match killed the caller's shell three times).
3. **THE CRASH LOOP**: the watchdog restarts indefinitely — a service that
   dies right after the start (the stale jar, the broken config, the port
   taken by a zombie) = the infinite restart churn, silent.
4. **THE STALE-JAR DRIFT**: the jar rebuilt while the process runs — the
   running instance serves the old code; the restart (the DoD) = manual
   discipline, no guard.
5. **THE PRE-RISK-OP BACKUP**: the risky ops (the jar swap, the mass import,
   the base restore) run without the scheduled backupTo — the 2026-12-14
   incident's restore worked ONLY because the tar backup existed.

## Acceptance

- [x] THE DEEP HEALTH: the watchdog probes the real answers — the sidecar's
      `/health` (the 200 + the JSON), the bridge's tools-list ping, the CORS
      GET, the webchat page — the port-up-but-dead = detected, the hung
      instance killed (SIGTERM first) and restarted.
- [x] THE ZOMBIE HYGIENE: the watchdog audits the process tree per service —
      the duplicate instances of one base folder (the cmdline match) = the
      older killed (the seat-holder priority), the orphans (the drivers/
      one-shots against the base folder with no owner session) = reported
      loudly; the kill patterns = the [.]-bracket discipline documented in
      the script headers.
- [x] THE CRASH-LOOP ESCALATION: the restart counter per service (N = 5 in
      15 min without the stable-up window ≥ 5 min) → STOP restarting, the
      quarantine state file (/tmp/stack-quarantine-<service>), the loud line
      in the log + the status output; the manual `clear-quarantine` = the
      only resume.
- [x] THE STALE-JAR GUARD: at each restart the watchdog compares the jar
      mtime vs the process start — the drift = the restart flagged STALE-JAR
      in the log (the restart itself = the fix).
- [x] THE BACKUP DISCIPLINE: run_all gains `--with-backup` (backupTo before
      the start) and the watchdog documents the manual pre-risk-op backup
      recipe; the rotation = keep 7.
- [x] The drill: kill -9 each service mid-write, verify the recovery chain
      end-to-end (the watchdog's deep probe catches, restarts, the base
      opens, the journal self-recovery holds) — the drill script committed.

Estimate: 1–2 sess.

## References

- run_all.sh / stop_all.sh / stack_watchdog.sh — the current layers;
- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the journal self-recovery
  (the base-level recovery = landed; THIS task = the ecosystem level);
- the incident record: ~/xdstore-memory-incident-20261214 (the multi-torn
  journal, the tar restore) — the death mode 5's evidence;
- the durability map P2-1 — the recovery recipes.
