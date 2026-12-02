---
title: "[2.2.0][PARSEALLOC] Cold-path allocation reduction: the YAML scalar machinery and the parse garbage"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-02/03, the perf pair: 96d6817; the evidence below)
---

## Summary

The PROFILE ledger (task 14): the cold full load spends **~50% in G1 GC** — the YAML
parse garbage feeds the collector — and **~6–10% in the scalar machinery**:
`regex Pattern.compile/match` (6.1% — the scalar parsing compiles/matches regexes),
`StringLatin1.trim` (2.8%), `UTF_8 decode` (1.4%). The alloc profile confirms: the
cold-load allocations are dominated by the parse strings/buffers.

## The fix sketch

1. Pre-compile the scalar-parsing patterns (static final) or replace with hand-rolled
   character scans (the scalar grammar is small);
2. trim without allocation (`String` slicing where the semantics allow, or the offset+
   length internal representation);
3. feed W-4d: the parse garbage is the allocation-rate evidence the memory train needs.

This task does NOT replace FP-9 (task 33: GO — the binary format eliminates the whole
layer); it is the cheap interim (the text-format improvements ship without the format
migration) AND the fallback if FP-9 slips.

## Acceptance

- [ ] The regex leaves gone from the cold-load profile (the ctimer re-run).
- [ ] The cold full load improves measurably (the GC share drop visible in the ledger
      re-run).
- [ ] The full suite green ×2; no format change (the YAML files stay byte-identical).

Estimate: ~1 day. Evidence: docs/perf/profile-2026-11-23/LEDGER.md § the cold load.

## STATUS (2026-12-03, closed)

**96d6817** on `feature/2.2.0-perf-ledger` (the perf pair). Three changes, the
format byte-identical:
1. the tokenizer's unquote: `replaceAll("''", "'")` → the literal `replace` — the
   stack decomposition showed ALL the Pattern.compile/<init> samples (94+94) sit on
   this ONE line (a Pattern compiled per scalar);
2. the tokenizer's per-line trim chain rebuilt on index bounds (the trimmed window
   over the raw line — no cleanLine copy, no per-fragment trim copies; String.trim's
   own `<= ' '` semantics, the exact previous behavior);
3. the journal trailer machinery hand-rolled (`split("\\s+")` + `matches(...)` — a
   Pattern per batch trailer on the replay path).

**Evidence (R-C, one machine, one session, asprof ctimer, scan_cold N=5k):** rounds
246 → 397 (**+61%**); the regex leaves 284 samples → **0**; StringLatin1.trim 140 →
**0**; charAt 95 → 6. The remaining scan_cold is GC-dominated — the FP-9 (task 33,
GO) target, exactly the ledger's own conclusion for the next layer; this task is the
cheap interim AND the fallback per the original scope.

**Acceptance:** the regex leaves gone from the cold profile ✓ (0 samples); the cold
load improves measurably ✓ (+61% rounds); the full suite green ✓ (×3 with the pair);
no format change ✓ (the golden pins: the tokenizer/scalar/round-trip suites + the
PWRLOSS matrix, 344/0f/0e; the written bytes unchanged — read-side only).
