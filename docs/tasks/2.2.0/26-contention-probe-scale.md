---
title: "[2.2.0][CONTENTIONPROBE] Lock-wait distribution at scale: the contention probe beyond t=10"
labels: [2.2.0-train, P2, engine, performance, feeds-task-01]
status: done (2026-11-29: the matrix executed — the parks sub-ms everywhere, the conflicts = the designed FCW response; the verdict filed into task 01)
---

## Summary

The PROFILE ledger's concurrent scenario (t=10, N=5k) answered the contention question
partially: at t=10 the contention manifests as **first-committer-wins conflicts**
(3,532 / 2,522 on the hot workers — the DESIGNED response) with thin parks
(44 ThreadPark events / 30 s). The consistency-core task 01 needs the PARK/wait
distribution at the contention scales where the B3 families lived (t=50–100, the
hot-record skew) — the evidence this probe must produce before the design round.

## The probe sketch

1. The scenarios: t=25/50/100 × the uniform-key and the hot-key (90% of the ops on
   10% of the records) workloads; the update-tx shape + the mixed read/write;
2. The evidence per run: the ThreadPark distribution (the durations, the blockers —
   from `jfr view contention-by-class/site/thread`), the conflict counts, the
   throughput, the p99;
3. The output: the park-vs-conflict ratio at each scale — the input the consistency-
   core design round (task 01) needs to decide between the striping/locking models.

## Acceptance

- [x] The park-vs-conflict table at t=10/25/50/100, the uniform and the hot-key.
- [x] The results filed into task 01's evidence section (the de-scope verdict).

Estimate: ~0.5 day. Evidence: docs/perf/profile-2026-11-23/LEDGER.md § the concurrent
writers (the t=10 baseline this extends).

## PROGRESS (2026-11-29): THE PROBE EXECUTED — the full matrix; the parks are dead, the conflicts are the designed response

The harness: the driver's new `concurrent_contention` cell (ONE scenario per JVM; the
JFR window attaches on READY — the fill never pollutes the window) +
scripts/contention-probe.sh (jcmd JFR.start settings=profile duration=Ws on the READY
pid; the park-side evidence = jdk.ThreadPark — the monitor events do NOT fire for
j.u.c locks; the conflict side = the driver's FCW retry counters; the latency = a
200k-slot reservoir → p50/p99). Result set: docs/perf/contention-probe-2026-11-29/
(MATRIX.txt + the per-cell driver logs; the raw .jfr recordings are ~55-80 MB each and
stay off the repo — scripts/contention-probe.sh regenerates them per cell).

### The park-vs-conflict table (N=5k, window=30s, the update-tx shape, the Condition core)

| t | workload | ops/30s | conflicts | parks/30s | parks >10ms | p50 | p99 |
|---|---|---|---|---|---|---|---|
| 10 | uniform | 527,098 | 22,784 | 15 | 0 | 0ms | 2ms |
| 10 | hot90 | 1,611,240 | 18,006 | 23 | 0 | 0ms | 2ms |
| 25 | uniform | 977,278 | 74,111 | 33 | 0 | 0ms | 2ms |
| 25 | hot90 | 1,753,724 | 55,116 | 60 | 0 | 0ms | 2ms |
| 50 | uniform | 1,625,027 | 154,664 | 42 | 0 | 0ms | 2ms |
| 50 | hot90 | 1,991,315 | 129,826 | 372 | 0 | 0ms | 5ms |
| 100 | uniform | 2,723,609 | 287,614 | 700 | 0 | 0ms | 3ms |
| 100 | hot90 | 2,045,408 | 276,554 | 1,258 | 0 | 1ms | 8ms |

**Every park in the whole matrix is SUB-MILLISECOND** (over10ms=0 in all 8 cells —
the JFR durations never reach 10 ms; the engine-owned stacks among them: 0–25 per
30 s — the rest is JVM housekeeping: the pool idles, GC workers). The contention
manifests as the DESIGNED first-committer-wins conflicts (they scale with t — 22.8k →
287.6k — and resolve in the 2 ms retry loop; p99 stays single-digit ms even at t=100
with the 90/10 skew). The throughput SCALES 5.2× from t=10 to t=100 (527k → 2,724k
ops/30s uniform) — no convoy, no wall.

### The archived-baseline comparison (the honest caveat)

The ledger's t=10 cell (44 parks/30s, 3,532/2,522 conflicts on the hot workers) was
taken on the POLLING core with the pre-step-1 driver. The same-cell new-core numbers:
15–23 parks/30s, the conflicts in the same per-worker magnitude (~2.3k). The shapes
differ slightly (the reservoir p50/p99 did not exist before) — the comparison is
directional only; the DECISIVE evidence is absolute: on the new core the parks never
reach 10 ms at ANY scale up to t=100 × hot90.

## THE VERDICT (the task's purpose — the input task 01 asked for): **(a) DE-SCOPE the step-2 migration**

The waiting pain the step-2 migration targeted was the POLLING (the 15 ms re-try
loops); the Condition rewrite removed it structurally — the waiters wake on release
and the observed parks are sub-ms noise. At t=100 × hot90 (the B3-family scale and
skew) the engine parks ~0.4 times per worker per 30 s, never for 10 ms, while p99
holds at 8 ms and the throughput grows with t. There is NO evidence left that a
standard-primitive swap would buy measurable latency, fairness or tail behavior —
and it would carry the R-28 wedge risk + the upgrade-path audit cost.

**01-step-2 = rejected-with-evidence (a result, per the house rule). Task 01 closes as
done on: the design note + the R-ledger, step 1 (the Condition rewrite), the de-scope
verdict, and the storm families ×10 gate (the task's own acceptance criterion).**
