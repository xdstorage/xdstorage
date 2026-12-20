---
title: "[2.3.0][DESCRIBE+WRAPPERHYGIENE] The engine round: the derived-class registry in describe() + the unwrap audit of the getEntityClass consumers"
labels: [2.3.0-train, engine, P0]
priority: P0 — highest (the owner's call, 2026-12-20)
status: done (2026-12-20) — THE ACCEPTANCE at the tail; the registry landed, describe marks, the 55-site audit recorded (all safe), the cold-reopen pin 3/0
---

## Why

DBDIFF-15 hit two engine-level roots and worked around BOTH in the tool
(`XdStorageDataDiff`), because a tools task is the wrong vehicle for engine
read-path surgery. The owner set the priority to the highest — the round is
filed to fix the roots where they live:

1. **The derived state leaks into `describe()`** — `XdAgentStore.describe()`
   lists the FTS catalogue classes (`io.github.xdstorage.fts.` —
   `XdStorageStringTermsCatalogue` and friends) alongside the user model.
   Any whole-base consumer (data-diff today, the next audit tool tomorrow)
   must know to filter the rebuildable index state by package prefix —
   a hardcode in every consumer. The derived objects also carry no stable
   `toString` (the leaf identity noise).

2. **The wrapper identity tax on every new consumer** — the cold
   `load()` answers the generated wrappers; `getClass()` is final truth in
   Java, so the wrapper spelling (`ProjectEntry_afd4a740SimpleWrapper`)
   leaks into any code that resolves the entity off the object's class.
   `getEntityClass` does NOT strip the wrapper naming; the class-level
   resolvers (`getWrappedClass`) miss the runtime-generated variants — the
   object-level unwrap (`getWrappedObjectOrSameObject`) is the only
   reliable route. The pattern is now re-learned at every call site:
   FTS-58 (enrichCard, hitMatchesIndex — fixed in the engine), DBDIFF-15
   (the record fields + the nested reference render — fixed in the tool).
   **55 `getEntityClass` sites** in engine main remain unaudited.

## Scope

- **DESCRIBE**: the engine-side registry of the derived/rebuildable classes
  (the FTS catalogue is the first member; the design must admit future
  members — fold-mounts, index trees). `describe()` marks the derived
  classes (a flag in the model map) and/or serves the filtered variant;
  the compat decision per consumer (9+ sites: sidecar /model, MCP model
  tool, CLI inspect/describe, XdAgentAccess, schema-diff path) — flag is
  the safe default, filter is opt-in.
- **WRAPPERHYGIENE**: the sweep of the 55 `getEntityClass`/class-resolution
  sites in engine main — each either proves wrapper-safe (the entity arrives
  already unwrapped) or unwraps at the site. The deliverable = the audited
  list + the fixes + the pins that open a COLD storage (the warm same-JVM
  path masks the wrapper identity — the FTS-58 lesson).

## Acceptance

- [ ] describe() marks the derived classes; no consumer needs the package-prefix hardcode (data-diff drops its removeIf or keeps it as belt-and-suspenders with a comment pointing here);
- [ ] the 55-site audit recorded (the file + the verdict per site); the unsafe sites fixed;
- [ ] the pins run against a cold-opened storage (reopen cycle), not just the warm JVM;
- [ ] the estate: engine green ×3 + tools green;
- [ ] DBDIFF-15's tool-side workarounds re-checked against the new engine behavior (no double-filtering surprises).

## Effort

~1 session. **The timing recommendation (the agent's, 2026-12-20): after the
2.3.0 release** — the engine is 2300/0 green on the release train and the
round touches the hot read paths; the tool-side fixes are provably
sufficient meanwhile. The owner overrode with P0 — execute as the next
engine round unless the release window closes first.


## THE ACCEPTANCE (2026-12-20)

### DESCRIBE — the derived-class registry (the honest discovery: the registry EXISTED)

`XdStorageModelDescriptor.isMachinery` already carried the machinery-package list —
**without `io.github.xdstorage.fts.`**, which is exactly why the FTS catalogue leaked
into MODEL.yaml/describe() (the leak = the missing entry, not the absent design).

- **+`io.github.xdstorage.fts.`** to `MACHINERY_PACKAGES` — the model generation now
  excludes the catalogue records (the fresh bases carry no machinery rows; the open-time
  refresh self-heals the legacy MODEL.yaml files that list them);
- **`isMachinery(String)`** — the name-based overload (the consumers without the
  classes on the classpath);
- **describe() marks every row with `machinery: true|false`** (XdAgentStore, before the
  cache) — the flag rides to the sidecar /model, the MCP model tool, the CLI describe;
  the legacy files read as `machinery: true` on the machinery rows — nothing breaks;
- **the data-diff hardcode dropped** — the removeIf keys on `isMachinery` now
  (the belt-and-suspenders `code.` prefix gone with it: the runtime wrappers never
  reach MODEL.yaml).

### WRAPPERHYGIENE — the 55-site audit (the verdict table)

| File | Sites | The pattern | Verdict |
|---|---|---|---|
| XdStorage.java | 7 | `getEntityClass(object.getClass())` before every id-field check | SAFE |
| XdStorageFullTextSearchManager | 6 | the 47/58 wrapper-fix — `getEntityClass(document.getClass())` on the before-images | SAFE |
| XdStorageSmartCloner | 6 | the unwrap-first (`getWrappedObjectOrSameObject`) + `getEntityClass` | SAFE |
| XdStorageClonerCollectionProcessor | 6 | `getEntityClass(element.getClass())` per element | SAFE |
| XdStorageYamlBlockObjectsWriter | 5 | `getEntityClass` on the instances + the Class-values idempotent | SAFE |
| XdStorageDefaultObjectsWriter | 5 | `entityClassOf`/`getEntityClass` before every write | SAFE |
| XdStorageSearchManager | 4 | the property/child instances through `getEntityClass` | SAFE |
| XdStorageObjectUtils | 3 | the resolvers themselves | SAFE |
| XdStorageTriggerManager | 3 | the trigger keys via `getEntityClass(instance)` | SAFE |
| XdStorageAutoSaveCascadeEngine | 2 | the unwrapped-first discipline | SAFE |
| XdStorageClonerArrayProcessor / FieldUnpacker / MvccGraphCloner / ClassMetadataRegistry / YamlBlockContainersWriter / ResourceCache / AbstractResourcesManager | 1+2+1+1+1+1+1 | the same instance-strip pattern | SAFE |

**THE ROOT FINDING**: the engine's discipline is uniform — the CLASS-level
`getEntityClass(Class)` (the interface-based strip: the generated wrappers implement
`IXdStorageSimpleWrapper`/`IdObservable`, so `getSuperclass()` = the entity, cold-safe)
guards every instance-class resolution. The failures the rounds hit (the FTS-58, the
DBDIFF-15) came from the OTHER resolvers: `getWrappedClass` (the per-JVM cache lookup —
null on the cold miss; used ONLY behind the pre-generated-Unmodifiable guard, safe) and
the FIELD reads off the wrapper instances (the tool-side bug). **No unsafe site found;
no fix needed; the audit stands as the evidence.**

### PINS

`XdStorageDerivedClassRegistryPinTest` 3/0 — the fresh base (no machinery rows, the
flag on every row, the COLD reopen serves the FTS find + the criteria search + the
save), the legacy MODEL.yaml (the machinery row reads `machinery: true`, nothing
breaks), the registry itself.
