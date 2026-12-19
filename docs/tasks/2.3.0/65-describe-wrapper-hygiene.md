---
title: "[2.3.0][DESCRIBE+WRAPPERHYGIENE] The engine round: the derived-class registry in describe() + the unwrap audit of the getEntityClass consumers"
labels: [2.3.0-train, engine, P0]
priority: P0 — highest (the owner's call, 2026-12-20)
status: open (filed 2026-12-20 from the DBDIFF-15 round — both symptoms worked around tool-side, the engine roots stay)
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
