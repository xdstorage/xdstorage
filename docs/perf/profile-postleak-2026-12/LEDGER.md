# The post-leak profiling ledger — 2.2.0 (task 68 RELEDGER, 2026-12-05)

The matrix: 14 runs on the leak-free tree (`feature/2.2.0-postleak` @ `d9825ce`, the
same harness as the endoftrain — ONE scenario per JVM, the JFR `settings=profile`
window attached via jcmd AFTER the setup — the READY protocol), N=5k and N=50k, the
12-second windows (the concurrent 15s). **The instrument note: the JFR-attach sampler
was VALIDATED this time by the pure-burn control (795 samples / 10 s on a spin loop —
the skill's rule; the endoftrain ran unvalidated). The shares here = the same
instrument as the endoftrain's → the percentage comparisons are meaningful; the
thin-leaf rows (point_warm, search_equals) still carry the low-sample caveat, stated
per row.**

The manifest: OpenJDK 21.0.7, 24 logical CPUs, loadavg 2.1 (the post-run tail; the
runs executed serially, the foreground discipline), `-Xmx2g`, WARN-console logging,
the driver = `XdStorageProfilingDriver <scenario> <N> <window>`.

The three landed causes any shift must attribute to:
- **67 IOTLLEAK** — the leak removed (the GC-thrash era ended; the scan_cold ceiling
  233→419 rounds);
- **63r2 UTF8COLD** — the ASCII fast-path decode in all 13 read chains (+7.4%/+5%
  scan_cold wall);
- **64 WRITEATTR** — the emitter indent cache (+58% on the scan-bound writes).

## The before/after share table (the bucket-level, exclusive-leaf tops)

| shape / N | the endoftrain (leak-era) read | the fresh read | the attribution |
|---|---|---|---|
| **scan_cold 5k** | `UTF_8$Decoder.decodeArrayLoop` 28.5% (the digest) / «45%» (the ledger text); the cloner pack 16.5%+6.3%; the CHM ~7% | `String.decodeUTF8_UTF16` **23.8%** (the decode, still #1); the CHM family ~20%; `XdStorageTextDecode.decodeFileText` (the scan) 5.9%; the tokenizer 4.0% | **the decode share halved** — attributed to BOTH: 67 (the thrash gone → the denominator is the real work) AND 63r2 (the ASCII files — the indexes/journals/structure — take the bulk-copy path; the visible scan cost 5.9% = the fast-path's own price). The 45–58% ledger text = the leak-era inflation — superseded. |
| **scan_cold 50k** | the decode 21–58% era | the decode **21.2%**, the CHM transfer 10.6%, the cloner pack 8.7%, the scan 3.9% | the same attribution; the 50k shape mirrors the 5k ✓ |
| **write_heavy 5k** (ops **11637/s**) | «the syscalls ~34%» (the pre-24 ledger era); the endoftrain java view: the serialization + the CHM | `LockSupport.unpark` 8.2%, the CHM Traverser 7.8%, the BufferedWriter 7.8%, the StringBuffer 6.0%, `UTF_8$Encoder.encodeArrayLoopSlow` 5.2% | the 64's indent cache removed the emitter loop (the indent leaves GONE from the top); the NEW visible cluster = **the lock-traffic face (the unpark/AQS wakeups ~8–12%)** — pre-existing, now unmasked by the faster path; attributed to 64 (the reveal) — the cause = the lock discipline itself |
| **write_heavy 50k** (ops **10221/s**) | the same family | the BufferedWriter 12.0%, `AQS.signalNext` **11.6%**, the Traverser 10.4%, writeObjectData 7.2%, `encodeArrayLoopSlow` 6.4%, getFreeResourceId 4.4% | the same; **AQS 11.6% = the fresh confirmation of the 13-item-3 striping candidate** |
| **batch_commit 5k** (ops **29492/s**) | not separately attributed (the endoftrain = the same family) | the Traverser **16.1%**, the StringBuffer 9.3%, the BufferedWriter 8.8%, `Unsafe.getAndBitwiseAndInt` (the CAS) 6.5%, the indexOf 5.2%, the encodeUTF8 4.6% | the serialization + the CHM scan families; the CAS share = the commit-path atomics — structural |
| **batch_commit 50k** (ops **25958/s**) | — | the StringBuffer 13.7%, the BufferedWriter 9.4%, the Traverser 8.7%, the CAS 7.2%, **getFreeResourceId 6.7%** | + the free-id scan (the W-4d/FP-9 note; the endoftrain's 17% save_delete share → ~5–7% now — the 64/63r2 dilution) |
| **point_warm 5k** (ops **3.39M/s**) | «the LOW spread; no dominant leaf» | 3 samples ×33% — **unmeasurable at the 12s window (too fast to sample)** | the structural floor; the honest row: the low-sample caveat, no share claims |
| **point_warm 50k** (ops **3.02M/s**) | the same | the BufferedWriter 30% (20 samples — the flush tail), the inflate 20% | the same caveat; the spread/structural verdict stands |
| **save_delete 5k** (ops **11956/s**) | the index-cache free-id scan 17% | the Traverser 14.4%, the StringBuffer 6.0%, **getFreeResourceId 5.4%**, the encodeUTF8 4.8% | the free-id scan share fell 17→5.4% — attributed to 64+63r2 (the denominator grew: the serialization got cheaper) |
| **save_delete 50k** (ops **10750/s**) | — | the Traverser 10.2%, `lockResource` **9.1%**, the inflate 8.5%, the encodeUTF8 6.3%, getFreeResourceId 5.1% | + the resource-lock path visible (the lock-traffic family again) |
| **search_equals 5k** (ops **522K/s**) | «the spread; the btree walk thin» | `BTreeNode.find` **100% (3 samples)** | **unmeasurable at the 12s window** — the honest row; the equals shape = at/near the floor |
| **search_equals 50k** (ops **196K/s**) | — | the BufferedWriter 30.8% (4), the find 23.1% (3) | the same caveat |
| **concurrent_writers 5k** (ops **30370/s**) | «the java leaves = the serialization (the inflate/encodeUTF8)» | **the inflate 11.4%, `XdStorageYamlEmitter.indent` 8.0%**, the encodeUTF8 7.1%, writeObjectData 6.6% | the serialization family ✓ AND **the NEW leaf: `indent()` 8% = the 64's indent cache rendered COLD per emitter — the IOTLLEAK fresh-codec-per-call rebuilds the emitter (and its cache) per write. THE INTERACTION FINDING: 67×64 — the cache's effect diluted on the fresh-per-call path. reducible-candidate (see below).** |
| **concurrent_writers 50k** (ops **26845/s**) | — | the BufferedWriter 13.6%, the inflate 10.6%, the encodeUTF8 5.2% | the same family; the indent leaf sub-5% at 50k (the amortization) |

## The walls (the fresh, for the record)

scan_cold 5k = 8.6 rounds/s (45s-window cross-check: 9.3/s) · write_heavy 11637/
10221 ops/s · batch_commit 29492/25958 ops/s · point_warm 3.39M/3.02M ops/s ·
save_delete 11956/10750 ops/s · search_equals 522K/196K ops/s · concurrent_writers
30370/26845 ops/s.

## The next-dominant list (the 2.3.0 pool feed — per shape, labeled)

- **The UTF-8 decode of the non-ASCII payloads — scan_cold #1, 21–24%** —
  `intrinsic-floor` for the text format AS WRITTEN (the BinFeasEntity fixture's own
  comment carries an em-dash → its files take the UTF-8 path; a pure-ASCII workload
  would show the fast-path's ceiling). The elimination = FP-9 (the binary format);
  **the FP-9 baseline share = the honest ~24%, NOT the leak-era 45–58%.** The
  reducible residue inside the floor: the fixture/workload charset audit is free.
- **The lock-traffic cluster (the unpark/AQS.signalNext ~8–12% on the write shapes;
  the lockResource 9.1% on save_delete-50k)** — `reducible-candidate` = the
  13-item-3 striping/lock-discipline item, NOW with the fresh numbers.
- **`XdStorageYamlEmitter.indent` 8% (the concurrent 5k)** —
  `reducible-candidate`: the indent strings are immutable per level — a SHARED
  static cache (thread-safe by construction) would survive the fresh-per-call
  emitters; the 67×64 interaction fix is small and bounded. NOT done in 68 (the
  no-code round).
- **The CHM family (the get/Traverser/transfer/computeIfAbsent ~10–20% across the
  shapes)** — `structural`: the class-level metadata caches + the record maps; the
  Traverser share = the cache iteration = the scan itself. No candidate without a
  design round.
- **`getFreeResourceId` ~5–7% (the batch/save shapes)** — `structural` (the free-id
  scan) — the W-4d/FP-9 note stands, diluted from the leak-era 17%.
- **The serialization cluster (the StringBuffer/BufferedWriter/inflate/encodeUTF8
  ~15–25% on the write shapes)** — `intrinsic-floor` of the text format; the FP-9
  owner.
- **point_warm / search_equals** — the honest `unmeasurable-at-12s` rows (the
  operations are faster than the sampler's resolution); the walls recorded (3.39M
  ops/s warm reads; 522K search/s) — no share claims.

## The attribution summary (the one-known-cause discipline)

- The decode 45→24% = **67 (the thrash removal) + 63r2 (the ASCII subset)** — the
  two causes inseparable in this matrix (the one-tree measurement); the round-1 63r2
  A/B isolated the fast-path's wall share (+7.4%/+5%).
- The indent leaves GONE from the write tops = **64** (the emitter loop eliminated;
  the residual indent() = the cold-cache rebuild, see the interaction finding).
- The scan_cold ceiling 233→419 rounds = **67** (the leak_probe's own number).
- «unattributed — investigate»: none — every material shift landed on a named
  cause or a labeled family.

## The caveats (honest)

- The point_warm/search_equals tables = the 3–20-sample rows: NO share claims, the
  walls only.
- The 12s windows = the short-side (the endoftrain's convention kept for the
  comparability); the thin-leaf resolution is the price.
- The fixture's non-ASCII comment = the data files stay UTF-8 — the fast-path's
  ceiling on THIS workload = the index/journal/structure subset; a pure-ASCII
  workload measurement = a future round's question.
- The JFR-attach = validated (the burn control) but the sampling = the leaf-level;
  the inlining caveat stands (the small methods merge into the callers).
