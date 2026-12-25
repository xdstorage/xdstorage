---
title: "[2.4.0][MVCC][FUTURE] Phi-accrual failure detection — distributed agents over one memory"
labels: [2.4.0-train, mvcc, distributed, roadmap, petrov]
status: BACKSHELF (2026-12-25) — the groundwork from Database Internals (ch. 10-11); no remote agents yet, the engine is ready (the commit-serial = a ready fencing token)
---

## The idea

Today the failure handling is local and binary: the timeout sweeper (RBCOMMIT) catches
the in-process timeouts, the OS folder lock guarantees the single writer. As soon as the
agents over one memory become DISTRIBUTED (remote sidecars, network clients, multiple
holders), "alive/dead" stops working: an ALIVE-BUT-SILENT agent is the most dangerous
class (holds the seat, says nothing, writes into the void).

**Phi-accrual failure detection** (Hayashibara et al.; Petrov ch. 10-11): not a binary
"alive/dead" but a continuous suspicion measure φ per agent — built from the arrival
histogram of the heartbeats. Low φ = arriving as always; rising φ = suspicion; the φ
threshold = a managed decision (not a fact).

## The design (on our mechanics)

1. **Heartbeats**: every agent client pings the sidecar (a health probe or a journal
   touch) on a fixed interval; the sidecar keeps the sliding arrival window per agent.
2. **The φ score**: the window → the interval histogram → φ (the normal distribution →
   the standard accumulator formula; the Laplace seeding for the cold start).
3. **The φ threshold** — configurable: exceeded = the suspicion → the seat re-arms,
   that agent's writes get fenced.
4. **The fencing already exists**: our commit-serial (monotonic, R-45) is a ready
   fencing token (Kleppmann: "accept only the older" — our serial logic already works
   exactly this way).
5. **The seat stays**: the single-writer is not broken; the phi-accrual is the
   distributed negotiation layer over the seat for the future multi-sidecar memory.

## The book source

Database Internals (Alex Petrov, O'Reilly 2019), chapters 10-11: the failure detection
(heartbeats, phi-accrual — Hayashibara et al.), the leader election. Related:
Kleppmann, «How to do distributed locking» (2016) — the fencing tokens.
The senior-java base records: petrov-xdstudio-mapping (ch. 10-11 → our mechanics),
kleppmann-distributed-locking.

## The acceptance (falsifiable)

- [ ] pin: a simulated "slow" agent (the heartbeat probes with the growing delay)
      → φ rises → the seat re-arms → the writes get fenced (below the threshold — they pass);
- [ ] a "healthy" agent in the same run → φ stays low → the writes pass without fencing;
- [ ] zero false fences on a quiet run without delays;
- [ ] the φ threshold is configurable, the default documented in GUIDE.

## Why the backshelf, not the head

No remote agents yet: the sidecar and the agents live in one process/host; the OS lock
and the sweeper cover the failures completely. The task activates at the first remote
agent. The groundwork is inventoried, the engine is ready (the commit-serial = the
fencing token), the design is sketched.
