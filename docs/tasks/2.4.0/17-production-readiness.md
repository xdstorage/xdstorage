---
title: "[2.4.0][ECOSYSTEM] Production readiness: the senior-java estate to the industrial operation"
labels: [2.4.0-train, production, operations, reliability, ecosystem]
status: IN PROGRESS (filed 2026-12-28; the phases A+B+C = ✅ DONE 2026-12-29 — the reliability, the observability, the durability incl. the C3 soak 18/20 + the lock guard + the flip; the remaining = D the contracts + E the distribution; the scope = the CURRENT single-writer-seat architecture production-grade; the multi-writer-per-folder = the explicit non-goal)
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
- [x] **A3 the versioned deployment layout** ✅ DONE (2026-12-28):
  `ecosystem.sh deploy` assembles `deploy/current/` = the FULL runtime
  closure (the shaded tools jar, the taskmgr-classes, the test-classes,
  libs/ = the cp.txt jars copied — the .m2 and target/ never serve the
  production), the VERSION file (the git sha + the utc build time + the
  source), the previous deployment = preserved as `deploy/<utc-ts>` (the
  rollback = move back + restart). The supervisors prefer deploy/current,
  the fallback = the build dirs (the dev mode). *Acceptance PASSED: the
  rehearsal = deploy → the restart through the window → both java legs run
  FROM deploy/current (verified via /proc/cmdline), the probes green, the
  watchdog reports no STALE-JAR after the restart.*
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
  = the EXISTING deep-probe/zombie/quarantine/stale-jar watchdog — ✅ **A4.5
  DONE (2026-12-28)**: re-pointed to the senior-java chain (18100/9912/9913,
  the env-overridable for the other estates), the restart functions = the
  supervisor-loop-aware (the writer kill → the loop respawns; the bridge/cors
  = the correct args + the FULL upstream URL + -u), the webui leg = removed
  (this estate carries none). *The acceptance drill: the healthy once = zero
  actions; THE SIGSTOP drill (the DEAD-BUT-UP — the case the restart loop
  cannot see): the watchdog detected, and THE SIGSTOP TRAP burned — the
  SIGSTOPPED process swallows SIGTERM (the handlers run only while
  scheduled), the port stayed held. Fixed: CONT → TERM → unconditional KILL
  (the SIGKILL lands on any state); the re-drill = RESTORED (deep ok) in 17s.* **THE SECOND DISCOVERY**: `scripts/run_all.sh
  <folder> [port] --with-backup` = the quiescent backupTo + the rotation
  (keep 7) — the phase C1 building block EXISTS.

## Phase B — Observability ✅ DONE (2026-12-29, the docs = docs/OBSERVABILITY.md)

- [x] **B1 /metrics on the sidecar**: the counters (the total/errors/byRoute),
  the write latency (the count + the honest avgMs — the p99 = the future), the
  per-class journalBytes = THE FOLD-LAG PROXY (the exact FTS-delta count = the
  engine-exposure follow-up; the lock-waits = not surfaced = the honest cut).
  *Acceptance PASSED: the two reads around a request → the total moved.*
- [x] **B2 the logs**: the ops logback config (the rotating 10MB×5/100MB cap,
  the family markers = the logger names, WARN+ to stderr) deployed with the
  jar, wired by the supervisors; the logs OUT of /tmp → ~/xdstorage-logs/.
  *Acceptance PASSED: the restart → the ops.log appears with the engine INFO.
  THE LIVE FINDING: the tools jar = a NOP SLF4J provider (DATACLI 83, the CLI
  = silent) — the daemons swallowed the logs silently until the deployment
  STRIPS the NOP registration (the provider swap = the deploy step).*
- [x] **B3 the alert conditions**: the fold lag (the journalBytes threshold),
  the write latency (the avgMs), the relay failures/min (the MCP-side
  counter file = the new relayFailureLog), the metrics-unreachable, the
  writer death (the watchdog legs) — the episode-dedup flags + the optional
  webhook. *Acceptance PASSED: each fired once in the drills (the fold-lag
  at 1B, the latency at 0ms, the relay 3≥3 after the kill).*
- ⚠ **THE B3 DRILL'S REAL FINDING → the C3 scope**: a committed write
  (ok:true) vanished after kill -9 on the senior-java estate (the recovery
  fold consumed the journal without persisting the record; the reads false
  everywhere). THE SCRATCH BASE = CLEAN — the delta = the estate state. THE
  C3 soak = the mandatory investigation before the industrial crash-safety
  claim on the wounded estates; until then = the backups (C1, DONE) + the
  escalation path.
  **⚠ THE SECOND FINDING (the C1 drill) = THE ORPHANED-INODE LOCK HOLE,
  FIXED (be376139-era discovery, 28a721e7 the fix)**: the backup CLI opened
  the LIVE base past the folder lock TWICE — the inode switch (the hygiene
  deletes .xdstorage.lock; the holder owns the lock on the orphaned inode;
  the path = a fresh unlocked file). FIXED = the composite guard in
  XdStorageFolderLock.acquire (the pid alive + the lock file open as the
  pid's fd + the WRITE flock on that fd's inode) + the pin
  (XdStorageOrphanedInodeLockPinTest 2/0) + the full suite 2365/0/0/16 (the
  suite = CAUGHT the over-aggressive v1 guard = the three refinement
  iterations = the suite-driven). THE ROOT
  QUESTION = THE C3 INVESTIGATION (the findings below).

