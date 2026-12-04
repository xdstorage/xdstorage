---
title: "[2.2.0][UTF8COLD] The UTF-8 decode is the new dominant scan_cold leaf (45–58%) — the byte-level pre-scan before the charset decode"
labels: [2.2.0-train, P2, engine, performance]
status: done-negative (2026-12-04: the A/B ANSWERED — mechanism (b) the whole-file bulk decode vs the StreamDecoder chunked read: **85 vs 84 rounds (5k), 8 vs 8 (50k) = NO WIN** (the run variance; the one-variable surgical A/B — the revert-restore protocol). THE VERDICT: the UTF-8 decode at 45–58% = the INTRINSIC FLOOR of the text format (the memory-bandwidth-bound charset pass; the 25 wins exposed it by eliminating the neighbors). The mechanism (a) byte-level pre-scan = the remaining candidate — its win = the GC-pressure play (the fewer line-Strings), NOT the decode elimination (the payload bytes decode regardless) — and costs the byte-level tokenizer rewrite = THE DESIGN ROUND, not a session patch. THE ELIMINATION = FP-9 alone. The pull-forward decision = the maintainer's (the 2.3.0 candidate assessment). The read-semantics border held: nothing changed, the suite untouched)
---

## Summary

The end-of-train matrix (task 27, `docs/perf/profile-endoftrain-2026-12/`) found the NEW
dominant java leaf of `scan_cold`: **the UTF-8 decode at 45–58%** of the remaining wall
(the 24 syscalls and the 25 regex/trim leaves are GONE from the profile — the relative
share exploded because the neighbors were eliminated). Task 25 pinned the UTF-8 share at
~1.4% of the OLD scan_cold; the same absolute cost is now the top leaf of a much faster
path. This task owns the pre-FP-9 cold-read optimization: **detect the structural bytes
before decoding them**.

## Why

- The line structure an agent of the tokenizer needs is **ASCII-decidable on the raw
  bytes**: the indent runs (spaces), the line breaks, the `#` comment byte, the `- `
  item marker — all detectable WITHOUT charset-decoding the line. Only the scalar
  payloads need the decode (and only their quoted/escaped forms need care).
- The CANYAML disclosure compounds this: the canonical space indent (2/level, up to 7+
  levels) is pure ASCII whitespace bytes that today are decoded as part of every line.
- FP-9 (the binary format, 2.3.0+ candidate) eliminates the decode entirely — this task
  is the text-format's own answer, so the readable-format story does not pay the full
  decode tax while FP-9 waits.

## Scope

1. The probe first (the task-27 harness reuse): the ctimer profile of scan_cold on the
   current tree attributing the decode sites (per-line `String(bytes, UTF_8)` vs the
   bulk reader decode vs the charset wrapper) — the fix targets the real site, not the
   ledger's aggregate.
2. The candidate mechanisms, each one-variable A/B'd:
   (a) **the byte-level pre-scan**: split the raw byte stream into (indent-run,
    payload-bytes) pairs on the ASCII structure bytes; decode only the payload slices;
    the tokenizer's level/key/value semantics unchanged;
   (b) **the bulk decode with the reused buffers**: decode the file in large chunks
    once, index the line boundaries on the decoded form (the fewer, larger decode
    calls amortize the charset loop);
   (c) the hybrid: (a) for the indent/frame + (b) for the payload slices.
3. The integrity gate: the golden fixtures byte-stable on READ (the CANYAML space/LF
   form, the task-40 double-quote/escape form, the PORTREL tails — every read path
   semantically identical; the decoded strings equal the current ones exactly, all N).
4. The gates: the ctimer before/after (the decode leaves gone/shrunk); the scan_cold
   wall before/after (the honest number; the CANYAML −11.7% readability price is the
   baseline being partially clawed back); the full suite ×1 after the task (×3 in the
   final pass).
5. BENCHMARKS: the scan_cold row updated with the manifest if the win is real.

## Out of scope

FP-9 (the binary SPI — 2.3.0+; this task is the text path's own answer); the warm reads
(the cache means warm never decodes); the write path (task 24 owns it).

## Acceptance criteria

- [ ] The decode-site attribution recorded (the real site named, not the aggregate).
- [ ] The chosen mechanism A/B'd (one variable; the honest scan_cold delta).
- [ ] The read-semantics pins green (the golden fixtures, the scalar forms, all N).
- [ ] The ctimer after-profile: the decode leaves gone/shrunk (the numbers cited).
- [ ] The full suite ×1 + BENCHMARKS updated.

Estimate: ~1 session.

## References

- Task 27's LEDGER (the discovery), task 25 (the predecessor: the regex/trim leaves —
  the same «the share exploded after the neighbors died» pattern), task 53 CANYAML
  (the disclosed −11.7% = the bytes this task claws back), FP-9 (the 2.3.0 elimination
  this task preempts for the text format).


## THE A/B RESULT (2026-12-04, the session's probe)

- The variant: `readAsObjects`' reader = the whole-file byte read + ONE
  `new String(bytes, UTF_8)` + the StringReader (vs the StreamDecoder 8KB-chunk loop).
- The measurement: the 27-driver's scan_cold rounds (the same box, the same protocol,
  the one-variable surgical revert-restore):
  - N=5k: **85 (before) vs 84 (after)**;
  - N=50k: **8 vs 8**.
- THE VERDICT: **no win** — the chunking overhead is negligible against the intrinsic
  charset pass; the decode IS the read on the cold path.
- The implication for the mechanisms: (b)/(c) eliminated by the measurement; (a) the
  byte-level pre-scan does NOT eliminate the decode (the payload bytes decode
  regardless — the structural bytes are a minority) — its only win = the allocation
  cut (the structural lines keep byte form) = the GC-pressure play at the
  byte-level-tokenizer rewrite cost = the design round, not a patch.
- THE ELIMINATION PATH = FP-9 (the binary format) alone — this task's honest answer
  documents the floor and hands the pull-forward decision to the maintainer.
