# 2PC (Two-Phase Commit) — XdStorage Transaction Protocol

> Документ собран из записей в KB (440 документов, 215 задач, 580 рёбер).
> Ни один источник не даёт полный ответ. Этот документ — собранный ответ.
>
> Связанные документы:
> - [task-2.1.0-34-cache-commit-protocol](task-2.1.0-34-cache-commit-protocol) — audit 2PC body duplication
> - [task-2.1.0-45-illegal-state-commit-diagnosis](task-2.1.0-45-illegal-state-commit-diagnosis) — rollback racing commit
> - [task-2.1.0-48-checkpoint-on-shutdown](task-2.1.0-48-checkpoint-on-shutdown) — W-4c power-loss between commits
> - [task-2.2.0-50-commit-marker](task-2.2.0-50-commit-marker) — cross-resource point-of-no-return
> - [task-2.3.0-19-txjournal-protocol](task-2.3.0-19-txjournal-protocol) — TXJ v2 protocol
> - [xdstore-fk-cache-redesign](xdstore-fk-cache-redesign) — 14+ resources + 2PC integration
> - [xdstore-durability-map](xdstore-durability-map) — 8 integration points FK→2PC
> - [FOREIGN_KEYS.md](FOREIGN_KEYS.md) — FK 2PC integration (8 POINTs)
> - [xdstore-2.3.0-16-tm-product-docs-replacement](task-2.3.0-16-tm-product-docs-replacement) — deferred-task mention
> - [task-2.3.0-31-idxconc](task-2.3.0-31-idxconc) — last XPROC read-side remnant
> - [task-2.3.0-29-docs-release](task-2.3.0-29-docs-release) — docs-release checklist (2PC part)

## 1. Почему двухфазный

Транзакция пишет в **N ресурсов** (data-fragments, id-index, search-index, FK trees, ...). Каждый ресурс — отдельный journal + base-file. Если publish атомарный на одном ресурсе, но упал на другом — получаем **полуприменённую транзакцию** (одна часть на базе, другая нет → «Illegal state of record to commit»).

2PC решает это: Phase 1 journal-ит **все** ресурсы (crash-safe), Phase 2 publishes **все** (atomic rename). Либо всё, либо ничего.

## 2. Архитектура

```
XdStorage.commit(tx)
  └── XdStorageCacheCommitProtocol.commit(tx)
        ├── prepareCommit()         ← Phase 1 (write to disk)
        │     → для каждого IXdStorageResource:
        │       resource.prepareCommit(tx)
        │       → journal-ит изменения (append-only record file)
        │       → base files НЕ обновлены
        │
        ├── performSecondPhaseCommit() ← Phase 2 (publish)
        │     → для каждого IXdStorageResource:
        │       resource.performSecondPhaseCommit(tx)
        │       → publishes base files (atomic rename)
        │       → транзакция видна всем чтениям
        │
        └── append tx-commit.yaml   ← cross-resource point-of-no-return
              → fsync at durableWrites COMMITMARK site
              → если упал здесь → recovery через tx-journal
```

**Ресурсы (14+):** IXdStorageResource, XdStorageResource, XdStorageHashIndexResource,
XdStorageBTreeIndexResource, XdStorageForeignKeyResource, ... (полный список в
[task-2.1.0-34-cache-commit-protocol](task-2.1.0-34-cache-commit-protocol), [xdstore-fk-cache-redesign](xdstore-fk-cache-redesign)).

## 3. Фазы подробно

### Phase 1: prepareCommit()

Каждый ресурс journal-ит изменения. Это **atomic** (append to disk = crash-safe).
После фазы 1: все journal-записи на disk, но base files = snapshot.
Транзакция не видна другим чтениям (read-your-own-read через overlay).

**Почему после Phase 1 committed = «всё записано, но не опубликовано»:**
> «после первой фазы уже всё записано, так что можно смело ставить committed» — owner, 2026-12-09.
> [[xdstore-durability-map]]

### Phase 2: performSecondPhaseCommit()

Каждый ресурс publishes (atomic rename base files). После фазы 2: база полностью обновлена.

### Commit marker: tx-commit.yaml

Cross-resource point-of-no-return. Одна append-only record per commit.
[[task-2.2.0-50-commit-marker]]

## 4. Интеграция FK (8 POINTs)

FK engine интегрирован в 2PC через 8 точек (все DONE, commit `9964901`).
[[FOREIGN_KEYS.md]]

