---
title: "[2.4.0][PERF] The agent-swarm load test through the real server"
labels: [2.4.0-train, performance, reliability]
status: DONE (2026-12-26) — the swarm phase LANDED (scripts/sidecar-swarm.py: the mixed transport, the streamable-http MCP client), the reference run on the box (the co-tenancy baseline 14845 ops + the CLEAN reference 902999 ops / 300s / N=16 — x60, the read p50 1.4ms), the numbers in BENCHMARKS-HISTORY + the full report PERF-SWARM-REPORT-2026-12-26.md; the audits: 0 lost, 0 phantom, 0 double claims, the conflicts honest (0 FCW through the serializing seat = the documented behavior); the honest remainders moved to the follow-ups: the rev-audit (the CAS feature), the MCP read-shape adapter, the storm phase, the profiling re-run on the clean box
---

N MCP + HTTP clients write and read the shared memory through the real
sidecar. The checks = the LOADSUITE discipline: nothing lost, no mixed
states (after F1/F4), the conflict arrives as the understandable
«re-read and retry» error. The instrument: scripts/sidecar-load.py +
the MCP clients (the new phase).

- [x] the swarm phase in the load client (the MCP transport) — the streamable-http
      MCP client (the hand-rolled, POST /mcp + the mcp-session-id) + the HTTP phase;
- [x] the run on the reference box, the numbers → BENCHMARKS-HISTORY — the
      co-tenancy baseline + the clean reference (902 999 ops / 300s / N=16;
      the read p50 1.4 ms, the write p50 1.7 ms) + the full report
      PERF-SWARM-REPORT-2026-12-26.md;
- [x] 0 lost, 0 phantom, the conflicts honest — the audits clean on both runs;
      the FCW never fires through the serializing seat (the documented behavior,
      the app-level CAS = the feature request) — the caveats recorded in the
      report's findings.

## THE HONEST REMAINDERS (moved to the follow-ups, not silently dropped)

- the rev-audit in the swarm tool (the app-level lost updates = the current
  limit; the conditional writes = the engine feature request);
- the MCP read-shape adapter (the cell-RMW degenerated to the create-vetos
  through the MCP — the read answer shape differs from the HTTP's);
- the storm phase (the FCW saturation — predictably empty through the serial
  seat; keep for the post-parallel-writer era, see 2.4.0/13 V-B);
- the profiling re-run on the clean box (the co-tenancy JFR = the shape
  evidence; the clean JFR = the absolute numbers).
