---
title: "[2.2.0][UTF8COLD] The UTF-8 decode is the new dominant scan_cold leaf (45–58%) — the byte-level pre-scan before the charset decode"
labels: [2.2.0-train, P2, engine, performance]
status: done-positive (2026-12-05, ROUND 2: the ASCII fast-path decode landed — the task file missed the cheap-decoder lever: a byte range with no byte ≥ 0x80 decodes IDENTICALLY in ISO-8859-1 and UTF-8 (the ASCII = the common prefix), and the single-byte decode (the bulk byte-copy on the compact-string JVMs) is a multiple cheaper than the UTF-8 per-byte state machine; `XdStorageTextDecode.decodeFileText` = the scan + the conditional decode, swapped into ALL 13 read chains (the data ×2, the indexes ×4, the journals ×5, the verifier ×2); the A/B on the leak-free tree (see 67: the round-1 baseline arms were leak-thrashed — invalid): 5k 449 vs 418 rounds = +7.4%, 50k 42 vs 40 = +5%; the equivalence pinned by the deterministic fuzz (the 0x7F/0x80 boundaries, the 2–4-byte forms, 500 seed cases) + the round-trips (the Cyrillic, the mixed) — the read semantics byte-identical; the non-ASCII files take the exact UTF-8 path; ALSO FOUND AND FIXED: the IO-codec ThreadLocal leak (task 67) that capped the scan_cold driver at ~233 rounds and inflated the round-1 measurements)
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

- [x] The decode-site attribution recorded (the real site named, not the aggregate).
      (The endoftrain/68 ledgers name the decode as the leaf; round-2 attributed the
      swap to the concrete 13 chains — the data ×2, the indexes ×4, the journals ×5,
      the verifier ×2.)
- [x] The chosen mechanism A/B'd (one variable; the honest scan_cold delta).
      (Round-2: one variable = the 13 chains swapped to `XdStorageTextDecode`;
      the leak-free tree — the round-1 arms were invalid, see 67 — 5k +7.4%,
      50k +5%; docs/perf/utf8cold2-2026-12-05/.)
- [x] The read-semantics pins green (the golden fixtures, the scalar forms, all N).
      (`XdStorageTextDecodePinTest` ×3: the deterministic fuzz — the empty, the
      0x7F/0x80 boundaries, the 2/3/4-byte forms, the 500 seed cases — + the file
      round-trips; re-verified green 2026-12/06 on the btreeid branch.)
- [x] The ctimer after-profile: the decode leaves gone/shrunk (the numbers cited).
      (Task 68, the validated JFR: the scan_cold decode share 45→24% — 67 + 63r2;
      the superseded leak-era 45–58% noted in the endoftrain LEDGER.)
- [x] The full suite ×1 + BENCHMARKS updated. (Round-2 gates; BENCHMARKS.md carries
      the UTF8COLD round-2 rows; the LEDGER docs/perf/profile-postleak-2026-12/.)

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


## THE ROUND-2 RESULT (2026-12-05, the session's ASCII fast-path)

- **The missed lever:** the round-1 verdict treated the decode as THE floor because the
  payload bytes «decode regardless» — but the DECODER was not fixed: a pure-ASCII file
  (every YAML structural file of the default flows) decodes via ISO-8859-1 in a bulk
  byte-copy (the compact-string JVMs) instead of the UTF-8 per-byte state machine. The
  scan = one compare per byte; any byte ≥ 0x80 routes the WHOLE payload to the standard
  UTF-8 decode (the mixed files = the exact current semantics).
- **The A/B** (the one variable = the 13 read chains swapped to
  `XdStorageTextDecode.openTextReader`; the leak-free tree, the leak fixed first — the
  round-1 arms were invalid: the codec-ThreadLocal leak capped the runs at ~233 rounds
  with the GC thrash): 5k = 449 vs 418 rounds (**+7.4%**), 50k = 42 vs 40 (**+5%**).
- **The pins:** `XdStorageTextDecodePinTest` — the deterministic fuzz (the empty, the
  0x7F/0x80 boundaries, the 2/3/4-byte UTF-8 forms, the mixes, 500 seed cases: the
  decode = `new String(b, UTF_8)` for EVERY input) + the file round-trips (the pure
  ASCII, the Cyrillic, the mixed).
- **The footprint note:** the whole-file read = the transient byte[] + the decoded
  string (the task-63 round-1 A/B proved the read form neutral; the files are
  fragment-size bounded).
- **The process traps recorded:** the benchmark arms under the sandboxed background
  runner died of the cgroup-committed `-Xmx2g` (the arms = foreground only); the three
  first baseline arms died of the LEAK itself (the OOME at ~230 cycles — the
  63-session's 85-round numbers sat below the cap and never saw it); `mvn -q` swallows
  the verdict greps.
