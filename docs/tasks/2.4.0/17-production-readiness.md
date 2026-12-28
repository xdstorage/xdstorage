---
title: "[2.4.0][ECOSYSTEM] Production readiness: the senior-java estate to the industrial operation"
labels: [2.4.0-train, production, operations, reliability, ecosystem]
status: OPEN (filed 2026-12-28) — the roadmap from the owner's mandate «доведём до промышленной эксплуатации текущее решение»; the scope = the CURRENT single-writer-seat architecture production-grade; the multi-writer-per-folder = the explicit non-goal (the separate research track)
---

## The context (what runs today)

The chain: the sidecar :18100 (the writer, the seat holder) → the MCP leg :9912
(the readOnlyMount + the write relay to the seat) → the CORS bridge :9913 (the
browser clients). The engine contract: one OS-lock writer per folder +
the unlimited readOnly mounts + the fine-grained parallel threads INSIDE the
writer.

The strengths already in place: the full gates (the engine 2363, the tools 122,
the strict javadoc), the crash-safety pins (the folds, the tombstones, 2PC),
the measured performance (the 903K clean reference, the batch ×1.95, the write
p50 12ms / p99 34ms), the LIMITATIONS page as the honest contract, the api map
in the handshake, the daily multi-agent operation (the real usage = the proof).

The gaps: the operations = manual (the ps/setsid dances, the supervisor-loop
counting), the logs land in /tmp unbuffered and unrotated, no backup schedule,
no restore drill, no metrics/alerting, the writer = the SPOF without the
auto-restart, the operational knowledge lives in the agent memory (not the
repo), the deployment depends on the build directories (the target/ + the .m2
at the runtime).

## Phase A — Reliability (the days; no engine changes)

- [x] **A1 the writer auto-restart** ✅ DONE (2026-12-28): the sidecar under
  `scripts/sidecar_supervisor.sh` (the same loop pattern as the MCP supervisor;
  the OS lock dies with the process — no stale-lock cleanup; the restart =
  the recovery folds). *Acceptance PASSED: kill -9 the writer mid-life →
  the self-heal ≤ 12s, all 55 committed records intact (55/BUILT), the chain
  probes green, the MCP seat URL unchanged (the same port).*
- [x] **A2 the ecosystem launcher** ✅ DONE (2026-12-28):
  `scripts/ecosystem.sh start|stop|status|restart` — one command; THE
  SUPERVISORS-FIRST stop order (they respawn the legs in 2s otherwise); the
  start dedup (the stacked loops = the 2026-12-28 trap — refused honestly);
  the CORS bridge env = the FULL upstream URL with the scheme + python3 -u
  (the bare ":9912" = the per-request ValueError, the buffered log = the
  empty-log trap — both lessons inlined). *Acceptance PASSED: the double
  start = the honest refusal (exit 1); the stop = STOPPED clean (0 processes);
  the start = the three legs probed; the awk-regex-on-path bug caught by the
  drill and fixed (grep -F for the paths).*
- [ ] **A3 the versioned deployment layout**: the jars at the fixed location
  (not the runtime dependence on the target/ and the .m2), the version stamped,
  the upgrade = the window procedure (stop → swap → the probes → start).
  *Acceptance: the upgrade rehearsal on a copy: the old jar → the new jar →
  the probes green; the rollback path tested.*
- [x] **A4 OPERATIONS.md — the runbook** ✅ DONE (2026-12-28): the ecosystem
  at a glance (the three legs), the daily ops (the launcher), the healthy
  state, the failure playbook (the writer death = the auto-heal, the
  `XdStorageInUseException`, the relay fallback/seat refusal, the MCP client
  session dance + the SID-extraction trap, the FTS zero diagnostics, the
  id-path divergence → the export-import escalation, the upgrade procedure),
  the hard rules (the burned fingers of 2026-12-28), the escalation, the
  honest boundaries. The hub = Shelf 3 row added (docs/README.md);
  MCP_DOCUMENTATION = `storage_api_map` row + the stale «unknown = empty»
  corrected to the loud refusal.
  *Acceptance: the procedures = the drills' outputs verbatim (the kill -9
  self-heal, the dedup refusal, the clean stop — all from this day).*
  **THE DISCOVERY**: `scripts/stack_watchdog.sh` (the task 2.3.0/46 ECOSTAB)
  = the EXISTING deep-probe/zombie/quarantine/stale-jar watchdog — but its
  ports = THE OLD ESTATE (18096/9900/9901, the dead KB era). 🔲 **A4.5
  (open)**: re-point the watchdog to the senior-java chain (18100/9912/9913)
  or parameterize; until then the senior-java supervision = the supervisor
  loops alone. **THE SECOND DISCOVERY**: `scripts/run_all.sh
  <folder> [port] --with-backup` = the quiescent backupTo + the rotation
  (keep 7) — the phase C1 building block EXISTS.