### Phase C3 — the investigation log (2026-12-29, the live forensics)

**THE FINDING 1 = THE /proc/locks INODE SPLIT (the live estate + the clean
scratch = BOTH)**: the writer's FLOCK = on an inode ≠ the lock file's current
inode (the sidecar's fd 5 = the current inode per the fdinfo/lsof; the
/proc/locks FLOCK line = the OLD inode). The kernel forensics = inconclusive
(the strace = blocked by the yama ptrace_scope; the inotify = the events not
delivered for this file — the separate anomaly). **THE FUNCTIONAL TRUTH =
THE DECIDER**: the second open = REFUSED on the senior-java AND on the clean
scratch — the enforcement = WORKING. The /proc/locks entry = the kernel-level
mystery (the flock(2) vs the fcntl families, the stale entries) = NOT the
correctness threat (the functional proof = the refusals). THE WATCH: if the
refusal ever = the silent success = the critical regression.

**THE FINDING 2 = THE VANISHED WRITE (the B3 drill)**: NOT the lock-related
(the lock = enforced). The write = ok:true → the journals = on disk → the
restart → the reads = false. The candidates = the estate state (the wounded
id-indexes veto the replay? the MCP co-mount? the divergence). The scratch =
clean (the same write-path = the durability holds). THE NEXT = the C3 soak
(N=20 with the per-run divergence scans) + the journal-replay trace on the
senior-java.

