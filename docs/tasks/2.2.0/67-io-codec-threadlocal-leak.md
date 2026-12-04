---
title: "[2.2.0][IOTLLEAK] The IO-factory codec ThreadLocals retained every storage graph in the writing threads — the value→services→factory→key cycle made the ThreadLocalMap entries eternal"
labels: [2.2.0-train, P1, engine, memory]
status: done (2026-12-05: found by the UTF8COLD round-2 A/B — the benchmark arms OOM'd a 2g heap at ~230 scan_cold rounds while others survived; the leak_probe driver bisected it: open→shutdown CLEAN (12 B/cycle), open→load→shutdown = 9.17 MB/cycle, commit/rollback irrelevant; the mechanism = the IO factories' instance-ThreadLocal codec cache: the writer strongly references the services locator, the locator references the factory back, the factory owns the ThreadLocal (the map key) — the value→services→factory→key cycle makes every entry ETERNAL, retaining the whole resource/cache graph in every thread that ever wrote through it; the fix = the codecs are fresh per call (they are stateless shells — their metadata caches are the class-level concurrent maps); post-fix residual 13.5 KB/cycle = the GC noise (~680×); pins ×2 RED-BEFORE (the identity pin: the cached writer was returned; the structural pin: the ThreadLocal fields existed) → GREEN; the scan_cold rounds jumped 233→419 at 5k and 8→40 at 50k — THE LEAK WAS THE SCAN_COLD CEILING, inflating the task-27 decode attribution)
---

## Summary

The UTF8COLD round-2 (the ASCII fast-path decode A/B) kept hitting
`OutOfMemoryError: Java heap space` in its own benchmark arms at `-Xmx2g` while the
identical commands sometimes ran clean. The pattern (the death at ~230
reopen→load→shutdown cycles; the ~233-round ceiling in the «green» runs) pointed at a
per-cycle leak. The `leak_probe` scenario (added to the profiling driver) measured it
exactly:

| arm (300/100 cycles) | retained/cycle |
|---|---|
| open → shutdown | **12 bytes — clean** |
| open → load → commit → shutdown | **9,170,793 bytes** |
| open → load → ROLLBACK → shutdown | **9,170,116 bytes** |

The leak = the LOAD phase; the commit semantics irrelevant.

## The mechanism (proven to the field)

- The IO factories (`XdStorageYamlIOFactory`, `XdStorageDefaultIOFactory`) cached their
  per-thread codec in **instance ThreadLocal fields**.
- The cached writer (`XdStorageYamlObjectsWriter`) strongly references the services
  locator (`id generation, nested reference decisions`); the locator's `ioFactory`
  field references the factory back; **the factory owns the ThreadLocal = the
  ThreadLocalMap's key**.
- The value→services→factory→key cycle makes the key strongly reachable THROUGH the
  entry's own value: **the entry can never go stale — every storage's whole
  resource/cache graph stays reachable from every thread that ever wrote through it.**
- The reader cached too, but it references no services — only the writer's slot was the
  big face (the load arm's writer slot was set by the shutdown checkpoint's rewrite).
- The `open→shutdown` arm stayed clean because no codec was ever created.
- The retained set (the histogram at the 2 g ceiling): 2.3 M `XdStorageCacheRecord`,
  1.16 M entities, 18.5 K `XdStorageResourceCache` — **the whole prepared graph of
  every cycle**, ~9 MB each at 5k records.
- The one-shot id-set observer (the registry's designed cleanup) never fires for these
  writers — the cleanup targets the id-observable wrapper registry, not the codec cache.

## The fix

The codecs are **stateless shells**: their reflection/metadata caches live in the
class-level concurrent maps (shared, thread-safe by construction). The per-thread
caching bought nothing and cost the cycle. `newInstanceReader()`/`newInstanceWriter()`
now hand out a **fresh instance per call** in both factories; the ThreadLocal fields
are gone. Two thin allocations per file I/O — noise against the file work.

## The pins

`XdStorageIoCodecRetentionPinTest` (io.github.xdstorage.serialization):

1. **The identity pin**: two consecutive factory calls return DIFFERENT instances —
   pre-fix the cached writer was returned (RED) → post-fix GREEN.
2. **The structural ban**: the factory classes declare no ThreadLocal fields
   (pre-fix RED) → post-fix GREEN. A heap-delta assertion was deliberately rejected —
   the G1's accounting noise makes it a flake by construction; the retention reality is
   the probe's number in this file.

RED-BEFORE: the surgical stash of the two factories → 2/2 RED → restored → 2/2 GREEN.

## The evidence

- The probe numbers above (the driver's `leak_probe` scenario: `leak_probe <n> <w>
  <mode: open|load|loadnocommit> <cycles>`; the `iotl.hold` system property parks the
  JVM for the histogram).
- The scan_cold wall: **233→419 rounds at 5k, 8→40 at 50k** (the leak was the
  scan_cold ceiling; the task-27 decode attribution was measured on the
  thrash-inflated tree — the shares there are relative, the floors stand).
- Post-fix residual: **13.5 KB/cycle at 5k records** (the measurement noise).

## The scope notes

- The write path's own ThreadLocals: none elsewhere (the grep: only the two factories
  held instance ThreadLocals in the engine).
- The reader/writer swap-in still yields the same instances' CONTRACT (fresh per call
  = trivially isolated per thread).
- The real-world exposure: every application cycling many storages on one JVM (the
  agent fan-out topology, the multi-folder operators) — the leak multiplied by each
  storage's graph size.
