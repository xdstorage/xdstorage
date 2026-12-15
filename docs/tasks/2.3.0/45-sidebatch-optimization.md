---
title: "[2.3.0][SIDEBATCH] The sidecar write optimizations — the batch /write endpoint (the array payload → ONE tx → the deferred-index batch save, the 21.5k records/s in-process path) + the MODEL.yaml request cache"
labels: [2.3.0-train, sidecar, agents, performance, optimization, p2]
status: open (filed 2026-12-15 from the SIDEWALL 43 verdict: the sequential wall 20-21 ops/s = BELOW the import-script needs (the thousands-of-records loads); the concurrency helps (334 ops/s @16) but the batch = the designed cure; the MODEL.yaml re-reads per request = the free win)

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

- [ ] The batch endpoint: the array payload saves N records in ONE tx; the
      wall measured — the target ≥10k records/s through the sidecar (the
      same-instrument: XdSidecarWriteDriver's batch mode); the in-batch
      duplicate = the whole-batch honest refusal (pinned).
- [ ] The single-record shape unchanged (the compat pin: the old payloads
      behave identically).
- [ ] The model cache: the re-reads per request = 0 (the mtime-keyed or the
      lifetime cache), pinned; the model file edit = picked up (the mtime
      variant) or documented (the restart variant).
- [ ] AGENT-ACCESS-GUIDE: the batch shape documented + the new walls.

Estimate: 1-2 sess (the endpoint + the cache + the pins).

## References

- [43 SIDEWALL](43-sidecar-write-throughput.md) — the measurement + the verdict;
- [12 A-6](12-app-developer-asks.md) — the deferred-index batch save (the engine side);
- [44 SIDEPROF](44-sideprof-write-path.md) — the profile input.