| POINT | Где | Что |
|---|---|---|
| 1 | Engine → resource (income/outcome insert) | stage INSERT intent + tree write |
| 2 | Resource `performFirstPhaseCommit` | validate trio (pendingFks + cache + changeRegistry) |
| 3 | Engine PERFORM (update) | pair bookkeeping on parent-update diff |
| 4 | Resource `performSecondPhaseCommit` | `cache.promoteAllForTransaction(tx)` |
| 5 | DELETE paths | later-wins over earlier INSERT |
| 6 | `commit()` | `foreignKeyEngine.commitAllFxPairs(tx)` |
| 7 | `rollback()` | `foreignKeyEngine.releaseFxPairs(tx)` |
| 8 | Resource `release(tx)` | write-set + waiter + listener cleanup |

## 5. История багов (почему 2PC не трогать)

### Task 45: RECIDENT (Illegal state of record to commit)
Timeout-sweeper rollback raced in-flight commit. Phase-1/Phase-2 arming disarmed by another tx's rollback.
Фикс: rollback-only gates между фазами (loud RBCAUSE abort).
[[task-2.1.0-45-illegal-state-commit-diagnosis]]

### Task 34: CACHE2PC
Phase-1/Phase-2 bodies near-identical (copy-paste duplication). Legacy rollback order.
[[task-2.1.0-34-cache-commit-protocol]]

### Task 48: W-4c checkpoint-on-shutdown
Power loss between commits = unbounded data loss. Fix: checkpoint at shutdown.
[[task-2.1.0-48-checkpoint-on-shutdown]]

### Task 50: COMMITMARK
Cross-resource commit marker (tx-commit.yaml) — один commit = several journals.
Process killed during commit = half-applied without marker.
[[task-2.2.0-50-commit-marker]]

### Task 19: TXJ v2
The protocol: BEGIN/ENTRY/EOF/COMMITTED. COMMITTED fsynced right after phase-1 flush.
Recovery = redo-only. The fold bound to the last COMMITTED.
[[task-2.3.0-19-txjournal-protocol]]

## 6. Recovery

### Power loss
- После Phase 1 (journal-записи целы) → recovery через journal → база восстанавливается
- После Phase 2 (tx-commit.yaml) → recovery через tx-journal (redo-only)
- После tx-commit.yaml fsync → всё целое

### Crash recovery (Task 19)
1. `XdStorageTxJournalV2` (journal/tx-journal-v2.log, header 'XDJ v2')
2. Recovery в ServicesLocator = COMMITTED set UNIONs into v1 committed filter
3. DISCARD SWEEP: orphaned per-resource journals of discarded txs deleted
4. Fold bounded by serial

### Task 50: crash during commit
A commit holds each resource's commit lock (fair ReentrantLock) from acquisition through both phases.
Phase 1: appends every journal. Phase 2: publishes every cache.
Without tx-commit.yaml: exactly one of two rows survives (the other is orphaned).

## 7. Документация (не в базе)

- [W4-DESIGN.md](docs/W4-DESIGN.md) — governing design (W-4a: hash-index journaling, W-4b: search-tree logical-op journal, W-4c: checkpoint-on-shutdown + self-heal)
- [ANALYSIS-ARCHITECTURE.md](docs/ANALYSIS-ARCHITECTURE.md) — the full engine specification (modules, transaction model, indexes, cache)
- [WRITE-PATH-DESIGN.md](docs/history/WRITE-PATH-DESIGN.md) — phase W design (journal + checkpoint) — FROZEN
- [SRE-OPTIMIZATION-PLAN.md](docs/history/SRE-OPTIMIZATION-PLAN.md) — SRE phases 0/S/W/O/C; W-4a/b/c DONE
- [OPTIMIZATION-PLAN.md](docs/history/OPTIMIZATION-PLAN.md) — engine campaign R-1..R-59

## 8. Перспективы

- W-4d (disk-anchored scans + eviction) = gated (2.2.0/2.3.0)
- Lost-update window (stage→commit) = user decision pending (pre-tag fix vs loud EMBEDDING/GUIDE limitation)
- Convoy ordering (resources acquisition order) = Task 15 convoy-pin-flake (deadlock prevention)

---

*Собрано из 8+ документов KB. Ни один источник не даёт полный ответ на вопрос «как работает 2PC».
Этот документ — собранный ответ.*