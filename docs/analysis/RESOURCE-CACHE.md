# Resource Cache — XdStorage Architecture

> Документ собран из записей в KB (440 документов, 215 задач).
> Ни один источник не даёт полный ответ на вопрос «как устроен кэш».
> Этот документ — собранный ответ.
>
> Связанные документы:
> - [task-2.1.0-34-cache-commit-protocol-audit](task-2.1.0-34-cache-commit-protocol-audit) — audit 2PC body duplication
> - [task-2.1.0-40-lost-update-first-committer-wins](task-2.1.0-40-lost-update-first-committer-wins) — lost-update defect
> - [task-2.1.0-45-illegal-state-commit-diagnosis](task-2.1.0-45-illegal-state-commit-diagnosis) — rollback racing commit
> - [task-2.1.0-53-tree-overlay](task-2.1.0-53-tree-overlay) — per-tx overlay
> - [task-2.2.0-05-w4d-memory-train](task-2.2.0-05-w4d-memory-train) — W-4d memory train
> - [task-2.2.0-21-fk-write-path](task-2.2.0-21-fk-write-path) — FK write path design
> - [xdstore-fk-cache-redesign](xdstore-fk-cache-redesign) — FK cache architecture
> - [xdstore-multithreads-purge-fix](xdstore-multithreads-purge-fix) — B+tree cache bugs
> - [FOREIGN_KEYS.md](FOREIGN_KEYS.md) — FK 8 integration points
> - [2PC-TWO-PHASE-COMMIT.md](2pc-two-phase-commit) — 2PC protocol

## 1. Архитектура кэша

```
┌─────────────────────────────────────────────────────────────────────────┐
│  XdStorageAbstractResourcesManager (the registry)                      │
│  ├── allResources() — iterate all IXdStorageResource                  │
│  ├── createResource(...) — factory + lifecycle                        │
│  └── remove() — shutdown cleanup                                      │
│                                                                       │
│  ┌─────────────────────────────────────────────────────────────────┐  │
│  │  XdStorageResourceCache (per-resource cache)                   │  │
│  │  ├── read(tx) / load(class, id, tx) — resolve through tx      │  │
│  │  ├── registerListener(listener, tx) — waiters                 │  │
│  │  ├── prepareCommit(tx) — Phase 1: journal                     │  │
│  │  ├── performSecondPhaseCommit(tx) — Phase 2: publish           │  │
│  │  ├── rollback(tx) — discard staged                              │  │
│  │  └── commitAllFxPairs(tx) / releaseFxPairs(tx) — FK 2PC hooks │  │
│  └─────────────────────────────────────────────────────────────────┘  │
│                                                                       │
│  ┌─────────────────────────────────────────────────────────────────┐  │
│  │  XdStorageCacheRecord (per-record cache entry)                 │  │
│  │  ├── state (PREPARE_COMMIT → PERFORM_COMMIT → COMMIT / discard)│  │
│  │  ├── change (undefined → newObject / newObject → null)          │  │
│  │  ├── owner (transaction id)                                     │  │
│  │  ├── record timestamp (conflict detection)                      │  │
│  │  ├── markUpdate(tx) — stamps timestamp with writer's START     │  │
│  │  └── servesCommittedVersion() — infra=always committed         │  │
│  └─────────────────────────────────────────────────────────────────┘  │
│                                                                       │
│  ┌─────────────────────────────────────────────────────────────────┐  │
│  │  XdStorageCacheCommitProtocol (THE TWO-PHASE HEART)            │  │
│  │  ├── prepareCommit() — Phase 1 (write to disk)               │  │
│  │  ├── performSecondPhaseCommit() — Phase 2 (publish)           │  │
│  │  ├── rollback() — abort                                       │  │
│  │  └── runCommitPhase — fires listeners (waiters)               │  │
│  └─────────────────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────────────┘
```

## 2. Задачи: почему кэш двухфазный

### Task 34: CACHE2PC (Audit 2PC)
Phase-1/Phase-2 bodies **near-identical** (copy-paste duplication).
- Finding 1: duplication is deliberate, now collapsed and documented (one loop parameterized by phase flag)
- Finding 2: legacy rollback order
- Source: `src/main/java/io/github/xdstorage/resource/cache/XdStorageCacheCommitProtocol.java`
[[task-2.1.0-34-cache-commit-protocol-audit]]

