---
title: "[2.4.0][PERF] The agent-swarm load test through the real server"
labels: [2.4.0-train, performance, reliability]
status: open (2026-12-22)
---

N MCP + HTTP clients write and read the shared memory through the real
sidecar. The checks = the LOADSUITE discipline: nothing lost, no mixed
states (after F1/F4), the conflict arrives as the understandable
«re-read and retry» error. The instrument: scripts/sidecar-load.py +
the MCP clients (the new phase).

- [ ] the swarm phase in the load client (the MCP transport);
- [ ] the run on the reference box, the numbers → BENCHMARKS-HISTORY;
- [ ] 0 lost, 0 phantom, the conflicts honest.