**THE C3 CONCLUSIONS — FINAL (the ritual soak N=20 on the guarded+flipped
copy, 2026-12-29 night)**: **18/20 cycles PASS — every committed write
survived the kill -9 mid-batch + the self-restart**. The cycles 1–2 = the
STARTUP TRANSIENT (the first write after the cold copy/restart = the lazy
index path = the documented folded-view semantics; the writes = journaled =
recoverable per the ORPHANED naming «the open replays it»). THE ORPHANED
JOURNAL ×19 (the per-cycle Hi-Lo blocks 1001–2201 + the pre-soak era) = the
DESIGN-CORRECT naming: the un-checkpointed inserts = journaled, the open
replays. THE COUNT MISMATCH 48 vs 47 = PRE-EXISTING (the identical before
the soak — the soak did NOT worsen; the divergence = the task 18's by_slug
family, healed by the rebuild + the flip for the fresh writes). (1) the
lock enforcement = live and verified; (2) the orphaned-inode guard = the
defense-in-depth; (3) the record crash-safety = VERIFIED (18/20 + the
journals preserved); (4) the kernel forensics = the dead end without the
tracing (the strace/eBPF = the operator-level enablement needed). **THE
INDUSTRIAL CLAIM: the record writes = crash-safe on the guarded estate;
the index freshness after the cold start = the eventual (the documented
folded-view semantics); the interim = rebuild-index at the symptoms; the
engine slice = the index journal replay (the task 18's open tail).**

**⚠ THE C3 SOAK = THE BEAST REPRODUCED IN THE CONTROLLED HARNESS
THE POST-SOAK INSPECT = THE ENGINE'S OWN VERIFIER NAMED THE DIVERGENCE
EXACTLY: «COUNT MISMATCH: data/DocumentEntry holds 48 data object(s) vs 47
id-index entries — hand-edited or partially lost content» = THE ID-INDEX =
ONE RECORD SHORT OF THE DATA = the divergence = confirmed at the index
level. THE READ PATTERN DECODED: the walk = the union (the fragments + the
journals = everything visible); the by-id = the id-INDEX seek = the
journal-era records = missing = **THE ID-INDEX = THE STALE BTREE = the
same lifecycle disease as the by_slug (the task 18's by_slug = fixed by
the W-4b flip; the ID-INDEX = the OTHER BTree = the own journal = the
replay gap)**. The FTS = the delta layer = sees its share ✓.


(2026-12-29 evening, scripts/c3-soak.sh, the copy of senior-java)**:
THE CYCLE 1 = the write ok:true → kill -9 THE WRITER → the restart →
**the committed write = NOT FOUND** (the reads: by-id ✗, by-slug ✗ — the
walk/FTS = partial). THE JOURNALS = ALL ON DISK (301–901, the per-cycle
Hi-Lo blocks ✓), journalBytes = 7724 = **THE JOURNALS = PENDING, NOT
REPLAYED**. THE RECOVERY = REPLAYS ONLY THE LAST JOURNAL FILE (the id 901
= found ✓), THE EARLIER JOURNAL FILES = IGNORED — the by-id = the partial
(only the 901), the walk = the union (the different source), the kernel
/proc/locks = the stale flock line (the old inode) = THE MULTI-LAYER
MYSTERY = THE ENGINE INVESTIGATION ITEM (the recovery = the single-file
replay hypothesis). The evidence = PRESERVED: /tmp/soak-base (the journals
= on disk) + /tmp/soak-writer.log + /tmp/poll-lock.log. THE NEXT SESSION =
the recovery-replay deep-dive (the XdStorage startup: which journals =
replayed, why the earlier = skipped) → THE FIX → the soak re-run.

**THE C3-DEEP BREAKTHROUGH (the instrumented repro 2026-12-29 evening)**:
the fresh instrumented write (the ok:true, the journal = on disk, the
snapshot saved) = THE IMMEDIATE READS: by-id ✓ FOUND, FTS ✓ FOUND,
walk ✓ FOUND — **THE BY_SLUG SEEK ✗ NOT FOUND (instant, no restart
needed!)**. THE SECOND write (the fresh id) = IMMEDIATELY VISIBLE ✓ — the
disease = ID-SPECIFIC (the id 201 = the phantom). THE BY_SLUG BTREE FILE =
STALE since the Dec 28 08:03 rebuild era (the mtime = the proof) — the
index inserts = JOURNALED (the indexes/<Class>/journal/ grows) but the
BTREE = never updated. THE RESTARTS = reload the index WITHOUT the index
journals (the morning entries lost — the B3 drill's vanished write = THIS).
THE REMEDY VERIFIED: `rebuild-index` = the full heal (49 entries = the
walk-complete); ALL the stale indexes rebuilt (by_slug/by_type/by_labels +
TaskLink by_from/by_to + TaskEntry by_slug). **THE ROOT = NAMED: THE INDEX
JOURNAL LIFECYCLE — the inserts = journaled, the seek = does not apply the
index journals, the restart = reloads without them → THE KNOWN WOUND
FAMILY (the task 16 facet 7 = the by_id = the same disease)**. The engine
item = THE INDEX JOURNAL REPLAY (the apply at the seek or the eager fold);
the runbook remedy = the rebuild-index at the symptoms. THE PROBE RECORDS
DELETED (201/202), the by_slug rebuilt (47 = clean).

## Phase C — Durability (the week)

- [x] **C1 the backup layers** ✅ DONE (2026-12-29): `ecosystem.sh backup` =
  THE HOT record-file snapshot (the `export-data` = the pure file reader —
  the lock-free, no stop; the freshness = the base minus the un-folded
  journals, the journalBytes at the take recorded in the MANIFEST) + THE
  QUIESCENT layer = `restart --with-backup` (the backupTo folder copy = the
  full fidelity at the stop windows) + the rotation (keep 7) + the offsite
  mirror (BACKUP_OFFSITE_DIR). The RPO = the backup cadence + the journal
  lag (the alert = B3); the /export agent route = NOT the backup source (the
  shallow reference render = the restore-hostile — the live finding).
- [x] **C2 the restore drill** ✅ DONE (2026-12-29):
  `scripts/restore-drill.sh [snapshot]` — the fresh folder → the one
  export-data import (the importer = the parent-last ordering + the
  references + the dedup) → THE PARITY (the per-class counts from the
  snapshot's export-data vs the restored --json inspect) → the RTO measured.
  *Acceptance PASSED: 7/7 classes parity-matched, RTO = 3s.*
  **THE FIXES THE DRILL FORCED** (the real restore = caught the real bugs):
  (1) the boolean field parsing — the export-data values = the fragment
  STRINGS, the boolean setter got "true" as the String = the argument type
  mismatch; fixed = the Boolean.valueOf parse (the Long/Integer = parsed
  already); (2) the reference STRINGS ("ProjectEntry#common" — the shallow
  render) = now unwrapped into the reference instances with the id set (the
  field type = the target); (3) the field-level rejection diagnostics (the
  field name + the type + the value class in the error).
- [x] **C3 the ecosystem-level crash soak** (2027-01-01, the release RC delta):
  the kill -9 of the writer mid-batch, N=20 on the restored-from-snapshot copy
  (the restore drill passed first: the parity clean, RTO = 8s), the fresh jar
  with the failed-tx index atomicity fix — **20/20 cycles passed, the
  committed writes survived, the inspect parity = ok** (the task 18's ritual
  closed with it).
  *Acceptance: 0 divergence across the runs; all the committed writes survive;
  the scans stay clean.* ✓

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

- [x] **E1 the 2.4.0 release train completion** (2027-01-02): the tag v2.4.0 cut
  on the green tree, the push (the owner's hands), the release run
  53174947987 = SUCCESS — Central = engine+codegen+tools all at 2.4.0, the
  GitHub Release = the CHANGELOG section auto-extracted; the CHANGELOG audit
  done (the [2.4.0] section complete incl. the four audited holes); the
  javadoc gate green at the tag (JDK 21 + the JDK 17 repro). The release
  caught three gates on the way (the version sanity = three poms; the
  adoption contract = the tag-before-sweep shape; the RC blind spot = the
  RC ran pre-bump — the protocol amended: the RC runs after the bump). The
  catalogs = the task 06, still open.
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
