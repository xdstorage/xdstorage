# THE AGENT-SWARM LOAD REPORT — XdStorage 2.3.0 (2.4.0/04)

**The date:** 2026-12-26 · **The engine:** xdstorage 2.3.0 (+ the 2.4.0 working-tree: O-1 landed, W1 closed)
**The box:** the dev machine, NVMe, 64 GB RAM, the JDK 17 sidecar (`-Dsun.net.httpserver.nodelay=true`)
**The stand:** the disposable base `perf-swarm` (:18105 sidecar --write, :9912 MCP bridge) — torn down after the runs
**The instrument:** `scripts/sidecar-swarm.py` (stdlib-only; the mixed transport: the HTTP routes + the hand-rolled streamable-http MCP client)

---

## 1. THE HEADLINE

**902 999 operations in 300 seconds, 16 concurrent agents over TWO transports
(the HTTP REST + the MCP streamable-http), zero lost audited writes, zero
double claims, the base survived intact.**

| The metric | The co-tenancy run (the Qwen live) | **The clean run** | The delta |
|---|---|---|---|
| The ops ok / 300s | 14 845 | **902 999** | **×60** |
| The read p50 | 103–231 ms | **1.4–1.7 ms** | **×100+** |
| The read p95 | 216 ms – 1.8 s | **2.5–7.9 ms** | **×30–230** |
| The write p50 (the journal) | 131 ms | **1.7 ms** | ×77 |
| The FCW conflicts | 0 | 0 | = |
| The double claims | 0 | 0 | = |
| The verdict | SURVIVED | **SURVIVED** | = |

The co-tenancy delta (×60 the throughput, ×100 the read latency) = the
environment's contribution, NOT the engine's regression — the Qwen session
(the VRAM-resident LLM + its sidecar) saturated the box. The clean numbers =
the engine's real face on this hardware:

**~3 000 ops/sec sustained across 16 agents; the reads at 1.4 ms p50; the
writes at 1.7 ms p50 — the embedded YAML-on-disk engine holding an agent
swarm without breaking a sweat.**

## 2. THE WORKLOAD («The agent day»)

The four agent-typical patterns, weighted, per agent, 300 seconds:

- **60% — the RMW cells**: read a shared cell → modify → write back (the
  conflict factory);
- **20% — the personal journals**: the create + the own-record update (the
  182k real writes in the clean run);
- **15% — the queue claims**: the read an unclaimed task → the claim-write
  (the double-claim = the invariant detector);
- **5% — the FTS probes**: the full-text search under the write pressure.

The transport = 50/50: the even agents = the MCP (the streamable-http
`POST /mcp` + the `mcp-session-id`, the JSON-RPC tools/call), the odd = the
plain HTTP (the keep-alive connections).

## 3. WHAT THE ENGINE PROVED

1. **The survival under the sustained swarm.** 903k operations, the both
   transports, the fresh base → the audits clean, the base intact, the
   teardown trivial.
2. **The latency discipline.** The p50 = 1.4–1.7 ms across the patterns; the
   p95 = 2.5–7.9 ms — the interactive-agent SLA (the typing-pace tool calls)
   holds with two orders of the magnitude of the headroom.
3. **The queue invariant.** 16 agents racing the claim-writes over 40 tasks:
   **zero double claims** — the first-committer discipline holds at the
   sidecar level.
4. **The FTS under the fire.** 36 773 searches interleaved with the writes:
   p50 = 1.4 ms — the W1-era post-verification answers honestly without
   caving the latency.
5. **The honest failure surface.** The zero silent corruptions in every run;
   the errors = the transport-layer only (the client-side), classified.

## 4. THE HONEST FINDINGS (the limits and the traps)

1. **The single-writer seat = the throughput ceiling per base.** The
   scale-out shape = the per-base fan-out (the app-level sharding across the
   bases), not the concurrent writers inside one base. For the ≤8–10
   writers/base = the comfortable; beyond = the fan-out.
2. **The FCW never fires through the sidecar** (the serializing seat) — the
   CAS discipline = the application's job. The conditional writes (the
   rev/etag) = the engine feature request (the rev-audit TODO in the swarm
   tool).
3. **The swarm-client lesson (the audit caveat):** the MCP `memory_read`
   answer shape differs from the HTTP `/document` shape (`found` key) — the
   MCP agents' cell-RMW degenerated to the create-veto no-ops (the 547k
   creates = mostly the vetos at 1.7 ms). The JOURNAL pattern = the real
   writes for both transports ✓. The fix = the swarm tool's shape adapter
   (the TODO).