## Phase B — Observability (the week)

- [ ] **B1 /metrics on the sidecar**: the ops counters (the reads/writes/errors),
  the FTS delta size + the fold lag, the journal depth, the lock waits, the
  relay failure count, the base verdict.
  *Acceptance: the injected fault moves the metric (the relay cut → the
  counter moves).*
- [ ] **B2 the logs**: the structured lines, the rotation, OUT of /tmp, the
  error families named (the lock family, the relay family, the FTS family).
- [ ] **B3 the alert conditions**: the verdict != OK; the FTS delta > the
  threshold (the fold lag); the relay failures/min; the write latency p99 over
  the budget; the writer process death.
  *Acceptance: each condition fires once in the fault drill.*

## Phase C — Durability (the week)

- [ ] **C1 the backup schedule**: the export-json snapshots + the offsite copy;
  the RPO/RTO defined (the export = the consistent point-in-time view).
- [ ] **C2 the restore drill**: the import into the FRESH folder + the parity
  check (the counts, the FTS rebuild, the probes) — scripted, repeatable.
  *Acceptance: the drill restores from the scheduled backup alone; the RTO
  measured and written down.*
- [ ] **C3 the ecosystem-level crash soak**: the kill -9 of the writer
  mid-batch, N=20, the divergence scans after each (the per-mechanism pins
  exist; this = the end-to-end harness).
  *Acceptance: 0 divergence across the runs; all the committed writes survive;
  the scans stay clean.*

## Phase D — Contracts (parallel to B/C)

- [ ] **D1 the docWrite id-strategy pinned** (the task 16 facet 9): when the
  KB-era vs the counter path, why the retry exhaustion = fatal, the documented
  retry contract. The industrial API = the documented behavior, not the folklore.
- [ ] **D2 the rev/etag CAS** (the LIMITATIONS R6.2 honest remainder): the
  optimistic concurrency for the multi-writer applications; the pin tests for
  the stale-write refusals.
- [ ] **D3 the content layer**: the GUIDE `kb-playbook` (Qwen writes, the owner
  approves; the slug = kb-playbook → the auto-advertisement by the map +
  the handshake), the task-layer restore (the first memory_task_add declares
  TaskEntry), the ProjectEntry.directives decision, the KB-era id conventions
  documented in the base.
- [ ] **D4 the LIMITATIONS refresh**: the R5.M2 residual-race watch status, the
  removals where the fixes landed (the R6.2 partial), the new facets from this
  train.

## Phase E — Distribution (after A–D)

- [ ] **E1 the 2.4.0 release train completion**: the push (the owner's hands),
  the release task 06 (the catalogs), the CHANGELOG audit, the javadoc gate
  green at the tag.
- [ ] **E2 the packaging for the external users**: the launchers (the systemd
  units or the equivalent), the versioned docs, the quickstart that does not
  assume the repo checkout.
- [ ] **E3 the performance reference on the production shape**: the relay+seat
  end-to-end numbers published with the comparison-honesty rules.

## The explicit non-goals (this task)

- **The multi-writer-per-folder** (the cross-process parallel writes): the
  SEPARATE research track — the per-resource OS locks + the id-block leases +
  the FTS delta merge + the shared MVCC serials = the engine project (the
  weeks, the new failure families). The current verdict stands: READY at
  ≤ 8–10 writers per base; the scaling path = the per-base fan-out.
- **The auth/TLS layer**: the current deployment = the localhost trust domain;
  the remote exposure = the separate decision with the threat model.

## The dependencies

- A1–A4 = the tools/scripts only; no engine changes.
- C3 = the existing pins + the new ecosystem harness.
- D2 = the small engine change (the pins mandatory).
- D3 = the content (Qwen + the owner).
- Everything rides the 2.4.0 train; the phases A–C = the industrial operation
  of the CURRENT architecture; D–E = the product completion.
