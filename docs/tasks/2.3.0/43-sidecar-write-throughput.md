---
title: "[2.3.0][SIDEWALL] The sidecar write-throughput walls measured — the /write single-record shape, the concurrency behavior under the agent bursts, the verdict vs the in-process walls; the batch endpoint if the numbers demand"
labels: [2.3.0-train, agents, sidecar, performance, p1]
status: done (2026-12-15, the branch bench/sidewall-43): ALL WALLS measured — sequential 20–22 ops/s per client (p50 44–47 ms = the atomic-commit durability price), LINEAR in the clients (87/174/334 @4/8/16, p99 ≤63 ms), SIZE-INDEPENDENT (fresh = the 10⁵ folder, the identical walls), 0 errors through ~155k requests; update 22/s, delete 20/s, the concurrent same-key updates = the FCW refusals (the designed semantics); the verdict = the agent bursts WITHSTAND with the margin, the mass imports = the batch endpoint ([45](45-sidebatch-optimization.md), filed) + the model cache; the profile = [44](44-sideprof-write-path.md), filed

## Summary

The agents write through the sidecar's `POST /write` (the gated CRUD; the MCP
write-bridge relays it verbatim — [36](36-mcp-write-bridge-selfrecovery.md)).
The write path per REQUEST = **one engine transaction per request**
(`XdAgentAccess.writeChecked`: beginTransaction → save/update/delete →
commitTransaction; no batching, no coalescing — verified in the code
2026-12-15). The sidecar runs the DEFAULT config + daemonWorkerThreads — the
atomic commits ON, the same engine chain the SWEET1E5 walls measured
in-process. What is unknown: the HTTP+JSON+audit overhead per request, the
concurrent-clients behavior (the seat-holder serializes the writers — WHERE
and how the parallel agent bursts queue), and the wall past which «будем
дорабатывать».

The in-process reference (SWEET1E5, 2026-12-15): single-tx saves 10.25k tx/s
@5·10⁴ falling ×2.8 to 3.64–3.74k @10⁵; BATCHED 200/tx flat 21–22k records/s
through 2·10⁵ (0.045 ms/record). The engine has the deferred-index batch save
(2.3.0/12 A-6) — but the sidecar exposes NO batch endpoint: every request =
exactly one record, one transaction.

## Acceptance

- [x] The walls measured (XdSidecarWriteDriver — the java.net.http keep-alive
      client, committed; the medians of ×2): save 20–21/s seq, update 22/s,
      delete 20/s; @100k = the identical (21/s, 172/s @8) — size-independent.
- [x] The concurrency: LINEAR — 87/174/334 ops/s @4/8/16, the latency envelope
      FLAT (p50 44–47 ms across every client count, p99 ≤63 ms), 0 errors —
      the engine parallelizes the transactions genuinely; the same-key
      concurrent updates = the FCW refusals (the designed first-committer-wins,
      the honest answers, no hangs).
- [x] The attribution: the in-process single-tx = 0.1 ms @50k (SWEET1E5) vs the
      sidecar's 44–47 ms = ~×470 — the delta = the ATOMIC-COMMIT durability
      chain (the fragment rewrite + the fsync — the sidecar = the default
      config) + the MODEL.yaml re-reads ×2 per write; the decomposition =
      [44 SIDEPROF](44-sideprof-write-path.md), filed.
- [x] THE VERDICT: the agent bursts WITHSTAND with the margin (the humans-driven
      flows ≪20 ops/s; the parallel agents ≪334) — the walls stated in
      AGENT-ACCESS-GUIDE § the gated writes. The mass imports = the loop-the-
      single-requests shape does NOT fit → the batch endpoint + the model cache
      filed as [45 SIDEBATCH](45-sidebatch-optimization.md) (the optimization);
      the profile = [44 SIDEPROF](44-sideprof-write-path.md).

Estimate: 1 sess (the walls + the verdict); the batch endpoint = the follow-up
if the verdict demands.

## References

- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the write surface in production;
- [24 SWEET1E5](24-sweet-spot-1e5-row.md) — the in-process walls + the instrument;
- [12 A-6](12-app-developer-asks.md) — the deferred-index batch save (the engine side ready);
- AGENT-ACCESS-GUIDE — the surface the verdict lands in.
