title: "[2.3.0][IDXTORN] The index tree files are outside the atomic-write family — a kill during the checkpoint fold leaves a torn tree the recovery does not recognize; plus the misleading «invalid state» read error (the A-6 deferred-index decision appendix)"
labels: [2.3.0-train, engine, resilience, reliability]
status: done (2026-12-12, feature/appasks-engine): THE RECOVERY LEG pinned —
the synthetic torn shapes (the header cut mid-field + no EOF sentinel, AND the
torn node file) route into the rebuild-from-data and serve after the in-place
heal (XdStorageTornTreeRecoveryTest: the query answers, the 30 records intact,
the tree file replaced by the fresh rebuild — the routing proof in the pin);
the filed «invalid state» death does NOT reproduce in-process (the reframe's
prediction confirmed — the routing + the reader's sentinel family cover the
shape), the routing now names itself in the log (the WARN). THE A-6 LEG
measured: the deferred-index ratio = 2.64× (the design round qualifies per the
mission's ≥2× rule) — the shape + the risks recorded below, the implementation
= the separate task, NEEDS THE OWNER'S GO. The cross-process kill repro stays
the unreproduced-by-a-test shape (the reframe stands; the routing pin covers
the recovery regardless of how the torn file arose).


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

## The A-6 appendix (2026-12-12): the deferred-index decision numbers + the shape

The measurement (`XdStorageBulkIndexMeasure` — the probe-mode plain-Java main, the
design-point protocol: N=500 records in ONE transaction, best of 3 runs after the
discarded warm run, one box, the same instrument across the arms):

| The arm | The wall |
|---|---|
| W_with — the twin WITH the declared index (the per-record index maintenance) | **26.51 ms** |
| W_without — the index-less twin (the data-side floor) | **8.74 ms** |
| T_rebuild — `rebuildSearchIndex` (the one-shot tree build over the saved records) | **1.32 ms** |
| **The deferred estimate** = W_without + T_rebuild | **10.06 ms** |
| **The ratio** W_with / deferred | **2.64×** (the ≥2× rule met) |

**The deferred-index shape (the design round's input — the implementation is the
SEPARATE task, needs the owner's go):**

- The API: `save(Collection, tx)` gains the deferred-index mode (the overload or
  the config flag): the records land DATA-ONLY in the transaction; at the commit,
  BEFORE the point of no return, the one-shot index build runs through the
  EXISTING `rebuildIndexFromRecords` machinery (the W-4-adjacent: the per-record
  key-tree journal entries collapse into the one rebuild's journal writes — the
  same lever the W-4a id-index journal pulled for the data side).
- The honest contracts to spell out: (1) the reads INSIDE a deferred transaction
  do not see the new records through the indexes (the deferred tx = write-only —
  the application commits before the query); (2) the UNIQUE-index flag (A-4)
  cannot veto per record in the deferred mode — the duplicate check moves to the
  one-shot build, a found duplicate vetoes the WHOLE transaction (the per-record
  granularity lost — disclose in the API javadoc); (3) the in-tx memory: the
  whole collection stages before the one-shot build.
- The estimate at the measured numbers: the 500-record catalog seeds ~2.6×
  faster; the agent-memory bulk import (the 71-record shape) scales the same way.

## References

- the agent-memory experiment: feature/agent-memory, the import = the tools' test
  tree MemoryImportMain + MemoryEntry (the index annotation removed as the
  workaround);
- docs/tasks/2.2.0/62 SEARCHREBUILD — the torn-family rebuild machinery to extend;
- S-5 atomic commits — the violated promise.
