---
title: "[2.3.0][SIDEWALL] The sidecar write-throughput walls measured — the /write single-record shape, the concurrency behavior under the agent bursts, the verdict vs the in-process walls; the batch endpoint if the numbers demand"
labels: [2.3.0-train, agents, sidecar, performance, p1]
status: open (filed 2026-12-15 by the maintainer's directive: «Мы должны быть уверены что выдержит большое количество запросов — иначе будем дорабатывать»; the multi-agent write surface = the production path since MCPWRITE 36 — the throughput UNKNOWN)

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

- [ ] The walls: `/write` single-record save/update/delete ops/s over the
      localhost HTTP (keep-alive), the realistic record shapes (the small note
      ≈ the 200-byte fields; the wide task), the fresh folder AND the 10⁵
      folder (the SWEET1E5 context). The same-instrument discipline: the
      driver-style script committed, ×2 runs, the medians.
- [ ] The concurrency behavior: 4/8/16 parallel clients bursting — the wall
      total AND the queue behavior named (what serializes: the engine's write
      lock, the HTTP executor, the audit IO), the per-client fairness (no
      starvation), the error budget under the burst (the refusals = the
      honest answers, not the hangs).
- [ ] The overhead attribution: the sidecar wall vs the in-process single-tx
      wall (the same N) — the HTTP+JSON+audit delta named as a percentage.
- [ ] THE VERDICT: the burst profile the sidecar withstands (the agents'
      typical write bursts = the tens per second; the state the wall in
      AGENT-ACCESS-GUIDE). If the wall < the needed burst profile → the batch
      endpoint design filed as the follow-up (the array payload → ONE tx →
      the engine's save(Collection, deferIndexes) — the 21.5k records/s path
      already measured in-process).

Estimate: 1 sess (the walls + the verdict); the batch endpoint = the follow-up
if the verdict demands.

## References

- [36 MCPWRITE](36-mcp-write-bridge-selfrecovery.md) — the write surface in production;
- [24 SWEET1E5](24-sweet-spot-1e5-row.md) — the in-process walls + the instrument;
- [12 A-6](12-app-developer-asks.md) — the deferred-index batch save (the engine side ready);
- AGENT-ACCESS-GUIDE — the surface the verdict lands in.
