---
title: "[2.3.0][SIDEPROF] Profile the sidecar write path — decompose the measured 47 ms/request: the atomic-commit chain (the fragment rewrite + the fsync) vs the per-request MODEL.yaml re-reads vs the audit IO; the JFR on the live handler"
labels: [2.3.0-train, sidecar, performance, profiling, p1]
status: open (filed 2026-12-15 from the SIDEWALL 43 results — the wall measured before the profile: 20-21 ops/s sequential (p50 47ms), linear to 334 ops/s @16 clients, 0 errors; the 47 ms = 470x the in-process single-tx cost (0.1 ms @50k, SWEET1E5) — the decomposition UNKNOWN)

## Summary

The SIDEWALL round measured the sidecar write wall but did NOT decompose it.
The 47 ms/request candidates, by the static reading:
1. the ATOMIC-COMMIT chain — the fragment file rewrite + the fsync per commit
   (the engine's durable tier ≈ 17 ms/op — the JMH reference; the sidecar = the
   default config = atomic ON);
2. the per-request MODEL.yaml re-reads — trustedClass → describe() →
   readAllBytes + the YAML parse, TWICE per write (the class resolution + the
   id field); no cache (verified in the code);
3. the audit line (the stderr, the sync flush per write);
4. the HTTP/JSON layer (the localhost round-trip ≈ 1 ms — the minor).

The concurrency scaling was LINEAR (21 ops/s per client, the latency flat to
p99 63 ms @16) — so whatever dominates, it PARALLELIZES; the profile question
= what and whether the dominant part is removable at all (the durability = the
design; the model reads = removable; the audit = cheap-or-not).

## Acceptance

- [ ] The JFR profile of the write handler under the 4-client load (the wall
      window): the hot methods named with the percentages.
- [ ] The decomposition table: the atomic chain / the model reads / the audit /
      the HTTP — the ms per request each (the honest attribution).
- [ ] The verdict per component: the design-price (keep) vs the removable
      (the input to [45 SIDEBATCH](45-sidebatch-optimization.md)).

Estimate: 1 sess (the JFR + the attribution table).

## References

- [43 SIDEWALL](43-sidecar-write-throughput.md) — the walls this profile explains;
- [45 SIDEBATCH](45-sidebatch-optimization.md) — the optimization consumer;
- BENCHMARKS § the 10⁵/2·10⁵ walls — the in-process baselines.
