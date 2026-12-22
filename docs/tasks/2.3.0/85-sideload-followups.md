---
title: "[2.3.0][SIDELOAD] The sidecar under load — the follow-ups from the external load test (PR 299)"
labels: [2.3.0-train, sidecar, performance, reliability, review]
status: done (2026-12-22) — S3/S4b/S5 landed + THE LIVE PROOF (78 061 writes, 0 lost, 0 phantom, 3 594 honest 503, verify OK); the remaining = only the config surface if the operators ask (not a closing blocker)
---

## The source

The external load test (m-partalov, PR 299, the MacBook + JDK 21): 78,206
acknowledged writes, all read back, 0 lost; verify OK after the runs. The PR
fixed S1 (the nodelay) and S4 (the by-id read); the findings below stay open
WITH THE DATA (docs/perf/SIDELOAD-FINDINGS.md once merged).

## The findings to address

### S3 — no admission control (the priority; the data is alarming)

The inline executor queues without bound. At 32 clients the max latency was
51 s; at 128 clients a quarter of the requests timed out, and **148 writes
were committed AFTER their client had given up** — the client retried, the
server applied both.

- [ ] the bounded queue answering `503` + `Retry-After` before the queue fills;
- [ ] the idempotency key on `POST /write` so a retry after a timeout is safe
      for every class (the retry = the same key = the same record, not a twin).

### S2 — the single-write cost grows with the base (the external confirmation of 74-L2)

16 ms → 56 → 119 → ~165 ms between ≤2k and 78k records; the JFR profile:
every single-record save clones and rewrites the whole FTS term catalogue
(31.6 MB at 78k); 58 → ~6 ops/s. This IS task 74's write amplification —
**L2 (the delta segment) is now externally validated as the fix that matters
for the agent memory**. See docs/tasks/2.3.0/74-l2-delta-segment.md (open).

### S4b — readRange and recent still use the full-export pattern

The same family as the fixed S4: the window endpoints export the class then
slice. Apply the same id-index/window discipline.

### S5 — the error messages leak the Java internals

An empty body answers «Index 0 …»-style raw messages. The sidecar's error
mapper should render the honest user-facing text (the numbered-hint family),
not the exception toString.

### The review follow-up (done in this round)

- [x] the `IXdStorage.load(cl, id[, tx])` javadoc promised a throw on the
      miss; the implementation has always answered null — the contract line
      corrected to match (the PR's readById relies on the null-miss).

## THE LANDED (2026-12-22)

- [x] **S3 — the admission control**: the sidecar's executor = the BOUNDED
      queue (the ArrayBlockingQueue, the cap 100, the system property
      `xdstorage.sidecar.queue-cap`); the full queue runs the task on the
      dispatcher itself (CallerRuns) — the accept loop blocks, the kernel
      backlog bounds the newcomers, the memory no longer grows unboundedly.
      The saturated state (the queue at 4/5 of the cap) answers **503 +
      Retry-After: 2** with the honest JSON (the /health probe stays served —
      the liveness must never back off). **The idempotency key**: the
      `Idempotency-Key` header on `POST /write` — the same key = the same
      stored answer (the acknowledged write executes exactly once, the
      replay carries the `Idempotent-Replay: true` header and the
      byte-identical body); the failed attempt stores nothing (the retry
      re-executes); the store = in-memory by design (the per-process window,
      the restart clears it), the cap 10k + the 15-min TTL sweep bound the
      memory. THE ROOT CAUSE DOCUMENTED: the old executor ran every request
      INLINE on the dispatcher (`runnable -> runnable.run()`) and com.sun's
      internal dispatch queue grew without bound.
- [x] **S4b — the windows without the full export**: `/range` and `/recent`
      for the numeric-id classes walk through the id index (the probes in
      ONE transaction; the span capped — the sparse ranges answer the honest
      `scannedPartial` marker; `/recent` probes downward from the allocator's
      counter high-water mark). The exotic id types keep the legacy export
      fallback.
- [x] **S5 — the error hygiene**: THE DISCRIMINATOR = THE MESSAGE QUALITY,
      not the exception type — the engine's honest refusals ride various
      types (the batch veto rides IllegalStateException; the type-based
      filter broke the contract pin and was corrected), so a present
      descriptive message passes; the message-less leaks (the NPE family)
      and the Throwable-toString junk render the generic honest text with
      the detail in the server log. THE EMPTY BODY answers the honest «the
      request body is empty — this endpoint expects a JSON object» (the
      reported «Index 0…» leak's root).
- [x] THE PINS `XdStorageSideloadFollowupsPinTest` 2/0: the keyed write
      executes once (the twin suppressed, the replay marked, the body
      byte-identical), the legacy unkeyed write lands, /range and /recent
      probe correctly (the allocator-block ids), the empty/garbage bodies
      answer the honest refusals, the saturation verdict trips at 4/5.
      The tools estate 108/0/0.
- [x] 74-L2 landed separately (the S2 cure) — done in its own file.

## THE LIVE PROOF (2026-12-22, the same day)

The full load profile rerun against the fixed sidecar (the fresh engine +
the fresh tools; the sidecar without the -D nodelay flag — S1 proved live):
**78 061 acknowledged writes, 0 lost, 0 phantom** (the read-back through
/range), verify() = OK with 0 findings. THE 128-CLIENTS PHASE: 374 ok +
**3594 honest 503 + Retry-After** — the saturation answers instead of the
silent queueing; ZERO committed-after-abandon writes (the audit's pre-fix
number = 148). THE SEQUENTIAL WRITES: p50 = 8.6 ms FLAT at 78k records
(the audit's pre-fix: 16→165 ms, 58→6 ops/s). The numbers live in
BENCHMARKS-HISTORY.

**THE OPERATIONS LESSON**: the tools jar EMBEDS the engine classes — the
tools rebuild after the engine's mvn install is mandatory, else the
sidecar runs the stale embedded manager (two runs burned on exactly that;
the symptoms: the linear write growth + the missing delta file).

## The remaining (the follow-up work)

- [ ] the idempotency TTL/cap = the config surface if the operators ask;
- [ ] the queue-cap default tuning (100) against the production mix — the
      operator's call.
