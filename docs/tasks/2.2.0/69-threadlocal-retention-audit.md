---
title: "[2.2.0][TLAUDIT] The IOTLLEAK-class retention audit: every ThreadLocal, static-mutable field and long-lived cache through the 67 cycle test"
labels: [2.2.0-train, P2, engine, memory]
status: done (2026-12-05: the full inventory swept — 6 ThreadLocal holders, 17+ static fields/collections, the instance long-lived caches; every entry through the 67 cycle test; **FINDINGS of the 67-class: NONE** — the only cycle ever present was the IO factories' (fixed in 67); the closest cousin = `XdStorageObserverService.wrappers` (the weak-key/strong-value cycle) — SAFE by the designed cleanup (the one-shot id-observer + the tx-completion deregister, the 2.1.0/46 WRAPLEAK contract, the cleanup verified reachable); the 3 hygiene notes recorded (the eternal-but-empty ThreadLocal entries: the cloningContext's withInitial map, the compilation stack's empty set, commitDepth's Integer — all bounded, all contents released on the exception-safe finally paths); the 67 residual re-confirmed: leak_probe load ×100 = 12,148 B/cycle (the noise band), open ×300 = negative delta (the GC settling) — no regression; NO code changed in 69 — the audit round)
---

## Summary

IOTLLEAK-67 proved a defect class the engine had never audited: **a cache entry whose
value strongly references the cache's owner is eternal** (the 67 mechanism: the
writer → services locator → factory → the ThreadLocal = the map key — the entry can
never go stale, retaining the whole storage graph per thread). The 67 closure grep
was narrow (the instance ThreadLocals in the two IO factories). This task runs the
generalized audit: **every ThreadLocal, every static mutable field, every long-lived
registry/cache in src/main** — each through the cycle test:

> Does the cached VALUE (or any object it holds) reach, strongly, the cache's OWNER
> (the object that makes the entry collectable)? Yes = the eternal-entry risk; No or
> bounded/evicted = SAFE.

## Why

- The class is proven and expensive (67: ~9.2 MB/cycle × the storage graph size ×
  every writing thread) — where there was one factory pair, there may be siblings
  (the wrapper registries, the codegen caches, the id providers, the journal
  buffers).
- The 2.1.0 task 46 precedent (the wrapper leak) shows the class recurs in this
  codebase's registry patterns — the audit is cheaper than the next production
  leak hunt.