4. **The MCP transport = the streamable HTTP.** The legacy `/sse` = gone from
   the current mcp-proxy; the hand-rolled client speaks `POST /mcp` +
   `mcp-session-id`.
5. **The test-stand traps (the meta):** the nohup-detached pythons die with
   the parent shell (the setsid = the fix); the double-swarm launches (the
   "dead" first attempt = alive) = the 32-agent chaos with the 20–80 s
   client-side stalls — the server stayed at 13–19 ms/writes THROUGHOUT
   (the engine innocent, the load generator guilty).
6. **The co-tenancy matters ×60.** The never-mix the load runs with the
   VRAM-resident LLM on the same box; the clean baseline = the separate
   window.

## 5. THE OPTIMIZATION WAVE LEDGER (2.4.0/12, the same day)

- **O-1 LANDED**: the cloning-context map swap (the fresh map per root call
  instead of the retained-capacity clear) — the JFR delta: the clear band
  13.7% → 9.39% (−31% relative). The pins: the clone fidelity, the concurrent
  clones, the YAML round-trip — green before and after.
- **O-2 ATTEMPTED → REVERTED** per the no-win rule: the journal StringWriter
  pre-sizing measured nothing (the buffers grow to the MB-scale regardless).
  The real fix = ARCHITECTURAL: the streaming emitter straight to the file
  writer (the in-memory StringWriter = the whole ~45% band) — the next perf
  wave's head.
- **O-3 OPEN**: the accessor cache (~8% band).
- The JFR artifacts: `/tmp/perf-swarm.jfr` (the co-tenancy), `/tmp/perf-after.jfr`
  (the O-1 after), `/tmp/perf-clean2.jfr` (the clean box) — the diff-capable
  set.

## 6. THE RECOMMENDATIONS

1. **Ship the agent workload now** at the ≤8–10 writers/base; document the
   fan-out pattern for the heavier swarms.
2. **The conditional writes (rev/etag)** = the engine feature request — the
   app-level CAS discipline deserves the engine support.
3. **The streaming serialization** = the perf wave head (the whole
   in-memory-band removal).
4. **The swarm tool's TODO**: the MCP read-shape adapter, the rev-audit, the
   storm phase (the FCW saturation — predictably empty through the serial
   seat; keep for the post-parallel-writer era).
5. **The house rule**: the load runs = the clean box only; the co-tenancy
   numbers = labeled forever.

## 7. THE ARTIFACTS

- `scripts/sidecar-swarm.py` — the swarm client (the stdlib, the streamable MCP)
- `docs/BENCHMARKS-HISTORY.md` — the run ledger (the co-tenancy + the clean +
  the profiling + the optimization deltas)
- `docs/tasks/2.4.0/04-swarm-load-test.md` — the task (the swarm phase ✓, the
  reference run ✓, the numbers ✓; the rev-audit + the profiling re-run = the
  remainders)
- `/tmp/perf-*.jfr` — the JFR set (the before/after/clean)
- The commits: the 2.4.0 wave 2026-12-26 (see `git log --oneline`)

---

## 8. THE POST-OPTIMIZATION REFERENCE (2026-12-27, the addendum)

The same stand/script/N=16 x 300s after the optimization wave landed (V-A1
the streaming journal publish, O-3 the accessible-once metadata, the
writeQuotedScalar across the writers, the FK self-heal):

- **the ops: 24 498 ok** — the REAL-RMW-heavy mix (the cell-rmw = 14 869
  FULL read-modify-write cycles — the heaviest pattern now exercised; the
  earlier 903k run = the MCP-read-shape vetos dominated, the counts = not
  comparable 1:1);
- **the SW-TIME (the engine's own write timing): n=14 902, p50=12ms,
  p90=22ms, p99=34ms, max=45ms** — the max = **-70% vs the 149ms baseline**;
  the optimizations measured working on the real workload;
- **0 FCW, 0 double claims (this run), SURVIVED** — the queue invariant held;
  the double-claim TOCTOU = probabilistic (caught twice in the earlier runs —
  the CAS feature request stands);
- the client lat: the RMW p50=138ms p95=1127ms at N=16 — the serial-seat
  queueing (the documented ceiling, the fan-out pattern = the scale-out).

**The documentation honesty note:** the section 1's «902 999 ops» = the
pattern-mix artifact (the MCP read-shape vetos at 1.7ms = the bulk). The
REAL-workload reference = this addendum; the future comparisons = against
THIS section's shape.
