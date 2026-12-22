---
title: "[2.3.0][SIDELOAD] The sidecar under load — the follow-ups from the external load test (PR 299)"
labels: [2.3.0-train, sidecar, performance, reliability, review]
status: open (2026-12-22) — the PR 299 fixes verified locally and approved; the open findings S2/S3/S4b/S5 filed here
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

## The acceptance

- [ ] S3: the load probe at 128 clients — no committed-after-abandon writes;
- [ ] S4b: the window endpoints O(window) not O(class);
- [ ] S5: the empty body → the honest JSON error;
- [ ] 74-L2 lands (the S2 cure) — tracked in its own file.
