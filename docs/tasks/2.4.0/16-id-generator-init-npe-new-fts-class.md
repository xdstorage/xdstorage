---
title: "[2.4.0][ENGINE] The id-generator init NPE on the first typed save of a new-FTS-index class on an existing base"
labels: [2.4.0-train, P1, engine, known-issue]
status: OPEN (filed 2026-12-28) — the deterministic repro exists; the workaround = none; the interop classes stay unseeded on senior-java until fixed
---

## The symptom

The FIRST typed save of a class carrying a **new** `@XdStorageFullTextSearchField`
index (a fresh FTS index name not yet built on this base) fails loudly:

```
XdStorageException: Критический сбой генерации первичного ключа для класса
io.github.xdstorage.btree.XdStorageBTreeNode
  at XdStorageDefaultIdGenerator.generate
  at XdStorageAbstractResource.insertReference → XdStorage.save
  at XdStorageBTree.createRoot → doInsert → insert
  at XdStorageSearchIndexResource.insert → XdStorageSearchManager.insert
Caused by: NullPointerException
  at ConcurrentHashMap.putVal / putIfAbsent
  at XdStorageResourceCache.fillCache (fillCache:384)
  at XdStorageResource.prepare (prepare:515)
  at XdStorageAbstractResourcesManager.internalLockResource
  at XdStorageLongIdGenerator.initIdentifiers lambda (FutureTask worker)
```

The chain: the id-generator's **parallel Hi-Lo initialization**
(`initIdentifiers` → the `FutureTask` workers) locks the structure resource for
the B-tree internal class, `prepare` fills the resource cache, and `fillCache`
puts a **null** into the `ConcurrentHashMap` — the NPE kills the worker, the
save dies with the «critical id generation failure».

## The evidence (2026-12-28, the base senior-java)

- The repro = a typed save of `io.github.xdstorage.model.AgentInterOpLogEntry`
  (the FTS field `nodes`, index `agent_work_memory` — the NEW index name) via a
  plain `XdStorageProvider.newOrGetFileStorage` open, the base quiet (the
  sidecar stopped, the process-death polled).
- **Deterministic: 3 of 3 runs** fail with the identical stack.
- The throwaway EMPTY base = the same save **succeeds** (the MCP interop
  verification earlier the same day) — the trigger = the EXISTING big base
  (the senior-java estate: the FTS built, the B-trees populated).
- A non-FTS-class typed save on the same base succeeds (the task-manager
  `taskmgr.model.Task`, the same day).

## The related anomaly (the same neighborhood — the allocator/structure init)

The task-manager's FIRST `add` after a sidecar stop refused with
**first-committer-wins on `XdStorageBTreeNode` id 101**
(«concurrent modification one object»), the retry in a fresh process succeeded.
Single process, sequential ops — the "concurrent" label = suspicious; recorded
as the same structure-resource/allocator-init neighborhood, not yet bisected.

## The impact

- The interop surface (AgentInterOpLogEntry / AgentInterOpMemoryEntry) cannot be
  seeded on existing bases → the MCP interop tools stay blocked behind the trust
  gate on those bases (the generic /write refuses the undeclared; the MCP relay
  forwards into the same gate).
- Any application adding a NEW FTS-indexed entity to an EXISTING base hits the
  same wall on its first save.

## The fix direction (the hypotheses, not yet bisected)

1. `initIdentifiers`' parallel workers vs `fillCache`: the null put = the
   resource prepared without its structure record (the ordering hole). Audit
   the init → prepare → fill sequence; guard + retry.
2. The FTS index creation builds a NEW B-tree root **during** the id-generator
   init of the SAME `XdStorageBTreeNode` structure class — the re-entrant
   lock/prepare loop. Possibly defer the FTS index build to the post-commit.
3. Cheap honest guard: `fillCache` skips the null resource + logs loudly
   (the symptom stop, not the cure — pair with 1/2).

## The repro sketch

The typed-save seeder shape (the tools jar on the classpath):

```java
IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
        "repro", args[0], 128, FilesFormat.YAML);
IXdStorageTransaction tx = s.beginTransaction(60_000L);
AgentInterOpLogEntry e = new AgentInterOpLogEntry();
e.setSlug("repro"); e.setAuthor("repro"); e.setMessage("npe hunt");
e.setCreated(java.time.LocalDateTime.now());
s.save(e, tx);            // ← NPE here on an existing base with the built FTS
s.commitTransaction(tx);
```

## The honest boundaries

- Reproduced on the 2.3.0 line (the fresh .m2 install of 2026-12-28); the older
  versions not bisected.
- The dev-loop workaround today: seed the new-FTS classes on a FRESH base, or
  via the application's own write sequences before the base grows.
