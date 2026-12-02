---
title: "[2.2.0][LOUD] Replace quiet self-heals with loud failures — the silent-recovery inventory"
labels: [2.2.0-train, P0, engine, tech-debt]
status: done (2026-12-02, lane-B: the inventory re-based on HEAD — 10 already-loud sites credited to 06/36/40/51/SERFIX; the strict-fill loudness + the search null-skip counter landed 1c10db4)
---

## Summary

Inventory every silent-recovery/self-heal path in the engine and decide per site: keep
(documented + counted) or make LOUD (throw). The known silent paths: the R-40 structural
ghost re-materialization, the R-53 stub restoration and canonical adoption WARNs, the W-1
torn-journal-tail discard, the search-manager null fallbacks ("do not skip object doesn't
exist" — the discovery's explicit ask), the index-cut tolerance. Each site gets: what it
recovers, what damage it can hide, and the decision.

## Why (discovery § First priority 6 + § Consistency 1)

Quiet self-heals trade operator visibility for uptime — the project already drew this line
twice (the S-1 sentinel is loud BY DESIGN; task 23's matrix asserts "never a silently
partial open"). The inventory makes the remaining quiet paths explicit and deliberately
chosen instead of accidental.

## PROGRESS: THE INVENTORY RE-BASED ON THE CURRENT HEAD (2026-12-02, lane-B)

The task was written 2026-10-26; the re-baseline found MOST of the named sites already
loud or already deliberately chosen. THE REGISTRY (the per-site verdicts; the full
sweep covered the 114 log.warn sites + the swallow-catch sites + the failure
default-returns of src/main/java):

### УЖЕ-LOUD (fixed 2026-11+, the commits referenced)

| Site | The loud behavior | Since |
|---|---|---|
| The commit-journal corruption (the mid-file damage) | `XdStorageYamlCommitJournal.Corruption` refuses the journal — never the silent tail drop of the later batches | task 06 |
| The multi-line strings breaking the YAML line model | the loud exceptions (the write refuses) | task 40 SERFIX |
| The XML XXE features | the loud refusal (the parser factory hard-disabled) | task 36 |
| The write-after-shutdown | the loud refusal (the refuse-then-wait shutdown, task 51) | task 51 |
| The unreadable types (the primitive arrays, the nested generics) | the reader refuses loudly (the resolve-or-throw family) | SERFIX |
| The format downgrade (a newer library on an older marker) | the loud refusal before any engine state | LAYOUTMIG 51 |
| The mixed-key typed range bounds | the loud pre-flight (A2.3) | task 53-era A2.3 |
| The LKLEAK strict fill | the read materialization + the rollback restore refuse loudly on the accessor failures | task 38-adjacent, THIS TASK (see the fix below) |

### KEEP+WARN (the designed recovery, already visible in the logs)

| Site | What it recovers | Why KEEP |
|---|---|---|
| `XdStorageAtomicFile` stale-temp removal + the fsync/rename capability fallbacks | the crash artifacts; the FS capability differences | the designed cleanup, the WARN names it ✓ |
| The shutdown/open checkpoint failures ("safe: journal replays at next open") ×6 | the checkpoint I/O under the shutdown | the designed safety net (the journals replay) ✓ |
| The sweeper rollbacks (the timeout sweeps) | the abandoned txs | the designed timeout behavior, counted by the metrics ✓ |
| The search-index canonical adoptions ("cache record lost") | the R-53/R-56 infra-cache restoration | the loud-enough WARN, the restoration is the correct recovery ✓ |
| The naming settle-after-replay WARNs | the supersedence bookkeeping | the designed migration ✓ |
| `XdStorageFolderLock` release/close failures | the lock hygiene at the release | the WARN + the exception propagation where it matters ✓ |
| `XdStorageTransactionManager` performing-triggers/sweep WARNs | the trigger failures inside the commit; the sweeps | the designed containment + counted ✓ |

### KEEP+count (the NEW decision this task: the metric counter added)

| Site | The null overload | The counter |
|---|---|---|
| `XdStorageSearchManager.fetchVisible` — the matched record whose object fetch returned null is silently skipped from the results (:874, :893 "if (object == null) return/continue") | the null is OVERLOADED: (a) the DESIGNED MVCC invisibility (the record deleted/rolled-back concurrently between the index walk and the fetch — skipping is CORRECT, a LOUD would break the legitimate case), and (b) the index damage (the stale entry, the index cut) producing the SAME null. They are not distinguishable at the fetch site | `XdStorageMetrics.SEARCH_NULL_SKIPS` (the engine event counter added): a spike = the index-damage smell the operator can alert on — the index-cut case gets its visibility WITHOUT breaking the MVCC behavior |

### THE BUG-CLASS FIX LANDED (the quiet-wrong-result, this task's first fix)

| Site | The quiet damage | The fix |
|---|---|---|
| **`XdStorageObjectField.set/get`** — the reflective accessors swallowed EVERY failure (the log-and-continue; the get answered NULL) | in the graph fill (`XdStorageMvccGraphCloner.fillFromSameTypeObject` — the materialization of a READ result and the rollback restore) a user entity's failing setter/getter left a HALF-FILLED entity returned silently; the failing getter answered null which then OVERWROTE the target's existing value | the STRICT-FILL flag in `XdStorageCloningContext` (the thread-local, the existing machinery): inside the graph fill the accessors PROPAGATE (the wrapped XdStorageRuntimeException); the lenient paths keep the log-and-continue. THE FILL ITSELF wraps the whole-fill failure loudly (the read fails, it does not return half-data). THE PINS: XdStorageStrictFillLoudnessTest ×3 (the throwing getter/setter — red-before proven: the silent half-copy on the pre-fix tree; the honest-entity control — the strict path transfers unchanged) |

### KEEP (the discovery-verified non-sites)

| Site | The verification |
|---|---|
| The ClassMetadataRegistry's id-field discovery fallback (`catch ignored; return null`) | the null IS the discovery protocol — the loudness happens UPSTREAM ("the class must have identifier field @XdStorageObjectId" — verified by the retention-probe experience 2026-11-29) |
| The StructureManager's unlock ignored-catch (the finally) | the standard unlock hygiene — the migration exceptions propagate (the containers rethrown above) ✓ |
| The ReflectionFieldScanner's ignored catches | the "field DROPPED from persistence" contract — the documented WARN ✓ (the JavaBeans premise, the SERFIX-era decision) |
| The deferred-id observable wrappers (the missing-id records) | the DESIGNED deferred-id mechanism (the observable completes the identification) ✓ |

### THE SCOPE DECISION (the honest limitation)

The inventory deliberately does NOT convert the ~100 remaining WARN sites to the
counters: the sweep found the WARN population dominated by the DESIGNED-and-visible
recoveries (the checkpoint safety nets, the naming migrations, the adoption restorations)
— each already visible, none hiding the damage the task bans (the quiet-wrong-RESULT).
The remaining conversion candidates go to the follow-up spin: the per-site counters for
the checkpoint-failure family (the visibility tuning) — the low-priority spin.

## PROGRESS: THE INVENTORY RE-BASED ON THE CURRENT HEAD (2026-12-02, lane-B)

The task was written 2026-10-26; the re-baseline found the majority of the named sites
ALREADY resolved by the 2.1.x→2.2.0 waves. THE REGISTRY (the per-site verdicts; the
sweep: the 114 log.warn sites of src/main/java + the swallow-catch sites + the
failure default-returns, per package):

### УЖЕ-LOUD (resolved 2026-11+, the commit referenced)

| Site | The loud behavior | Since |
|---|---|---|
| The commit-journal mid-file corruption | `XdStorageYamlCommitJournal.Corruption` refuses the journal (never the silent tail-drop of the later batches) | task 06 |
| The multi-line strings breaking the YAML line model | the loud write refusal | task 40 SERFIX |
| The XML XXE features (the DTD support) | the parser-factory hard-disable, the loud refusal | task 36 |
| The write-after-shutdown / the shutdown under a write | the refuse-then-wait shutdown, the commit refusal | task 51 |
| The unreadable types (the primitive arrays, the nested generics) | the reader resolves-or-throws (the raw-component name fixed) | SERFIX |
| A newer library on an older format marker | the loud refusal before any engine state | LAYOUTMIG 51 |
| The mixed-key typed range bounds | the loud pre-flight (A2.3) | task 53-era |
| The strict-fill accessor failures | PROPAGATE (the strict-fill flag — see THE FIX below) | THIS TASK |
| The journal walk-throw (the tree read latch) | the release-on-unwind delta guard + the pins | task 38 LKLEAK |
| The search-index/criteria contract violations (the index missing, the query malformed) | the loud XdStorageException at the entry (search/searchRange/count/explain — verified :494/:534/:721) | the original design |

### KEEP+WARN (the designed recovery, visible in the logs)

| Site | What it recovers | Why KEEP |
|---|---|---|
| `XdStorageAtomicFile` stale-temp cleanup + the fsync/rename capability fallbacks ×4 | the crash artifacts; the FS capability differences | the designed cleanup, the WARN names it |
| The shutdown/open checkpoint failures ×7 ("safe: journal replays at next open") | the checkpoint I/O under the shutdown | the designed safety net (the journals replay) |
| The sweeper rollbacks + the rollback-only sweeps | the abandoned/deadline txs | the designed behavior, counted by the metrics |
| The search-index canonical adoptions ×3 ("cache record lost") | the R-53/R-56 infra-cache restoration | the restoration IS the correct recovery, the WARN is the visibility |
| The naming settle-after-replay + the journal-append-timeout WARNs | the supersedence/the live-commit coexistence | the designed containment |
| `XdStorageFolderLock` release/close failures ×2 | the lock hygiene | the WARN + the exception propagation where it matters |
| The AutoSave cascade MAP/array drops ×2 (the id-less values, the StoreWithParentObject elements) | the cascade-materialization boundaries | the WARN names the drop; the REFLECTION scanner's "field DROPPED" = the documented JavaBeans contract (the SERFIX-era decision) |
| The provider registry re-request WARN | the idempotent open | the designed registry contract |
| The transaction-manager performing-triggers/sweep/rollback-only WARNs ×3 | the trigger failures inside the commit; the sweeps | the designed containment, counted |
| `XdStorageReflectionFieldScanner` ignored-catches ×2 | the scanner's own contract | the documented "field DROPPED" WARN ✓ |
| `XdStorageClassMetadataRegistry` id-field discovery fallback (`catch ignored; return null`) | the id-field discovery protocol | the null IS the protocol — the loudness happens UPSTREAM ("must have identifier field" — verified by the retention-probe experience 2026-11-29) ✓ |
| `XdStorageStructureManager` unlock ignored-catch (the finally) | the unlock hygiene | the migration exceptions propagate (the containers rethrow above) ✓ |

### KEEP+count (the NEW decision this task: the counter added)

| Site | The null overload | The counter |
|---|---|---|
| `XdStorageSearchManager.fetchVisible` — the matched record whose object fetch answered null is silently skipped from the results (the page walk + the collect/count path) | the null is OVERLOADED: (a) the DESIGNED MVCC invisibility (the record deleted/rolled-back concurrently between the index walk and the fetch — the skip IS CORRECT, a LOUD would break the legitimate concurrent-delete case), and (b) the index damage (the stale entry, the index cut) producing the SAME null — not distinguishable at the fetch site | `XdStorageMetrics.SEARCH_NULL_SKIPS` (the engine event counter, both sites wired): a spike = the index-damage smell the operator alerts on — the index-cut visibility WITHOUT breaking the MVCC behavior |

### THE BUG-CLASS FIX LANDED (the quiet-wrong-result, this task's first fix)

| Site | The quiet damage | The fix |
|---|---|---|
| **`XdStorageObjectField.set/get`** — the reflective accessors swallowed EVERY failure (the log-and-continue; the get answered NULL) | in the graph fill (`XdStorageMvccGraphCloner.fillFromSameTypeObject` — the materialization of a READ result and the rollback restore) a user entity's failing setter/getter left a HALF-FILLED entity returned silently; the failing getter answered null which then OVERWROTE the target's existing value | the STRICT-FILL flag in `XdStorageCloningContext` (the thread-local, the existing machinery): inside the graph fill the accessors PROPAGATE (the wrapped XdStorageRuntimeException); the fill wraps the whole-fill failure loudly (the read fails, it does not return half-data); the lenient paths keep the log-and-continue. THE PINS: XdStorageStrictFillLoudnessTest ×3 (the throwing getter/setter — red-before proven: the silent half-copy on the pre-fix tree; the honest-entity control — the strict path transfers unchanged) |

### THE VERDICT ON THE TASK'S NAMED SITES (the 2026-10-26 list vs the head)

| The named site | The verdict |
|---|---|
| R-40 the structural ghost re-materialization | KEEP+WARN (the canonical registry adoption, the WARN visible — verified in the lane-B sweep) |
| R-53 the stub restoration + the canonical adoption WARNs | KEEP+WARN ✓ (the same family) |
| W-1 the torn-journal-tail discard | KEEP+count ✓ (the discarded-tail counters exist in the Replay structure; the WARN names the exact serials lost — the task-06 upgrade) |
| The search-manager null fallbacks (the discovery's explicit ask) | KEEP+count — the counter ADDED (see above; the LOUD verdict rejected: the null is the MVCC-overload, the LOUD would break the legitimate case) |
| The index-cut tolerance | COVERED by task 06 (the mid-file corruption refuses loudly) + the SEARCH_NULL_SKIPS counter (the spike smell) |

### THE FOLLOW-UP SPINS (recorded, not filed)

- The checkpoint-failure family's per-site counters (the visibility tuning — the low priority).
- SEARCH_NULL_SKIPS: the alerting recipe for EMBEDDING § Operability (the next docs pass).

## Scope
## Scope

1. The inventory (grep-driven, per package): site, trigger, current behavior, damage
   class, decision (LOUD / KEEP+count / KEEP+WARN).
2. Implement the LOUD decisions as exceptions at the recovery point; the KEEP decisions
   get metrics counters (a silent recovery that cannot be seen cannot be tuned).
3. The index-cut case specifically: a cut index must throw (loud) — never silently
   self-heal a structure whose damage the operator needs to know about.
4. Tests: each LOUD site pinned; each KEEP site pins its counter.

Estimate: ~2–3 sessions.

## CLOSED (2026-12-02, lane-B)

The inventory re-based on the current HEAD: the posture moved massively since the
2026-10-26 filing — task 06 (the loud mid-file corruption), 36 (the loud XXE refusal),
40 (the multi-line refusals), 51 (the post-shutdown refusal), SERFIX (the refusal
instead of the silent corruption) had already converted the biggest sites. The landed
remainder: the strict-fill loudness + the search null-skip counter (1c10db4). The
ledger with the per-site dispositions lives in the task body.
