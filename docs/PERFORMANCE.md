# PERFORMANCE — the real numbers

**Last measured: 2026-12-30 (the FTS-off mode added)** · the dev box (NVMe, the JDK 17 sidecar) · N=16 agents · 300 s · the both transports (HTTP + MCP streamable) · the fresh base

---

## THE WRITE PATH — the engine's own timing (n=14 902 writes)

| p50 | p90 | p99 | **max** |
|---:|---:|---:|---:|
| **12 ms** | **22 ms** | **34 ms** | **45 ms** |

## THE SWARM — 16 agents, 300 s, the both transports

| ops ok | throughput | FCW conflicts | double claims | lost writes | phantom reads | verdict |
|---:|---:|---:|---:|---:|---:|---|
| **24 498** | ~82 ops/s | **0** | **0** | **0** | **0** | **SURVIVED** |

## THE CLIENT-SIDE LATENCY (N=16, the both transports)

| the pattern | n | p50 | p95 |
|---|---:|---:|---:|
| read-modify-write (the shared cells) | 14 869 | 138 ms | 1 127 ms |
| the journal create | 4 855 | 81 ms | 604 ms |
| the queue claim-skip | 3 621 | 61 ms | 545 ms |
| the full-text search | 1 057 | 58 ms | 137 ms |

## THE BATCH — one call = N operations

| the form | the throughput | the note |
|---|---:|---|
| the per-record writes | ~82 ops/s | the round-trip per record |
| **the batch (10 creates per call)** | **~160 ops/s** | **×1.95 measured**; the journal p95 −87% |

**The shape:**

```
POST /write
{"op": "save", "class": "io.github.xdstorage.model.DocumentEntry",
 "records": [{"slug": "...", "description": "..."}, ...]}
```

- one engine transaction for the whole array (all-or-nothing);
- `op=save` only in the batch form (the single-record shape = any op);
- the per-record identity guard (the slug-or-title) rides the SAME messages
  as the single path (SIDEBATCH 45).

## THE FTS-OFF MODE — the writes stop paying the embeds (2026-12-30)

**Measured: 2026-12-30** · the same dev box, the LLM unloaded, the fresh base,
the same swarm shape (16 agents · 300 s · the same script) · the sidecar
launched with `--no-fts` (= `ftsEnabled(false)` in the config).

| mode | ops ok / 300 s | RMW p50 | RMW p95 | fts-probe lane | verdict |
|---|---:|---:|---:|---|---|
| the FTS ON (the default) | 28 157 | 129 ms | 858 ms | the live search | SURVIVED |
| **the FTS OFF (`--no-fts`)** | **211 721** | **13.9 ms** | **26.1 ms** | the honest DISABLED refusals | **SURVIVED** |

**The embed was the dominant write cost: the off-mode = ×7.5 the throughput,
the RMW p50 −89%.** The fts-probe lane on the disabled mode = the honest
refusals (fast, never a silent zero); the double-claim observation in that
run = the swarm's non-CAS claim lane timing (the separate topic — the lane is
CAS-protected now, see the collab log), not the FTS-off logic.

**How to use it:** the sidecar `--no-fts` flag, or the embedders'
`XdStorageConfig.builder().ftsEnabled(false)`. The disabled open: the writes
skip the embeds and the term catalogues entirely, the full-text queries and
the status probe refuse honestly (`DISABLED` + the heal recipe), the records
stay fully readable and writable. The re-enable alone answers the misses
honestly — the records written in the dark were never embedded; **re-enable +
`fts-rebuild` heals**. The guide: [BASE-CREATION-GUIDE](BASE-CREATION-GUIDE.md).

## THE CONCURRENT-WRITER LADDER — 16/32/64 simultaneous writers (2027-01-01)

**Measured: 2027-01-01** · the fresh scratch bases, the direct seat
`POST /document` (the full semantic agent-write: docWrite + the paragraphs +
the SHA-256 content hash + the FTS embed), the barrier start, the 60 s
windows, one client process (the end-to-end numbers).

| writers | ops / 60 s | ops/s | p50 | p95 | max | errors | losses |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 16 | 3 625 | 60.2 | 255 ms | 409 ms | 611 ms | 0 | 0 |
| 32 | 3 461 | 57.3 | 547 ms | 840 ms | 1 192 ms | 0 | 0 |
| 64 | 3 383 | 54.9 | 1 144 ms | 1 655 ms | 2 153 ms | 0 | 0 |

**The law: the throughput FLAT, the latency LINEAR in the writer count, zero
errors and zero losses at every level.** The additional writers = more
waiting writers, not more throughput — the single-writer seat serializes
(the LIMITATIONS R6.1 ceiling family). The FTS-off A/B on the identical
protocol = **×2.2 at every level** (132.0 / 126.6 / 119.7 ops/s) with the
tails collapsed (the p95/p50 = 1.15 vs 1.6 — the embed was the tail
generator too). The honest scale note: the ×7.5 in the FTS-off section
above = the scalar `/write` shape; the semantic docWrite = ×2.2 (the
paragraphs + the hash + the journal dominate the rest).

## THE OPTIMIZATION DELTA (the wave of 2026-12-26/27)

| the write-timing max | the value | |
|---|---:|---|
| the baseline (2026-12-26) | 149 ms | |
| after V-A1 (the streaming journal publish) | 80 ms | −46% |
| **after O-3 + the quoted scalars (now)** | **45 ms** | **−70% cumulative** |

| the cumulative | the baseline | now | Δ |
|---|---:|---:|---:|
| the ops / 150 s | 12 308 | 12 725 | +3.4% |
| the RMW p50 | 128.6 ms | 121.8 ms | −5.3% |

---

## The details (the fine print)

- **What SW-TIME is:** the engine's own write-call timing (`[SW-TIME] write=Xms`
  in the sidecar log) — the resource-write duration, measured at the engine,
  not the client.
- **The workload shape:** the four agent-typical patterns (60% the shared-cell
  RMW, 20% the personal journals, 15% the queue claims, 5% the FTS probes) —
  see `scripts/sidecar-swarm.py`.
- **The throughput ≈ 82 ops/s = the single-writer seat's ceiling per base** —
  the correctness choice (the serial writes = no silent corruption). The
  scale-out = the per-base fan-out. The tail (the p95/max) = what the
  optimizations shave.
- **The double-claim TOCTOU:** the read-check-then-write race = the
  application-level exposure (caught live twice: the 2 and the 3 agents in
  one claim) — the conditional writes (the rev/etag) = the feature request.
- **The co-tenancy:** the earlier co-tenancy runs (the LLM training live on
  the box) = ×60 slower — never mix the load runs with the VRAM-resident
  neighbors; the clean numbers = this page.
- **The full story:** `docs/PERF-SWARM-REPORT-2026-12-26.md` (the workload,
  the findings, §8 = the post-optimization reference), `docs/BENCHMARKS-HISTORY.md`
  (the run ledger + the optimization deltas), `docs/tasks/2.4.0/13-throughput-design-round.md`
  (the next variants: V-B the finer locks, V-C the batched flushes, V-D done).
