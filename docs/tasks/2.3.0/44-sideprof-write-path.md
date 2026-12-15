---
title: "[2.3.0][SIDEPROF] Profile the sidecar write path — decompose the measured 47 ms/request: the atomic-commit chain (the fragment rewrite + the fsync) vs the per-request MODEL.yaml re-reads vs the audit IO; the JFR on the live handler"
labels: [2.3.0-train, sidecar, performance, profiling, p1]
status: done (2026-12-15, the same evening — ANSWERED BY THE TIMING INSTRUMENTATION, no JFR needed: the in-handler timestamps split the request into the parse=0ms + the write=1–3ms + THE TRANSPORT ~40ms; the transport = the classic delayed-ACK/Nagle stall of the java-client ↔ com.sun-server keep-alive pair; FIXED by -Dsun.net.httpserver.nodelay=true in every launcher; the isolated probes: the engine commit-per-save = 3.04 ms/tx, describe() = 0.16 ms/call, the daemon flag = no effect; THE REAL REMAINDER = the cold first write ~7.6 s = the lazy init (the identifiers/trees/fragments) — the disclosure, not the defect; the sidecar walls after the fix: 524/s sequential, 602–603/s @8–16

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

- [x] The decomposition achieved by the in-handler timing (the parse=0ms, the
      write=1–3ms, the transport ≈40ms) + the three isolated probes (the
      commit-per-save 3.04 ms; describe 0.16 ms; the daemon flag ±0). The JFR
      = unnecessary once the timestamps split the request.
- [x] The decomposition (per the final steady request ≈ 1–3 ms total): the
      handler ≈ 1–3 ms (the engine commit ≈ 3 ms by the isolated probe), the
      model ≈ 0.3 ms, the audit ≈ negligible, THE TRANSPORT = 40 ms — REMOVED
      by the nodelay flag. The atomic chain = inside the engine's 3 ms (the
      honest durable-commit price; the batch amortizes).
- [x] The verdict: the transport artifact = REMOVED (the launchers fixed); the
      model reads = removable ([45](45-sidebatch-optimization.md), the free
      win); the atomic chain = the design-price (keep; the batch amortizes
      per-record). THE NEW DISCLOSURE: the cold first write ≈ 7.6 s (the lazy
      init) — the one-time cost per the process, the warm-up probe = the
      candidate for [46 ECOSTAB](46-ecosystem-stability.md)'s deep-health

Estimate: 1 sess (the JFR + the attribution table).

## References

- [43 SIDEWALL](43-sidecar-write-throughput.md) — the walls this profile explains;
- [45 SIDEBATCH](45-sidebatch-optimization.md) — the optimization consumer;
- BENCHMARKS § the 10⁵/2·10⁵ walls — the in-process baselines.
