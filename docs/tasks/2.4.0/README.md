# 2.4.0 — the task train board

| # | task | status |
|---|---|---|
| 01 | mvcc-f1-multiversion-read-view | ✅ DONE |
| 02 | mvcc-f4-parent-child-snapshot | ✅ DONE |
| 03 | quickstart-one-phrase | ✅ DONE |
| 04 | swarm-load-test | ✅ DONE (the report: ../../PERF-SWARM-REPORT-2026-12-26.md) |
| 05 | write-for-humans | 🔲 open |
| 06 | distribution-mcp-catalogs | 🔲 open |
| 07 | javadoc-completion | ✅ DONE |
| 08 | cce-tombstone-shapes | ✅ done |
| 09 | human-base-reader | 🔲 open |
| 10 | phi-accrual-failure-detection | 📦 BACKSHELF |
| 11 | kb-search-surfaces | ✅ DONE (W1 closed) |
| 12 | perf-serialization | ✅ DONE (O-1/O-2 reverted honestly, O-3 + the quoted scalars landed) |
| 13 | throughput-design-round | 🔄 IN PROGRESS (V-A1 landed, V-B design recorded, V-C deferred) |
| 14 | docs-hub | 🔄 IN PROGRESS (this index = the part of it) |
| 15 | f4-prune-race | ✅ FIXED (the wrapper-scoped prune, the detectors re-enabled) |
| 16 | id-generator-init-npe-new-fts-class | ✅ RESOLVED (the engine root fixed 0c0d64ca; the facets closed by the full rebuild + the tombstone-count fix + the mirror resync, 76b7d5c0) |
| 17 | production-readiness | 🔄 IN PROGRESS (A ✅ the reliability slice: the auto-restart, the launcher, OPERATIONS.md; B ✅ the observability: /metrics, the ops logs, the alerts, OBSERVABILITY.md; C1 ✅ the backup layers, C2 ✅ the restore drill RTO=3s; C3 🔄 the crash-soak = blocked on 18; D 🔲 the contracts; E 🔲 the distribution) |
| 18 | search-index-journal-flip | 🔴 OPEN (the W-4b completion: the index-tx FCW conflicts block the flip; the vanished-write class = the stake; the pin = ready and gated; the owner: «займемся сразу как только получится») |

The lines = the one-phrase navigation; the files = the source of truth
(the statuses in the frontmatter). Back to [the documentation map](../../docs/README.md).
