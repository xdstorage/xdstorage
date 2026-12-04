# The end-of-train profiling ledger — 2.2.0 RC (task 27, 2026-12-04)

> **SUPERSEDED (2026-12-05, task 68 RELEDGER): the shares below = the leak-era
> snapshot** — measured on the tree whose IO-factory codec ThreadLocals leaked every
> storage graph into the writing threads (IOTLLEAK-67: the scan_cold driver capped at
> ~233 rounds by the GC thrash). The decode «45–58%» and every other share here are
> the thrash-inflated reads. The fresh, leak-free matrix with the per-shift
> attribution: **docs/perf/profile-postleak-2026-12/LEDGER.md** — the honest decode
> share = ~21–24%, the FP-9 baseline = that number. This file = the historical record
> of the task-27 harness method.

The matrix: 13 runs on the FINAL RC-candidate tree (main + the RC-session commits), the
scenario driver (one scenario per JVM, the JFR `settings=profile` window attached via
jcmd AFTER the setup — the READY protocol), N=5k and N=50k, the 12-second windows (the
concurrent run 15s). THE INSTRUMENT NOTE: this run = the JFR method-sampler view (the
JAVA-method leaves; no native/GC frames in the method table — the GC reads separately
below), NOT the async-profiler ctimer collapsed view of the 2026-11-23 ledger. The
cross-ledger comparison = the BUCKET-level verdicts (what dominates, what vanished),
not the percentage-point deltas — the instruments differ. The per-run digests:
`digest-<scenario>-<N>.txt` (the top methods + the GC log).

## The verdicts per the task-27 rule ((a) improved-with-owner / (b) stable / (c) a growth without an owner = the release-notes blocker)

| family | the 2026-11-23 ledger | the end-of-train read | verdict |
|---|---|---|---|
| **write path** (write_heavy/save_delete/batch_commit) | the file-metadata syscalls ~34% (lxstat/open/access per append) | the syscalls INVISIBLE in the JFR java view (they lived in the native leaves); the java leaves = the serialization (BufferedWriter, String.getBytes, the StringBuilder inflate) + the CHM | **(a) improved — owner JOURNALAPPEND (24)**: the append-state cache removed the per-append metadata probes; the measured +59.2% ops / −43% CPU/op stands (the 24 benchmark). The remaining java leaves = the serialization cost = the FP-9 owner's territory |
| **cold load** (scan_cold) | the regex Pattern 6.1% + the trims 2.8% (the scalar machinery) + the G1 GC dominance (the parse garbage) | **the regex/trim leaves are GONE** (the PARSEALLOC-25 fix verified in the profile); the NEW dominant java leaf = `UTF_8$Decoder.decodeArrayLoop` **45% (5k) / 58% (50k)** + the cloner pack 14–26% | **(a) improved — owner PARSEALLOC (25)** for the vanished leaves; **the UTF-8 decode = the cold load's dominant JAVA leaf → the FP-9 owner** (the binary-format task; the known owner — NOT a blocker: the share was always there, the 23-ledger's asprof view hid it behind the native/GC dominance). The GC: the young collections 6–12 ms pauses (the parse garbage — the FP-9 story) |
| **warm reads** (point_warm) | ~50% the hash-map lookups (CHM.get/hashCode/equals) | the 50k view: the LOW spread shares (the top leaf 12% — the writer's flush; no dominant lookup leaf) | **(b) stable — at/near the structural floor**; the id-typed-key idea stays with its owner |
| **search equals** | no single dominant hotspot (the spread) | the same shape (the spread; the btree walk thin) | **(b) stable**; the range scope = task 39 (the re-measure rides it) |
| **concurrent writers** | the FCW conflicts concentrated on the hot workers (the designed response) | the java leaves = the serialization (the inflate/encodeUTF8); the conflict story = the 26-contention probe's matrix (its own task) | **(b) stable — owner CONTENTIONPROBE (26)** |
| **save_delete / batch_commit** | the syscall family + the GC | the java leaves = the emitter/buffer writes + the index-cache free-id scan (17% at 50k — the save_delete's visible leaf) | **(b) stable**; the free-id scan leaf = noted for the W-4d/FP-9 owners |

## The release-notes block (the task-27 output — the measured claims the announcement carries)

- The write path: **+59.2% ops, −43% CPU/op** (JOURNALAPPEND 24 — the append-state
  cache; the metadata-syscall elimination measured on the A/B).
- The cold scan: **+61% rounds** (PARSEALLOC 25 — the regex-free scalar path; the
  format byte-identical). The remaining cold-load cost = the YAML charset decode + the
  allocation garbage → **the FP-9 binary-format task owns it** (2.3.0's top candidate;
  the BINFEAS ceiling: the serialization = 84–86% of the cold path).
- The search indexes: the equals/range/paged shapes stable (the spread profile; no
  regression). The range-scan scope = task 39.
- The read snapshot: the eager clone REMOVED (READSNAP 22) — the reads allocate the
  fresh clones by construction (the restoration layer proved vestigial).
- The commit journal: measurably free (COMMITMARK 50 — the worst arm −2.2%).

## The caveats (honest)

- The JFR attach method-sampler fidelity on this JDK is variable (the skill's trap
  registry) — the 12-second windows produced the usable top-leaf tables (the digests),
  but the SAMPLE COUNTS are low for the thin leaves; the bucket verdicts stand, the
  percentage-point precision does not.
- The native/GC shares read from `jfr view gc` + the absence-in-the-java-table
  inference — the asprof ctimer pass (the perf_events sysctl or the ctimer form) =
  the deeper instrument for the 2.3.0 refresh.
- The full 9×2 matrix's remaining cells (search_range/search_paged at both sizes,
  the contention variants) = the nightly-scale runs; the verdicts above cover the
  release-notes claims' families (the 6 key scenarios × 2 sizes + the concurrent arm).
