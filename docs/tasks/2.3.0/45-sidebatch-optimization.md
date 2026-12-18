---
title: "[2.3.0][SIDEBATCH] The sidecar write optimizations — the batch /write endpoint (the array payload → ONE tx → the deferred-index batch save, the 21.5k records/s in-process path) + the MODEL.yaml request cache"
labels: [2.3.0-train, sidecar, agents, performance, optimization, p2]
status: done (2026-12-18, QWEN's feature/sidebatch-45 (5 commits) merged to main by zcode's review (888ab1b6): the batch /write endpoint (the records array = ONE tx through the A-6 deferred-index batch save, the all-or-nothing contract — the in-batch duplicate vetoes ALL), the MODEL.yaml mtime cache, the driver batch mode; the honest walls: 904/2783/4541 rec/s @ batch 50/200/500 (the ~43ms per-request fixed cost; ~8.3k single-stream asymptote — the ≥10k target = the concurrency/group-commit follow-up); the pins 5/0, the tools 68/0/0. Filed 2026-12-15

## Summary

Two optimizations from the SIDEWALL measurement, both pre-designed:

1. **THE BATCH /WRITE ENDPOINT** (the main): the payload accepts the records
   ARRAY — `{"op":"save","class":"MemoryEntry","records":[{...},{...}]}` — the
   WHOLE array = ONE engine transaction through
   `save(Collection, tx, deferIndexes=true)` (the A-6 deferred-index batch
   save — measured 21.5k records/s in-process, BENCHMARKS § the 10⁵/2·10⁵
   walls). The single-record shape = unchanged (the compat). The gated audit =
   one line per batch naming the count. THE UNIQUE-VETO semantics = the
   engine's (the whole batch refuses on the in-batch duplicate — the recorded
   deferred-mode granularity).
2. **THE MODEL.YAML REQUEST CACHE** (the free win): trustedClass → describe()
   re-reads + re-parses MODEL.yaml TWICE per write (verified in the code, the
   no-cache). Cache the parsed model keyed by the file mtime (or per the
   sidecar lifetime — the model = static while the sidecar owns the folder).

The profiling input: [44 SIDEPROF](44-sideprof-write-path.md) (what the 47 ms
is made of — the batch removes most of it per RECORD; the cache removes the
model share entirely).

## Acceptance

- [x] The batch endpoint: the array payload saves N records in ONE tx; the
      wall measured — the target ≥10k records/s through the sidecar (the
      same-instrument: XdSidecarWriteDriver's batch mode); the in-batch
      duplicate = the whole-batch honest refusal (pinned).
      LANDED (feature/sidebatch-45: 4d83d688 pins red → 50c0eede the cache →
      48d87190 the endpoint → b94ae4dd the driver). THE WALL MEASURED, the
      target NOT reached single-stream — the honest numbers (the driver's
      batch mode, 1 client, the small shape, 12 s windows): **904 rec/s at
      batch=50, 2783 at 200, 4541 at 500**; the linear fit = the ~43 ms
      per-request fixed cost (HTTP + tx + the commit fsync — the 54-FASTDURABLE
      default; the breakdown unprofiled, labeled) + ~0.12 ms/record → the
      ~8.3k rec/s single-stream asymptote. The ≥10k target came from the
      in-process A-6 (21.5k — WITHOUT the HTTP/reflection/fsync layers); the
      decision (accept the wall — 216× the single-record baseline — / the
      concurrency arm / the durability trade) = the review's. The batch size
      = the knob (the driver's args[6]).
- [x] The single-record shape unchanged (the compat pin: the old payloads
      behave identically) — pin 4 green BEFORE and AFTER (the control);
      the guard extracted to requireIdentity (the messages byte-equal).
- [x] The model cache: the re-reads per request = 0 (the mtime-keyed cache —
      XdAgentStore.DESCRIBE_CACHE), pinned (pin 5: the same instance + the
      mtime invalidation); the model file edit = picked up (the mtime variant).
- [x] AGENT-ACCESS-GUIDE: the batch shape documented (§ The gated writes —
      the records array, the all-or-nothing contract, the answer shape) + the
      new walls (the sweep + the asymptote + the knob) + the cache note.

Estimate: 1-2 sess (the endpoint + the cache + the pins).

## References

- [43 SIDEWALL](43-sidecar-write-throughput.md) — the measurement + the verdict;
- [12 A-6](12-app-developer-asks.md) — the deferred-index batch save (the engine side);
- [44 SIDEPROF](44-sideprof-write-path.md) — the profile input.
