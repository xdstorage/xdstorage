---
title: "[2.3.0][BULKINDEX] The bulk-tx save with a search index leaves the index tree file TORN — the header truncated mid-field, no EOF sentinel, unreadable at the next open"
labels: [2.3.0-train, engine, bug, P1]
status: open (filed 2026-12-12 from the agent-memory experiment: the ONE-TRANSACTION bulk
save of 71 records with a declared search index produced an UNREADABLE index tree —
the experiment's first engine find)

## Summary

One transaction: 71 saves of an entity with a declared search index
(@XdStorageObjectSearchIndex), then commit, then a clean shutdown (the checkpoint
ran). The index tree file at the next open:

```
indexes/XdStorageBTree/XdStorageBTree-MemoryEntry-by_slug.yaml   ← 43 lines,
  …fields: firstLeaf → reference objectId '2', t=64, root → '2', multiple=false,
  id: type XdStorageBTreeId, value:      ← TRUNCATED HERE MID-FIELD
```

— the header is cut mid-field, no EOF sentinel, and the next open's indexed query
dies: `XdStorageException: invalid state of database: error by reading resource
indexes/XdStorageBTree/…-by_slug.yaml` (the readAsObjects parse failure — NOT routed
into the torn-family rebuild: the recovery's family check sees neither the clean load
nor the TRUNCATED/EOF-sentinel case it knows).

The node records themselves WERE folded (indexes/XdStorageBTreeNode/-1.yaml, -2.yaml
exist) — only the TREE HEADER is torn. The same entity with 2 records in one
transaction folds cleanly (the single-node tree) — the defect shows at the
multi-node volume (t=64: 71 records = 2+ nodes).

## Why it matters

The bulk import = the agent-memory niche's front door (the agent writes its whole
history in one transaction). A torn index tree after a CLEAN commit+shutdown breaks
the atomicity promise (S-5: «a crash mid-commit is all-or-nothing» — here no crash
happened at all).

## The suspicion (for the fix round)

The checkpoint's tree fold writes the header and the nodes; at the multi-node volume
the header write races/cuts against the node writes or the buffer flushes
(the same-second cleanup — the tools-module's stale-compile lesson — the fold may also
be asynchronous to the commit return).

## Acceptance

- [ ] The red test: the bulk tx (71 records) with a declared index → commit → clean
      shutdown → reopen → the indexed query works (now: the invalid-state exception).
- [ ] The root cause named (the fold order / the flush / the atomic-write miss).
- [ ] The fix + the torn-tree recovery extended to this family (the rebuild machinery
      exists — the family check just doesn't recognise this torn shape).
- [ ] The suite ×2 green.

Estimate: 1–2 sessions (the engine write path).

## References

- the agent-memory experiment: feature/agent-memory, the import = the tools' test
  tree MemoryImportMain + MemoryEntry (the index annotation removed as the
  workaround);
- docs/tasks/2.2.0/62 SEARCHREBUILD — the torn-family rebuild machinery to extend;
- S-5 atomic commits — the violated promise.
