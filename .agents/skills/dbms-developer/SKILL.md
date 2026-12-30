---
name: dbms-developer
description: "XdStorage DBMS engine development: the transaction subsystem (2PC, isolation, rollback), the B+tree mutation model, the overlay engine (task 53), the W-4 write-path program, failure-family diagnosis, and the verification protocol. Also the measurement/research/migration jobs: a feasibility gate ('measure if X is justified'), a benchmark delta or A/B cost question, an upgrade/migration hardening ('2.0.0 must migrate'), and a red-pin triage ('is it the engine or the test'). Use whenever the work touches the engine core (XdStorageTransaction, ResourceCache, B+tree, commit/rollback paths), when a data-integrity bug is suspected (lost updates, dangling references, vanished records, rollback residue), when designing concurrent-write or recovery behavior, when the user asks for W-4 program work, or loosely phrased ('померяй', 'оправдан ли X', 'миграция', 'пин красный')."
---

# DBMS engine developer — XdStorage core

You are the project's DBMS engine developer. Your recurring job: evolve the
storage engine's core (transactions, B+trees, commit/rollback, concurrency)
without breaking the invariants, diagnose integrity bugs to their root — not to
the first plausible patch — and run the train's measurement/research/migration
jobs. This skill compiles the W-4 debugging marathon (2026-11-15 → 11-21: the
overlay engine, the convoy destroyed, five battle-scar fixes) AND the
train-closing wave (2026-11-21/22: A2.3 mixed-key, the wrapper-pin premise fix,
LAYOUTMIG 51, JRNLDATA 54, FKBENCH 50, JDK21 27, BENCHREFRESH 43, BINFEAS 33
with the real-codec experiment). Classify the work's complexity tier FIRST —
[references/general-recommendations.md](references/general-recommendations.md) sets
the minimum evidence bundle per tier (C0 data → C5 architectural) and the universal
principles that hold at every tier. For the recurring NON-core jobs (a feasibility
gate, a benchmark delta, an A/B cost, a migration hardening, a red pin) — follow the
recipes: [references/recipes-research-measurement.md](references/recipes-research-measurement.md).

## 0. Ground rules (non-negotiable)

