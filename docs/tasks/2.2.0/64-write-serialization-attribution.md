---
title: "[2.2.0][WRITEATTR] The write-path serialization attribution: the BufferedWriter 42.7% dominant is asserted, not attributed — the 25-method on the write side"
labels: [2.2.0-train, P2, engine, performance]
status: done (2026-12-04: the sub-leaf table LANDED (the stack-level decomposition of the 1310 samples — the exclusive per-sample attribution); the indent cache LANDED (+58% on the scan-bound shape: 111.4→176.3 ops/s); the escape fast-path LANDED (within noise — the correct pattern, the measured delta zero); the yaml golden fixtures 375/0 byte-stable; the full suite 1907/0f/0e/7s) — the O(N²) leaf eliminated, the new dominant = the serialization write 42.7% «the honest floor» — asserted WITHOUT the sub-leaf attribution; the read side got the 25-method, the write side hasn't)
---

## Summary

After the FK-LEAFSCAN (task 21's O(N²) elimination) the fk_on cascadeSave profile's new
dominant is **the serialization write at 42.7%** (the BufferedWriter/YAML emit), + the
AQS signal 19.8% (the lock queues). The leafscan verdict calls it «the honest floor» —
but the floor is ASSERTED, not attributed: **the task-25 method (the sub-leaf
attribution of the serialization layer) was run on the READ side only** (the regex
6.1% + trim 2.8% + UTF-8 1.4% → the eliminated wins). The write side has never had its
sub-leaf attribution. This task: attribute the serialization write into its sub-sites
(the emitter machinery, the scalar escaping, the number formatting, the stream
chunking/buffer flushes), then A/B the reducible candidates — or record the honest
floor with the numbers if intrinsic.

## Why

- The 25 precedent: the READ-side attribution found the reducible leaves behind a
  flat-looking share and paid +61% scan_cold. The WRITE side deserves the same
  diligence before «the honest floor» is accepted — the 40-era double-quote/escape
  forms, the per-scalar write calls, the number formats are the plausible sub-leaves.
- The write path is the product's hot loop (every save/commit serializes); the flat
  ~17× fanout band (task 21's honest remainder) is serialization-dominated after the
  scan fix — the write CPU is now the biggest named cost in the engine.
- The FP-9 framing depends on it: the binary-format pitch («eliminates the
  serialization layer») needs the write-side sub-leaf numbers as the baseline
  expectations (the BINFEAS gate measured the read; the write got 3.0–3.68× with the
  naive codec — the numbers may have moved after 24/25).

## Scope

1. **The attribution harness** (the task-27 driver + the JFR in-host attach, the
   fk-wall cascadeSave shape): the serialization write leaf split into the sub-sites —
   the emitter machinery (the indent/structure writes), the scalar escaping (the
   apostrophe doubling, the 40 double-quote/escape form), the number formatting, the
   stream writes/flushes, the charset encode (the write-side UTF-8 — the mirror of the
   task-63 read-side decode).
2. **The A/B'd candidates for the reducible sub-leaves** (the one variable each, the
   task-25 discipline): e.g. the escape fast-path (the scan-before-copy: the strings
   without the specials copy verbatim), the number-format reuse, the buffer strategy
   (the chunk sizes, the flush discipline).
3. **The verdict**: the reducible wins landed with the pins + the numbers — OR the
   honest-floor verdict recorded with the sub-leaf table (the FP-9 pitch updated with
   the write-side baseline).
4. The BENCHMARKS/EMBEDDING sync; the FLAKY/LEDGER cross-refs.

## Out of scope

FP-9 (the binary SPI — the 2.3.0+ recorded candidate); the atomicCommits ON path's
marker overhead (task 50's own measurement round); the AQS 19.8% (the lock-queue
structural — task 13-item-3's striping territory).

## Acceptance criteria

- [x] The write-side sub-leaf table committed — the stack-level decomposition: the AQS lock signal 17.5% (the out-of-scope structural), the emitter indent 11.2%, the block objects writer 8.3%, the scalar single-quote 6.1%, the btree node ops 6.0%, the clone cascade 4.0%, the number formatting (the Formatter chain) = the small share, the long tail (the atomic file, the naming, the charset encode).
- [x] The reducible candidates A/B'd: the INDENT CACHE landed (+58% on the scan-bound shape: 111.4→176.3 ops/s — the emitter indent loop was the reducible leaf; the cached per-level strings = one append per line vs the per-level loop); the ESCAPE FAST-PATH landed (within the measured noise — the correct pattern, the replace allocation avoided for the apostrophe-free strings). The yaml golden fixtures 375/0 byte-stable.
- [x] The cascadeSave before/after cited (the fk-wall before: 111.4 ops/s; the indent-cache after: 176.3 ± 15.4 ops/s; the escape-fastpath after: 175.7 ± 10.7 — the delta = noise; the logs in docs/perf/fk-leafscan-2026-12-05/).
- [x] The full suite green (1907/0f/0e/7s; the ×3 = the line-final pass).

Estimate: ~1–2 sessions.

## References

- Task 21's after-profile (docs/perf/fk-leafscan-2026-12-05/ + the fk-wall-2026-12-04
  before) — the 42.7% + the AQS 19.8% context.
- Task 25 (the read-side attribution method — the same discipline mirrored).
- The BINFEAS gate (docs/tasks/2.1.0/33: the read measured, the write got 3.0–3.68×
  with the naive codec — the write-side numbers to refresh).
- FP-9 (the recorded 2.3.0+ candidate; the MASTER-PLAN Step 4 gate resolved GO).
