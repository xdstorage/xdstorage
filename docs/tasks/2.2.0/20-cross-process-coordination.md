---
title: "[2.2.0][XPROC] Cross-process consistency coordination (HA deployments)"
labels: [2.2.0-train, P3, engine, durability]
status: done — THE READ-SIDE DELIVERED (the resolution 2026-12-11): (b) the read-only
second process = task 59 (the lock-free inspectors) + **2.3.0/28 MULTIREAD (the
read-only MOUNT: the indexed queries beside the live writer, the version-aligned)** +
the agent surfaces (the sidecar/the MCP default to the mount). (a) the backup driver =
tasks 15/16 (served). THE REMAINING KERNEL (the non-JVM raw-file fsync coordination) =
MOOT: the non-JVM consumers are served by the sidecar/the MCP (no raw-file reading
needed); the raw reads stay the human/inspection story (EXPERIENCE-DIRECT). The narrow
remnant (the fold-window read races, the mount's maintenance policy) = filed as
2.3.0/31 IDXCONC (in the 2.3.0 train — the time to January is enough). The issue #182:
closeable. THE ORIGINAL PREMISE:
 SCOPE RE-CUT 2026-12/06 (the verification vs the landed work: **the point (b) read-only second process = DELIVERED by task 59** — the N-agent topology (one writer + N lock-free CLI inspectors on a live folder), the live-counts fix (estimatedRecords = the journal replay-net, never undercounted), the automated scenario script, documented EMBEDDING § N-agent + AGENTS-GUIDE; the issue's premise «even a read-only second process is impossible» is STALE. **The (a) backup driver = served by task 15 backupTo + task 16 TOOLSCLI backup** (the issue itself names 15 as the safe alternative). THE REMAINING KERNEL: the file-level fsync coordination for a second process that DOES NOT RUN THE ENGINE (a non-JVM sidecar — the WAL-tail follow / checkpoint-aware raw reads; the backup API requires the JVM engine, so the raw-file story is the genuinely open design question). The design round must: drop the read-only-reader option (delivered), justify the fsync coordination AGAINST the landed backup API (when raw-file-level beats `backup`), keep the single-writer guard. GitHub issue #182.)
---

## Summary

Both implementation plans name cross-process coordination as the HA-deployment
follow-up: today the folder lock makes multi-process sharing impossible by contract
(EMBEDDING § Lifecycle), and the durability story assumes a single writer. This task
is the design-first investigation of what a SECOND process can safely do against the
same folder: the fsync coordination (P3-1 in the durability plan) and the
read-only-consistency coordination (a reader process observing another process's
commits without the exclusive lock).

## Why

The field demand is real but bounded: HA deployments need a second process for
monitoring/backup while the primary runs; today even a read-only second process is
impossible by design. The single-writer contract is what makes the engine's consistency
model tractable — this task evaluates what can be relaxed WITHOUT breaking it, design
first, implementation only if the design survives the round.

## Scope

1. The design document: (a) the fsync-coordination options for a backup process
   (checkpoint-aware reads vs the quiesced window vs the WAL-tail follow), (b) the
   read-only concurrent reader (the lock-free snapshot walk over the committed files),
   (c) the failure modes each option introduces.
2. The positioning guard: the single-writer WRITE contract is not on the table — the
   task evaluates READ-side coordination only; a second WRITER stays impossible by
   design.
3. The decision: which option is the 2.3.0 candidate (if any), with the acceptance
   shape written.

## Out of scope

Multi-writer coordination (the exclusive-lock contract stands); network serving (the
server-mode feasibility task owns that separately); implementing any option here.

## Acceptance criteria

- [ ] The design document with the options, the failure modes per option, and the
      recommendation.
- [ ] The decision recorded in MASTER-PLAN (go/no-go for a 2.3.0 implementation task).
- [ ] No code changes.

Estimate: ~1 session (design only).

## References

- docs/analysis/DURABILITY_IMPLEMENTATION_PLAN.md § P3-1 (the origin)
- docs/analysis/CONSISTENCY_IMPLEMENTATION_PLAN.md § P3-1 (the consistency analogue)
- Task 15 (the backup API — the safe alternative for the backup use case)
- EMBEDDING.md § Lifecycle (the exclusive-lock contract)
