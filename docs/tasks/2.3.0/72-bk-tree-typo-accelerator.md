---
title: "[2.3.0][BKTREE] The typo-scan accelerator — the BK-tree over the catalogue roots replaces the O(roots) brute-force Damerau scan"
labels: [2.3.0-train, engine, fts, performance]
status: done (2026-12-20; the full gates GREEN 2026-12-21: the engine 2319/0/0, the tools 99/0/0 — REVISED from «the gate pending» by the 2026-12-21 revision) — the pin 1/0, the FTS family green
---

## The why

The phase-2 typo scan iterated the ENTIRE roots map per query stem (the O(roots)
Damerau; ~ms at 14k roots — fine today, the linear tax at the 100k-root bases).
The BK-tree (Burkhard–Keller 1973) indexes the keys by their metric and answers
the radius query in the pruned walk.

## The implementation

- **`XdStorageFullTextBkTree`** (the index package): the incremental insert, the
  pruned radius walk (the edge-bucket pruning: |d(node,query) − edge| > radius →
  the subtree skipped), the size, the nodes-visited probe (the perf evidence).
- **The catalogue integration** (the correctness-first lifecycle): the build =
  LAZY at the first typo query (the roots snapshot); the runtime `putIfAbsent`
  inserts INCREMENTALLY (the tree stays exact); the wholesale roots replacement
  (`setRoots` — the load-at-open, the rebuild) resets the tree (the next typo
  query rebuilds). The dead keys (the fold evictions) = the harmless extra
  candidates (the caller verifies each against the live map).
- **The manager**: the typo branch walks `catalogue.typoCandidates(stem, tier)`
  instead of the roots iteration; the candidates still verify against the live
  map (the 67 union contract unchanged).

## The acceptance

- [x] **THE PROPERTY PIN** `XdStorageFullTextBkTreePinTest` 1/0: the BK radius =
      EXACTLY the brute-force over the same keys (the randomized 3000-key corpus,
      the multi-tier queries, every candidate verified in the brute set); the
      incremental post-build insert found; the pruning = the visited < the size;
- [x] the FTS family 52/0/0 (the typo semantics unchanged — the 67 union scan
      runs on the tree candidates now);
- [ ] the full engine gate (running).
