---
title: "[2.3.0][MULTIREAD] The read-only mount — the engine opens a base WITHOUT the writer seat: the agents' surfaces (the sidecar/MCP/shell) read a live base alongside the owner's application"
labels: [2.3.0-train, engine, agents, feature]
status: done (2026-12-11, main): the read-only mount LANDED in the engine — XdStorageConfig.readOnlyMount(true): the open …)
---

> done (2026-12-11, main): the read-only mount LANDED in the engine —
> XdStorageConfig.readOnlyMount(true): the open WITHOUT the writer seat (the exclusive lock
> skipped), no open-time writes (the format marker, the MODEL refresh, the .tmp sweep skipped),
> every mutation refuses (the gate in save/update/delete incl. the tx-variants: «the writes belong
> to the writer process holding the exclusive seat»), the shutdown skips the checkpoint. The
> committed-only guarantee pinned: the writer's IN-FLIGHT transaction stays invisible to the mount;
> without the flag the guard stands (the second seat-holder refuses). The tools: the sidecar/MCP
> default to the MOUNT (no seat) — **the live proof: the owner's CLI created a task WHILE the
> sidecar-mount served the same base** (the mutual exclusion gone), /health//export answer beside
> the writer. **The boundary CORRECTED (2026-12-11, the second pass):** the first live demo's
> indexed query failures were MISDIAGNOSED as the concurrent B-tree races — the real cause was THE
> VERSION MIX: the examples pinned the engine 2.2.0 while the mount ran 2.3.0, and the 2.2.0-written
> enum-index layouts trigger the heal-write at the first 2.3.0 search (the mount refuses it by
> design). With the versions ALIGNED (both examples bumped to 2.3.0 — the pom property fix) the
> mount's INDEXED queries work beside the live writer: QUERY OK on the previously failing base, both
> example suites green on the aligned engine (267/0/0 + 238/0/0). The remaining honest caveats: the
> mount = the snapshot (the writer's later commits visible at the next mount); the writer's mid-fold
> moment = the narrow read window. THE PROCESS LESSON: the examples' engine version = the
> release-checklist item (the 2.2.x round's quickstart pin sweep = the same class). Gates: the
> engine suite 2200/0/0 (zero regressions), XdReadOnlyMountTest ×2 (the TDD red = the InUse refusal
> before the implementation). — the four surfaces exist but the sidecar/MCP hold the exclusive
> writer seat for their lifetime, so the owner's GUI and the agents can never share one base; the
> XPROC 2.2.0/20 round designed the read-side relaxation and left the
> indexed-query-from-a-second-process open)


## Summary

The single-writer contract stays untouched: ONE process holds the writer seat (the
exclusive folder lock) and owns the writes. The NEW: a second process may mount the
same folder **read-only** — no seat, no lock acquisition, no open-time writes (the
format-marker refresh, the MODEL refresh, the .tmp sweep, the heals all skip) — and
serve the indexed reads from the committed state as of the mount. The mutations on a
mounted storage refuse loudly.

**The semantics:** the mount = the SNAPSHOT at the open. The writer's commits during
the mount are invisible until the next mount (the honest staleness, documented). The
recovery machinery already discards the incomplete journal tails (a mid-commit mount
reads the last committed state).

**The surfaces change:** the sidecar and the MCP default to the read-only MOUNT (no
seat — the owner's GUI keeps working beside them); `--write` = the seat-holder mode as
today. This is what turns the four surfaces into a complex: the GUI + the agents on
ONE base, simultaneously.

## Acceptance

- [ ] The engine test (the TDD red first): the writer open + the writes; the mount
      opens CONCURRENTLY (without the flag today = the InUse refusal — the red);
      the mount serves the reads; the mount's save/update/delete refuse loudly.
- [ ] The snapshot semantics pinned: the writer's post-mount commit is invisible to
      the mount; the writer works while the mount reads (no corruption either way).
- [ ] The open-time writes skip on the mount (the marker, the MODEL refresh, the sweep).
- [ ] The sidecar/MCP default to the mount; --write keeps the seat behavior.
- [ ] The live complex: the CLI writer + the sidecar-mount on one base simultaneously.

Estimate: 1–2 sessions (the engine + the surfaces).

## References

- docs/tasks/2.2.0/20-cross-process-coordination.md — the XPROC design round (the
  read-side relaxation designed; the single-writer guard kept);
- docs/tasks/2.2.0/59-multi-agent-concurrency.md — the lock-free INSPECTORS (the
  counts/snapshots) — this task adds the INDEXED reads;
- EMBEDDING § Lifecycle — the exclusive-lock contract (the writer side stands).