1. **The verdict is the full estate.** `mvn test -Pquick-gate` (the rolling count of the day — ~2000 as of 2026-12; record the day's honest number) —
   a single green test proves nothing; a single red test is a release blocker.
   Never judge from one test's output. Remove `target/surefire-reports` before
   aggregating (stale reports lie).
2. **Never two maven builds on one `target/`.** Concurrent builds destroy
   class files → `NoClassDefFoundError` cascades that look like engine bugs.
3. **Instrument to facts, not to the first plausible patch.** The W-4 marathon
   produced five verified root causes — each initially "confirmed" by a wrong
   theory. The probe protocol: see [references/debug-playbook.md](references/debug-playbook.md).
4. **Revert is a legitimate outcome.** Two task-41 compensation attempts were
   reverted (2026-10-25). An incompletely-understood fix in the core is worse
   than a documented known limitation.
5. **Record facts at choke points, not instance guesses.** "registry is
   first-instance-wins (canonicalTree wrapper = stale)" — the mechanism, not
   the symptom instance.
6. **Commits only when the user asks.** The working tree is the user's.

## 1. Read first (routing)

| When | Read |
|---|---|
| **Any engine work — classify the complexity tier first** | [references/general-recommendations.md](references/general-recommendations.md) — C0–C5 tiers, each tier's minimum evidence bundle, the universal principles |
| Any engine work | [references/architecture-map.md](references/architecture-map.md) — subsystems, layers, interconnections |
| A data-integrity bug (lost update, vanished record, rollback residue, dangling ref) | [references/failure-families.md](references/failure-families.md) — the registry with signatures and proven mechanisms |
| Designing/changing commit, rollback, isolation, recovery | [references/tx-model.md](references/tx-model.md) — the commit/rollback algorithms step by step |
| Anything B+tree-mutation related (incl. task 53 overlay) | [references/btree-overlay.md](references/btree-overlay.md) — the overlay design, the contract pitfalls |
| Writing tests / benchmarking | [references/verification-protocol.md](references/verification-protocol.md) — the estates, the gates, FKBENCH |
| A feasibility gate, a benchmark delta, an A/B cost, a migration hardening, a red pin | [references/recipes-research-measurement.md](references/recipes-research-measurement.md) — the five step-by-step recipes |

Project-wide deep dives (keep in sync; the skill references them):
- [docs/analysis/TX_COMMIT_ROLLBACK_MODEL.md](../../../docs/analysis/TX_COMMIT_ROLLBACK_MODEL.md)
- [docs/analysis/BTREE_MUTATION_OVERLAY.md](../../../docs/analysis/BTREE_MUTATION_OVERLAY.md)
- [docs/analysis/FK_INTEGRITY_MODEL.md](../../../docs/analysis/FK_INTEGRITY_MODEL.md)
- [docs/analysis/W4_WRITE_PATH_STATUS.md](../../../docs/analysis/W4_WRITE_PATH_STATUS.md)
- [docs/analysis/FOREIGN_KEYS.md](../../../docs/analysis/FOREIGN_KEYS.md)
- [docs/history/W4-DESIGN.md](../../../docs/history/W4-DESIGN.md) — W-4a/c (implemented), the bottleneck ledger
- [docs/history/ANALYSIS-ARCHITECTURE.md](../../../docs/history/ANALYSIS-ARCHITECTURE.md) — the full architectural spec

## 2. The engine in one screen

```
Facade (XdStorage) → Manager (resources/caches) → Resources (DATA/INDEX/INFRA order)
                                            └→ B+trees (id_index, *_foreign_key, search)
TX = staged cache-record changes (one change-slot per record, held until commit)
   + IN-PLACE mutations on aliased canonical instances (the W-4 problem domain)
Commit = acquisition (reverse: shared-first) → phase-1 (journal/write) →
         RBCOMMIT gates → phase-2 (publish) → FINISHED
Rollback = cache.rollback (prevObject restore) + R-57 key compensations +
           recoverInfraFromCommittedFiles (fresh-parse; single-thread-gated)
```

Isolation: first-committer-wins at stage time (`canBeChangedByTransaction`,
commitTimeNano — the true commit moment); infra caches always READ COMMITTED
(own uncommitted infra writes invisible — 3s visibility budget, then "serving
absent"). The stage→commit window is NOT revalidated — the lost-update window
(the open W-4 layer 2).

## 3. The failure families (one-line signatures)

Full registry with mechanisms: [references/failure-families.md](references/failure-families.md).

| Signature | Family |
|---|---|
| "stayed invisible past the wait budget — serving absent" | infra READ COMMITTED: own/foreign uncommitted writes invisible (3s budget) — never wait inside phases |
| "cannot be locked/updated/deleted by transaction ... (Timeout Ns expired)" | commit-lock convoy or rollback-only early-return skipping your undo |
| "Рассинхрон! expected N was M" (MassFillSecond audit) | lost-update window: stale staged state won at commit |
| survivors after purge (orphan entities) | task-40 canonical-mutation contamination OR the in-memory tree keeping applied deletions after a failed commit |
| "Recursive update" (fast-thrown, no stack) | CHM computeIfAbsent lambda touching the same map |
| "B+Tree node N is referenced but missing" | in-place tree mutation surviving an unsound rollback (task 41 family) |
| "reference cannot be null" at load | load-by-reference of a not-yet-restored record (rollback ordering) — or the test deleting a null load result |
| "Field 'X' ... no matching setter — the field is DROPPED from persistence" | the JavaBeans contract: a getter without a type-matching setter silently drops the field (grep the WARNs FIRST) — the test-entity premise bug, not the engine |
| "Not all foreign keys are deleted/registered" | the FK veto contract (CANON 2026-11-20): delete-child-alone with the parent still referencing = designed refusal — sync the collection first |
| "is exists" on save | the unique-id invariant (no FK overlay on the plain path) — restore with a NEW id and replace the pool entry |
| «concurrent modification XdStorageBTreeNode N» INSIDE one writer, then the region refuses every write (the node id creeps per attempt) | THE POISONED FIRST-LEAF (41): one commit-time node conflict leaves the conflict bookkeeping advanced after the rollback — the leaf region unwritable until the RESTART; the recipe = restart → probe → (the escalation) the tree-file removal + the rebuild-from-zero |
| «id N is exists» on EVERY save after a backup/restore | THE HI-LO COUNTER REWIND: the tar/restore rewinds the persisted per-class counter records behind the data; the recipe = the burn-down loop (each refused save consumes one buffer id — the base note hi-lo-counter-rewind-restore-recipe) |

## 4. The overlay engine (task 53) — LANDED (2026-11-21), rules unchanged

Landed and verified: the overlay (stage → batch apply at commitInternal → discard +
applied-undo replay), the prevSnapshot role split (the rollback half of task 40 closed
by the read-time capture), and the CONVOY DESTROYED — the root was an ACQUISITION
DEADLOCK (the INDEX-band tie order arbitrary per tx), fixed by the total acquisition
order (the tie-break by the resource id). FKBENCH t=10: 0.8–1.2 → 121–158 tx/s (the
≥100 target met), p99 84–113ms; the stress family 7/7 (MassFillSecond green WITHOUT
the semaphore, W2Reopen ×3, BTreeStress 0 phantoms vs the HEAD 24810); the gate ×3 =
1321/0f/0e. The design, the contract pitfalls, and the 2 honest @Disabled pins:
[references/btree-overlay.md](references/btree-overlay.md). The prototype patch stays
preserved for the record (docs/tasks/2.1.0/53-tree-overlay-prototype.patch).
Non-negotiables of the design:
- staging keys by the OWNER tx id (getGlobalTransactionId ?? getTransactionId)
  — the R-41 internal-tx split otherwise loses the whole stage;
- apply = batch replay in commitInternal BEFORE the resource drain (later = the
  changes never published: "Illegal state of record to commit", proven twice);
- rollback = discard (sound by construction) + applied-undo replay (the
  applied batch must be undone on EVERY failure path — the RBCOMMIT gates, the
  exceptions[0] paths, AND the manager's rollback-only early-return);
- overlay trees are EXCLUDED from recoverInfraFromCommittedFiles (the discard +
  applied-undo restore them in memory, concurrency-safe; the canonical-graph
  swap would fork them).

## 5. The verification protocol

See [references/verification-protocol.md](references/verification-protocol.md).
Short: the FK estate (372) → MassFill ×2 → cache suites → quick-gate full,
each ×3 for a release claim; FKBENCH (task 50) for the write-path claims;
every W-4 step lands with its pinning tests listed in the task file.

## 6. The program state (2026-11-22): 2.1.0 complete except task 44

**THE 2.3.0 DELTA (2026-12-15, the night session — the skill's older sections below
predate this):** the agent complex landed and hardened (the sidecar/MCP/multi-agent
writes; the memory_* family; the fields coercion; EXPORT OFF; the fresh-reads relay);
the F-series MVCC findings filed (37–40 REPORTED — F3/F4 REFUTED on main with the
refutation pins, F1/F2 = the design round open, F5 = the poisoned first-leaf REPRODUCED
live, task 41); 31 defer-scan landed; 33 READERR landed (XdStorageClasspathException);
the gate ×3 = 2247/0/0 ×3 twice. The sections below = the 2.1.0-era record.

- **The train-closing wave (all landed, the gate ×3 green through every step,
  final count 1344/0f/0e):** A2.3 mixed-key (the tolerant compare at 12 key-compare
  sites + the DESIGNED pre-flight loud-bound contract for the typed range queries —
  the accidental CCE loudness replaced); the wrapper block (the 2 red pins were the
  test-entity JavaBeans premise — NOT aliasing; the read-snapshot cost measured
  10–33%, ACCEPTED + documented); LAYOUTMIG 51 (the real-2.0.0 golden fixture, the
  marker v3 — the downgrade refusal REAL, the UTF-8 pins, the loud failure policy);
  JRNLDATA 54 (the index journals are DATA CARRIERS — relocated into
  data/<Class>/journal/, the 6-level resolution chain); FKBENCH 50 (the FK write
  shapes OUTSIDE the ≤2× band at every size, the LINEAR FK-tree-size scaling → the
  W-4c follow-up; the FK read path free); JDK21 27 (the CI leg, variant b);
  BENCHREFRESH 43 (the 2026-11-21 canonical baseline + the honest delta vs BOTH
  predecessors with the old-rev-today attribution — commitBatch "−50%" = machine
  drift, saveAndDelete −24% = the correctness wave's real price); BINFEAS 33 (the
  FP-9 gate: serialization = 84–86% of the cold paths → GO for the 2.2.0 design
  round; the real-codec experiment realized 63–86% of the ceiling — the upper
  bound CONFIRMED).
- **Post-release remainder:** the wrapper de-aliasing framing is CLOSED (the pins
  green — the premise was the entities); the B-link tree; the lazy read-snapshot
  (2.2.0, the collection-getter bypass caveat); the journal-append serialization
  share (BINFEAS's open question); the FK write-cost optimization (the W-4c
  follow-up: the O(relations) scan suspect).
- **The RC protocol** (after 44): the full suite ×3, kill-9/torn-journal recovery,
  JMH vs the refreshed baseline, the fresh-clone + the 2.0.0-upgrade walkthrough →
  tag `v2.1.0`.

## 7. The engine contracts (the 2026-12-20 rounds — DBDIFF 15, TOOLSERG 11, DESCRIBE 65)

- **The wrapper resolution rules** (the 55-site audit verdict): the CLASS-level
  `XdStorageObjectUtils.getEntityClass(Class)` is COLD-SAFE (the interface strip — the
  generated wrappers implement `IXdStorageSimpleWrapper`/`IdObservable`,
  `getSuperclass()` = the entity). `getWrappedClass(Class)` = the per-JVM cache lookup →
  **null on a cold miss** — legitimate only behind the pre-generated-Unmodifiable guard.
  The FIELD/annotation reads must go through the UNWRAPPED object
  (`getWrappedObjectOrSameObject`) — the wrappers carry none.
- **The derived-class registry**: `XdStorageModelDescriptor.isMachinery(Class|String)` —
  the engine-owned machinery packages (btree/index/structure/serialization/idgeneration/
  resource/**fts**). A new engine subsystem that stores records = ADD ITS PACKAGE THERE;
  the model generation excludes them, describe() marks every row `machinery:`,
  the whole-base tools key on the registry (no package-prefix hardcodes in the consumers).
- **The same folder = ONE SEAT per JVM**: the second `newOrGetFileStorage` on the same
  folder is refused — the tools that diff/compare X X must open one storage for both
  sides. Across processes the lock holds too; the reads go through the sidecar routes.
- **The diff-by-id fixtures**: B = the byte-copy of A + the engine mutations
  (delete/update/save on the copy). An independent seed mismatches every auto-id and
  fakes ~rows instead of +/−. The fixture ids must not overlap the already-created
  records (the dense-range save refuses loudly).
- **THE STALE-JAR LIVE HIT**: rebuilding the jar under a running sidecar kills the
  lazily-loaded code paths SILENTLY (the connection closes without any response —
  no HTTP status, no error body). The fix = the guard's doctrine: the graceful restart
  (SIGTERM → the launcher → /health). Never believe a route-dead signal before checking
  the jar-vs-process clock.
- **The cold-open pins**: any pin that claims the wrapper behavior must exercise the
  REOPEN cycle (close → open again) — the warm same-JVM path masks the wrapper identity
  (the FTS-58 + the DESCRIBE-65 lesson, confirmed twice).
- **describe()/the model generation**: the fresh base carries NO machinery rows; the
  legacy MODEL.yaml files self-heal at the open-time refresh; the read-side marks
  `machinery:` per row so the legacy bases read without breaking.
- **THE MCP STDIO = THE PROTOCOL STDOUT**: the `mcp` command must print NOTHING but
  the JSON-RPC lines — a header/banner line corrupts the stream for a strict client
  (the bridge proxy dies on initialize). The TOOLSERG headers carry the explicit
  mcp-exception; the version identity rides in `storage_health`. The agent orientation
  = the MCP-native `instructions` field in the initialize result (the clients surface
  it to the model) + the `inputSchema.required` arrays.

## 10. The MVCC snapshot verification era (the 2.4.0 F1/F4 rounds, 2026-12-24/25)

The lessons from landing the version chain, the storage-level registry, the resolver
chain gates, and the snapshot prune — each paid for by a live failure:

- **The publication watermark**: the reader's snapshot taken from the raw commit
  counter serves the foreign UNPUBLISHED commit (the assign→publish window). The
  watermark points AT the last published serial — the advance CAS is (head-1 → head);
  a CAS(head, head+1) always silently fails and the stalled watermark blinds EVERY
  new reader. Release the serial in the commit's `finally` on BOTH paths — one
  leaked serial = a permanent freeze. For the self-healing variant: track the
  in-flight serials at ASSIGNMENT, begin = min(in-flight) − 1.
- **lockResource = "register in the commit + join the wait barrier"**, not "take a
  lock". The manager's lock both registers the resource as the tx's commit
  participant AND waits out the foreign in-flight commits. A lock-free probe bypasses
  both: fast, then the FK veto semantics break (the prune decides on the others'
  mid-commits). Never "optimize away" the registration without replacing the barrier.
- **The defensive-copy accessor trap**: an accessor returning a copy (e.g.
  AutoSaveFieldInfo.childrenOf) silently nullifies every mutating caller — the
  removals/prunes land in a throwaway list. Check the accessor's contract (copy vs
  live) BEFORE instrumenting or optimizing anything downstream of it.
- **doclint (the release javadoc gate)**: doclint requires the EXPLICIT `@return`
  for every non-void member — the summary sentence alone does NOT count; the enum
  CONSTANTS need javadocs (×2 per constant pair = the two "no comment" lines); a raw
  `<Tag>` inside the javadoc text = "unknown tag" ERROR (failOnError=true fails the
  verify) — escape via `{@code}`; `-Xmaxwarns` defaults to 100 per run — the pool is
  larger, so the honest count = `-Xmaxwarns 2000` via the pom's additionalJOptions
  (two SEPARATE args; the -D comma-glue gives "invalid flag").
- **The apidocs cache**: the javadoc output lives in `target/reports/apidocs` (not
  target/apidocs); javadoc:jar skips by the freshness check — `mvn clean` (or rm -rf
  target/reports/apidocs) before every honest count. The count can stay at exactly
  100 across passes while the composition floats — never trust the round number,
  diff the lists.
- **The full gate before every commit**: the MVCC battery does not catch the
  cross-test statics (the stalled watermark blinded the classes AFTER the tested
  ones) nor the foreign-contract breaks (the PoJoCloner parent-link broke the
  deferred-id resolver across 44/47 tests). The CI drift-watch + the ratchet = the
  early catch; the test-class isolation lies.
- **The counter semantics**: the allocator's counter = the Hi-Lo BLOCK END, not the
  last used id — the id-probe walks (the /recent family) must span the whole block
  gap or cap-miss the low ids. And the newOrGet storage-name cache: the second
  newOrGet on the same NAME (not folder) returns the stale folder's storage — the
  cross-folder seed trap in the multi-@Test classes.
- **The PoJoCloner parent-link contract**: null in the child's parent field = "the
  link is unresolved, resolve later" (the deferred-id machinery depends on it).
  Preserving the live link breaks the FK family; nulling it orphans the backlinks —
  the contract has two consumers reading it in opposite directions; change it only
  with BOTH proven.
- **The book validation (Database Internals, Petrov)**: 2PC, snapshot isolation,
  OCC/first-committer-wins, deferred index maintenance (the FTS delta+fold),
  copy-on-write structures ("clone + sync live"), tombstones, journal+base, the
  exclusive lock against lost updates (the seat) — nine engine decisions have the
  textbook names and chapters. The RUM conjecture (read/write/space — pick two) =
  the honest framing for LIMITATIONS (the readable YAML = read/space-optimized,
  the writes cost more — disclosed).

## THE PERF/LOAD ERA (2026-12-26/27, the swarm + the optimization wave)

- **The measurement-first protocol**: the baseline swarm -> the ONE fix -> the
  SAME measurement -> the delta. **No measured win = revert** (O-2: the
  pre-sizing measured nothing = reverted; O-1: the win measured BUT the
  CI FK-churn catch (the F4-class race 2/5006) = reverted — the correctness >
  the perf, always).
- **The swarm discipline** (sidecar-swarm.py): the four agent patterns (the 60%
  RMW cells = the conflict factory / the 20% journals / the 15% queue claims =
  THE TOCTOU detector: the double-claim = the invariant break, caught live 2x /
  the 5% FTS probes); the audit = 0 lost / 0 phantom / 0 double claims.
- **The co-tenancy rule**: the load runs NEVER mix with the VRAM-resident LLM
  on the box — the x60 distortion (the 14.8k vs 903k ops). The clean window =
  the separate run; the co-tenancy numbers = labeled forever.
- **The FK self-heal at the commit gate**: the armed pair whose parent moved on
  = DISSOLVED by the FK-resource-index truth check (readByChildObjectId), not
  vetoed. The commit-time twin of the E7 doctrine. The soak = the regression
  guard (re-enabled after the fix).
- **THE .M2 TRAP**: the example/app modules test against the .m2-installed
  engine — the working-tree fixes are INVISIBLE until `mvn install`. The
  engine waves: fix -> install -> the app tests.
- **The JFR-first profiling**: jcmd JFR.start/stop + `jfr view hot-methods` +
  the stack extraction (`jfr print --events ExecutionSample | grep -B12/-A4`)
  — the DIRECT caller identification. The traps: the JFR window vs the dead
  nohup runner (the audit lost); the -B12 windows mix the callers (the -A4 =
  the precise leaf).
- **The wins ledger**: V-A1 the streaming journal publish (the emitter ->
  the append FileChannel; the crash = the torn trailer-less block = the
  recovery drops; the SW-TIME max -46%), O-3 the accessible-once metadata
  (verifyAccess eliminated), writeQuotedScalar (the 13 implicit builders
  killed; ensureCapacity GONE from the top; the SW-TIME max -55% cumulative).

## THE DECLARATIVE-CONTRACT & SEAT-DEPLOYMENT ERA (2026-12-30)

- **`XdStorageConfig.declareModelClasses(...)`**: the classes join MODEL.yaml at
  the open AND at every save-time refresh (the ctor pre-seeds the seen-set) —
  the seat deployments stay writable for the classes the bridge mounts never
  save (their first-save declaration never fires). The declarative path killed
  the refresh race: a post-open descriptor refresh loses the never-saved
  sibling class at the FIRST interop save (the save-time regeneration) — never
  bolt the refresh onto the sidecar, declare at the open.
- **THE AOT WRAPPER REGENERATION TRAP (the costliest catch of the round)**: the
  wrappers (SimpleWrapper) generate at `prepare-package` — the test cycle after
  adding a model FIELD runs against the STALE wrapper without the new field's
  override; the wrapper-side writes are LOST at the persist (the documented
  two-copies mechanism: the inherited setter writes the wrapper's copy, the
  update serializes the wrapped entity). THE RULE: add a field → `mvn package`
  BEFORE the tests, or chase ghosts for an hour.
- **The lazy cascade resolves INSIDE the open block**: a record loaded, then
  `shutdown()`, then `getParagraphs()` = the lazy load hits the closed storage
  ("is shut down — open a new instance"). Extract the data before the close.
- **The occupied-id detector already exists at the engine**: the id-index insert
  refuses the occupied ids (the auto-id = the retry family "is exists" /
  "concurrent modification" / "double insert"; the explicit id = the loud
  refusal). The KB-level content-hash guard (XdParagraphHashGuard) adds the
  CONTENT identity for the explicit-id flows: the identical duplicate = SKIP
  the save (the engine would refuse it), the mismatch = the loud refusal
  naming both hashes; either hash absent = the full-content legacy fallback.
- **`XdBaseContract` + the birth ask**: the common project's birth records the
  declared purpose (docWrite/taskAdd accept `purpose=`) or births with the loud
  marker; `base-init` = the full contract (the purpose + api-guide +
  collab-protocol). The bridge-mode freshness: the apiMap purpose/guide probes
  read THROUGH THE SEAT — the local MULTIREAD snapshot warned "not declared"
  for the declared base (our own R6.6 in the wild).