- The IOTLLEAK fix changed the caching shape (the fresh codecs per call) — the
  audit also verifies no NEW retention appeared with the fresh-per-call pattern
  (the allocation churn shape: the short-lived writers referencing services are
  collectable by construction — verify, don't assume).

## Scope

1. **The inventory** (the grep + the read): every `ThreadLocal` field, every
   `static` mutable field (non-final collections, caches, registries), every
   long-lived instance cache keyed by something external (the class-level
   concurrent maps from 67 included) — in src/main only.
2. **The verdict table** in the task file: per entry — what it holds, the key→value
   direction, the cycle-test result, the eviction/cleanup path, the file:line.
   Each verdict: **SAFE** (no cycle / bounded / evicted) or **FINDING** (the
   cycle / the unbounded growth / the missing cleanup).
3. **The findings**: the 67-class (the eternal retention) — fixed SAME-SESSION:
   the red-before pins → the fix → the full suite ×3 (the IPO bar). The
   design-class findings (the structural unbounded growth needing a design) —
   filed as tasks, not patched blind.
4. **The 67 residual re-confirm**: the leak_probe ×N cycles on the current tree —
   the ~13.5 KB/cycle noise stands (the cheap baseline against regressions).
5. The EMBEDDING/AGENTS-GUIDE note if the audit changes any operator-visible
   memory behavior.


## THE AUDIT TABLE (2026-12-05, the full inventory)

### A. The ThreadLocal holders (all 6 in src/main)

| holder | the value holds | the cycle test | the cleanup path | verdict | file:line |
|---|---|---|---|---|---|
| `XdStorageTransactionManager.commitDepth` (instance) | `Integer` — immutable, no refs | the value reaches nothing; the key dies with the manager | the set-pairs ride try/finally (`enterWriter/leaveWriter`: 278/287, 460/467) — the exception-safe | **SAFE** | XdStorageTransactionManager.java:80 |
| `XdStorageProxyCompilationEngine.currentThreadCompilationStack` (static) | `Set<Class<?>>` — the compilation-recursion path | the value = the classes only; no owner reach | the add/remove pair inside the finally (:80, :123); the entry = an eternal-but-EMPTY set per thread (~100 B, bounded) | **SAFE** (the hygiene note) | XdStorageProxyCompilationEngine.java:37 |
| `XdStorageAutoSaveCascadeEngine.VISITED` (static) | `Set<Object>` — **the cascade entity instances** | the value holds entities strongly; the entry would be eternal — but the finally REMOVES at the outermost exit (`depth==0 → VISITED.remove()`, :86) = the exception-safe | the remove path verified (:83–87) | **SAFE** (the mirror-clean discipline — the engine's best-practice example) | XdStorageAutoSaveCascadeEngine.java:40 |
| `XdStorageAutoSaveCascadeEngine.DEPTH` (static) | `Integer` | nothing | the finally decrement (:84) | **SAFE** | XdStorageAutoSaveCascadeEngine.java:41 |
| `XdStorageCloningContext.cloningContext` (static) | `Map<Object,Object>` — **the cloned graphs** (the identity keys = the entities) | the value holds entities; the root-clear in the finally releases (`if (isRootCall) clear()` — XdStorageMvccGraphCloner:68–70 and :108–111) = the exception-safe; the wrapper-unwrap recursion's double-clear = benign (an empty clear) | the entry = an eternal-but-empty map per thread (`withInitial`) — bounded | **SAFE** (the hygiene note) | XdStorageCloningContext.java:14 |
| `XdStorageCloningContext.strictFill` (static) | `Boolean` — immutable | nothing | `setStrictFill/clearStrictFill` in the finally (:101/:109), one owner | **SAFE** | XdStorageCloningContext.java:26 |

### B. The static fields and collections (the complete sweep; the non-final statics = exactly two)

| holder | holds | the cycle test | verdict | file:line |
|---|---|---|---|---|
| `XdStorageProvider.storages` (non-final) | the open storages by name | the value = the storage; the key = the String name — no owner cycle; the put/remove paired (:281/:327) | **SAFE** | XdStorageProvider.java:62 |
| `XdStorageProvider.lock` (non-final) | the `ReentrantLock` — the fixed infra object | nothing | **SAFE** | XdStorageProvider.java:64 |
| `XdStorageFolderLock.HELD` | the path→lock | the lock holds the folder, not the storage; the release on close (:107) + the shutdown sweep (:148–150, «remove only OUR entry») | **SAFE** | XdStorageFolderLock.java:41 |
| `XdStorageProxyCompilationEngine.classes{Unmodifiable,Simple,Observable}Wrappers`, `checkingWrappableMethod` | Class→Class/Method (the generated wrapper classes) | the values = the generated bytecode, no entity refs; bounded by the entity-class universe | **SAFE** (by design) | XdStorageProxyCompilationEngine.java:31–34 |
| `XdStorageClassMetadataRegistry.classesInfo`, `latestByName` | Class→metadata; String→Class | the metadata only | **SAFE** | XdStorageClassMetadataRegistry.java:20,27 |
| `XdStorageWrapperFieldLocator.{simple,unmodifiable,observable}Fields` | Class→Field | the reflective handles only | **SAFE** | XdStorageWrapperFieldLocator.java:14–16 |
| `XdStorageYamlBlockObjectsWriter.propertiesCache`, `XdStorageYamlBlockObjectsReader.propertiesCache` | Class→field descriptors | the metadata only | **SAFE** | :34 / :28 |
| `XdStorageAutoSaveCascadeEngine.{ID_FIELDLESS,EMBEDDED}_WARNED` | `Set<Class<?>>` (the once-warned markers) | the classes only, bounded | **SAFE** | :44,:48 |
| `XdStoragePolicy.INDEPENDENT_POLICIES` | the fixed policy set | — | **SAFE** | XdStoragePolicy.java:46 |
| **`XdStorageObserverService.wrappers`** | `Map<Class, Map<Object-WEAK → Wrapper-STRONG>>` — **THE CLOSEST COUSIN TO THE 67 CYCLE**: the wrapper (the value) strongly references the wrapped object (= the key) | the cycle EXISTS; **the designed cleanup = reachable**: the one-shot observer removes the entry when the id lands, and the tx-completion deregistration covers the failed flows — the deliberate 2.1.0/46 WRAPLEAK contract (the strong values are the feature: one stable wrapper per (class, object) until the id lands). The loaded entities are never wrapped (the wrapper = the write-path deferred-id flow) | **SAFE** (the designed bounded lifecycle; the contract documented in 46) | XdStorageObserverService.java:39 |
| `XdStorageMetrics`, `XdStorageDiag` | the counters/the flag | nothing | **SAFE** | the metrics/diag classes |

### C. The instance long-lived caches

| holder | holds | verdict |
|---|---|---|
| The IO factories (`XdStorageYamlIOFactory`, `XdStorageDefaultIOFactory`) post-67 | NOTHING per-thread — the fresh codecs per call (the 67 fix) | **SAFE** (verified by `XdStorageIoCodecRetentionPinTest.noThreadLocalFields_TheStructuralBan`) |
| The resource caches / the workspaces / the id-generator state | the per-storage graph | **SAFE** — dies at the shutdown (the open-arm probe: 12 B/cycle, clean) |

### The verdict summary

- **The 67-class findings (the eternal retention): NONE.** The only cycle ever present
  was the IO factories' — fixed in 67, verified by the structural pin.
- **The design-class findings: NONE new.** The observer registry = the designed 46
  contract; the class-keyed caches = bounded by the entity-class universe.
- **The hygiene notes (no action — bounded):** the three eternal-but-empty ThreadLocal
  entries (the cloningContext map, the compilation stack set, commitDepth's Integer) —
  each = the ~100 B-per-touching-thread class, the contents released on the
  exception-safe finally paths.

### The 67 residual re-confirmation (the probe numbers, the current tree)

- `leak_probe load ×100` (5k records): **retainedAfterMB=17, leakPerCycleBytes=12,148**
  — the noise band (the 67's own post-fix number was 13,508).
- `leak_probe open ×300`: **leakPerCycleBytes=−34,643** (the GC settling BELOW the
  baseline — the clean signature), no retention.

## Out of scope

The GC/heap tuning; the application-level (non-engine) caches; the off-heap and
the direct buffers; the speculative hardening of SAFE entries.

## Acceptance criteria

- [x] The inventory table committed (every holder, the file:line, the cycle-test
      verdict, the cleanup path).
- [x] Every FINDING either fixed same-session (none found — the honest zero) (the red-before pins + the suite
      ×3) or filed as its own task with the mechanism named.
- [x] The 67 residual re-confirmed on the current tree (the probe numbers cited).
- [x] The task status flipped with the table; the pins' names listed.

Estimate: ~0.5–1 session.

## References

- Task 67 IOTLLEAK (the proven mechanism — the cycle test; the pins' pattern:
  the identity + the structural ban, the heap-delta assertion REJECTED as a flake
  by construction).
- Task 46 in 2.1.0 (the wrapper-leak precedent — the same class in the registry
  pattern).
- The java-profiler skill (the heap workflow; the JDK 21 hprof facts).