### Task 40: LOSTUPD (Lost-update defect)
Under default SNAPSHOT isolation, a transaction that read a record BEFORE another transaction's commit can still write its stale version AFTER that commit — the write passes the conflict check and the stale state becomes durable.
- `XdStorageCacheRecord.canBeChangedByTransaction(tx, readObjectByTransactionTimestamp)` compares READER's read timestamp against `record.timestamp`
- But `markUpdate` stamps `record.timestamp` with the CONFLICTING WRITER'S START time, not COMMIT time
- Fix: first-committer-wins on domain records (task 45 + 40)
[[task-2.1.0-40-lost-update-first-committer-wins]]

### Task 45: RECIDENT (Illegal state of record to commit)
Timeout-sweeper rollback raced in-flight commit. Phase-1/Phase-2 arming disarmed by another tx's rollback.
- Observed shapes (instrumented):
  1. `record N (change=undefined, state=committed, owner=<another tx|null>)` — staged by this tx, committed by another, phases re-armed the consumed flags; finalize would publish nulled `newObject`
  2. `record 1 (firstPhaseCommit=false, secondPhaseCommit=true, state=locked)` — phase-1 arming disarmed between phases on infrastructure record (tree caches staged by many txs under same internal ids)
- Fix: rollback-only gates between phases (loud RBCAUSE abort → single-owner compensation)
[[task-2.1.0-45-illegal-state-commit-diagnosis]]

## 3. Баги кэша

### Task 41: TREEFILE (B+tree node files leak on rollback)
After rollback, storage holds **orphaned B+tree node files**: `data/XdStorageBTreeNode/XdStorageBTreeNode-N.yaml` detached from every tree (`root=null` — fully collapsed), still carry stale search keys, and `parent` pointers reference nodes that no longer exist.

**Mechanism:** engine's record rollback restores PRE-mutation version only for records whose versions are CLONED on write. Infrastructure records (everything in `io.github.xdstorage.btree`) are deliberately NOT cloned — "живой канонический граф" design, R-40/R-53.

**Fix:** infrastructure cache `servesCommittedVersion` short-circuit (infrastructure = READ COMMITTED ALWAYS regardless of storage isolation); R-57-mirror rollback compensation for index-key DELETE (`registerIndexKeyDeleteForRollback` + `rollbackIndexKeyDeletes`)
[[xdstore-multithreads-purge-fix]]

### Task 67: IOTLLEAK (IO-factory codec ThreadLocals retained every storage graph)
The IO factories (`XdStorageYamlIOFactory`, `XdStorageDefaultIOFactory`) cached their per-thread codec in **instance ThreadLocal fields**. The cached writer strongly references the services locator → locator references factory back → factory owns the ThreadLocal = **value→services→factory→key cycle makes entry ETERNAL**.

Retained set: 2.3M `XdStorageCacheRecord`, 1.16M entities, 18.5K `XdStorageResourceCache` — ~9 MB each at 5k records.

**Fix:** codecs are fresh per call (stateless shells — their metadata caches are the class-level concurrent maps). Post-fix residual 13.5 KB/cycle = GC noise (~680×).
[[task-2.2.0-67-io-codec-threadlocal-leak]]

