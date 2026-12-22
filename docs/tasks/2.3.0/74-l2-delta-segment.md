---
title: "[2.3.0][DELTA] The delta segment — the FTS catalogue write path scaled to O(delta) per record"
labels: [2.3.0-train, engine, fts, performance, design]
status: done (2026-12-22) — the delta segment landed (the design approved by the owner; the pins 3/0; the benchmark flat ×1.45 vs the linear ×10; fts-rebuild NOT required)
---

## The why

The FTS catalogue = one document, rewritten whole per FTS write. At 75 notes /
1.2M chars → 43MB catalogue, the writes 0.84→2.3s/note linear, 1.5GB heap.
The L0 (batch amortization) and L1 (maxChars) mitigations landed, but the
scaling curve stays O(catalogue).

## The design (from the 74 file)

The catalogue = base + delta; the note write lands in the small delta (KBs,
not the 43MB); the search unions base ∪ delta (the 67 union machinery); the
fold at the size threshold — the engine's own journal/fold pattern applied to
the index. The constraint: the PLAIN documents only (the AutoSave minefield).

## The acceptance

- [ ] the design note → the owner's approval;
- [ ] the implementation + the pins (the write path, the search union, the fold);
- [ ] the benchmark: the write cost flat vs linear;
- [ ] the release note: fts-rebuild after the upgrade.
