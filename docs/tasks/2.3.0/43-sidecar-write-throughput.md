---
title: "[2.3.0][SIDEWALL] The sidecar write-throughput walls measured — the /write single-record shape, the concurrency behavior under the agent bursts, the verdict vs the in-process walls; the batch endpoint if the numbers demand"
labels: [2.3.0-train, agents, sidecar, performance, p1]
status: done ×2 (2026-12-15, the branch bench/sidewall-43): THE FIRST walls (20–21 ops/s sequential, p50 47 ms) = THE INSTRUMENT'S TCP ARTIFACT — the java HttpClient ↔ com.sun server keep-alive pair hit the classic ~40 ms delayed-ACK/Nagle stall (the sidecar's handler = PROVEN 1–3 ms by the in-handler timing; the engine's commit-per-save = 3.04 ms by the isolated probe; the model = 0.16 ms/call). THE FIX = one flag `-Dsun.net.httpserver.nodelay=true` in every launcher: **sequential 524 ops/s (p50 1 ms!), 602/603 ops/s @8/16 (the plateau = the engine's concurrent-commit ceiling), the cold first write ~7.6 s = the lazy init (the disclosure)** — the size-independence and the 0-error budget held at every stage; the verdict upgrades: the sidecar = the engine-speed carrier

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

- [x] The walls measured TWICE: the artifact pair (20–21/s, 44 ms) and the TRUE
      pair after the nodelay fix — 524/s sequential (p50 1 ms), 602/603 @8/16
      (the plateau), the cold first write 7.6 s (the lazy-init disclosure),
      @100k = the size-independent (172/s @8 pre-fix = the same envelope),
      update 22/s → the same class, delete 20/s.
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
- [x] THE VERDICT (the final): the sidecar = THE ENGINE-SPEED CARRIER (524/s
      sequential, ~600/s concurrent — the 47 ms = the transport artifact, fixed
      in every launcher). The walls stated in AGENT-ACCESS-GUIDE. The mass
      imports: the single-stream = ~31k records/minute (524/s) — the batch
      endpoint ([45](45-sidebatch-optimization.md)) = still the cleaner shape
      for the very large loads; the model cache = still the free win. The
      profile question ANSWERED in-place ([44](44-sideprof-write-path.md): the
      timing instrumentation found the transport artifact without the JFR).

Estimate: 1 sess (the walls + the verdict); the batch endpoint = the follow-up
if the verdict demands.

## References

- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the write surface in production;
- [24 SWEET1E5](24-sweet-spot-1e5-row.md) — the in-process walls + the instrument;
- [12 A-6](12-app-developer-asks.md) — the deferred-index batch save (the engine side ready);
- AGENT-ACCESS-GUIDE — the surface the verdict lands in.