### Task 69: TLAUDIT (IOTLLEAK-class retention audit)
Every ThreadLocal, every static mutable field, every long-lived registry/cache in src/main — each through the 67 cycle test.
- 6 ThreadLocal holders, 17+ static fields/collections
- **FINDINGS: NONE** (the only cycle was the IO factories' — fixed in 67)
- Closest cousin: `XdStorageObserverService.wrappers` (weak-key/strong-value cycle) — SAFE by designed cleanup
[[task-2.2.0-69-threadlocal-retention-audit]]

## 4. W-4d Memory Train

**Task 5 (W-4d):** disk-anchored scans, record-cache eviction, resource retention.

### Architecture:
- **Disk-anchored scans:** scans iterate records from base+journal, NOT the cache
- **Record-cache eviction:** LRU over committed/unlocked/non-infra records — behind config `cacheRecordsCap`
- **Resource retention:** hold the data resource only while transactions work with it

### Eviction policy:
- Committed-only (in-flight tx's staged records never evicted — break read-your-own-read)
- Unlocked-only (record under active lock is pinned)
- Non-infra (id-index/tree resources = structural — W-4b/search concern, not this one)
- **0 = off = today's exact behavior** (flag-gated default)

### Design decision:
- **On-heap LRU, not off-heap.** OPTIMIZATION-PROPOSAL-01 input (off-heap DirectByteBuffer/FFM, MapDB/Chronicle) REJECTED: release=8 bytecode constraint rules out modern FFM API, DirectByteBuffer lifecycle on 8 (Cleaner races, manual free) = fragility the house does not take into the riskiest surface (the read path).
[[task-2.2.0-05-w4d-memory-train]]

## 5. FK Cache (two disconnected caches)

**Task 21 (FKWRITE):** two disconnected caches: engine owns one, each FK resource creates its own.

- Cross-tx collisions: global `records` map keyed by pair.key(); tx B's insert hits tx A's record (idempotent skip) → lost/foreign pairs
- User staged partial integration: `XdStorageForeignKeyCache`/`XdStorageForeignKeyCacheRecord`/`XdStorageForeignKeyPair`
- 8 integration points into 2PC (all DONE, commit `9964901`)
- `performFirstPhaseCommit` = 16.7% profile (heads-file write-out; node records in separate per-node resources)
[[xdstore-fk-cache-redesign]]

## 6. Tree Overlay (per-tx overlay)

**Task 53 (TREEOVERLAY):** Move B+tree mutations from "in-place mutation + change-slot until commit" to **per-tx overlay** model.

- TX's key mutations (`insert`/`delete`) stage into tree's per-tx overlay
- Physical tree NOT mutated until commit
- Reads (`find`/`has`) merge physical snapshot with writing tx's overlay (read-your-own-write)
- **rollback = discard the overlay** — sound by construction (nothing to reverse)
- **commit = batch application of the overlay** in owning resource's phase-1 (inside INDEX_RESOURCE_ORDER window) through public btree path with per-op undo (undo(insert k) = delete k; undo(delete k,v) = insert(k,v))
- FK estate 372/0f/0e on overlay engine
- MassFillSecond: intermittent surviving systems (task-40 canonical-mutation contamination)
[[task-2.1.0-53-tree-overlay]]

## 7. Index-Resource Recovery

**Task 55 (IDXREC):** Index resources (id-index and search trees) have torn-base recovery gap.
- The torn-base-over-journal recovery (READSNAP, task 22) covers **DATA resources only**
- INDEX resources: journal-over-base machinery — but torn BASE file refuses loudly by design (S-1 posture: index journals replay only over readable base)
- Fix: READSNAP machinery generalized to index resources (landed 2026-12-04)
[[task-2.2.0-55-index-resource-recovery]]

**Task 62 (SEARCHREBUILD):** The torn-IO trigger rebuilds search tree from data fragments at the first find. The trees ARE derivable from data fragments (the indexed field values extract from same records the id-index rebuild reads).
[[task-2.2.0-62-search-tree-rebuild]]

## 8. Recovery

### Power loss
- After Phase 1 (journal-записи целы) → recovery через journal → база восстанавливается
- After Phase 2 (tx-commit.yaml) → recovery через tx-journal (redo-only)
- After tx-commit.yaml fsync → всё целое

### Task 48: W-4c (checkpoint-on-shutdown)
Checkpoint base files of **all** open resources at `XdStorage.shutdown()` and at open when journal exceeds size threshold (16 MB default).

### Task 50: COMMITMARK
Cross-resource commit marker (tx-commit.yaml). Process killed during commit = half-applied. One durable point of no return behind config flag, so after any crash the transaction is either wholly there or wholly absent.

### Task 19: TXJ v2
The protocol: BEGIN/ENTRY/EOF/COMMITTED. Recovery = redo-only. The fold bound to the last COMMITTED.
[[task-2.3.0-19-txjournal-protocol]]

---

*Собрано из 10+ документов KB. Ни один источник не даёт полный ответ на вопрос «как устроен кэш».
Этот документ — собранный ответ.*
