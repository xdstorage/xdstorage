---
title: "[2.3.0][AGENTWRITE] The agent memory WRITER — the design round for a gated write surface an agent can use between sessions, without opening the write path to anything else"
labels: [2.3.0-train, agents, design, feature]
status: done (2026-12-11, main): the gated-CRUD posture LANDED as XdAgentAccess.write — the shared write engine behind the …)
---

> done (2026-12-11, main): the gated-CRUD posture LANDED as XdAgentAccess.write — the shared write
> engine behind the sidecar's POST /write (403 on the read-only server, --write unlocks) and the
> MCP's storage_write tool (listed only behind --write). The operations: save (the engine generates
> the id), update, delete — one transaction per operation, the trust gate on the class, the SCALAR
> fields only through the engine's setters (the indexes/the FK trees/the journal stay maintained;
> the references/collections refuse loudly naming the application's write sequences), the audit line
> per write to STDERR (the stdout = the pure protocol for both surfaces). The reversibility =
> backupTo-before recommended in the guide-grade docs later (the publication = the owner's call).
> Pins: XdSidecarTest theGatedHttpPost (the 403, the update, the disk/export proof, the delete) +
> XdMcpTest theGatedWrite (the update + the follow-up query proof + the locked refusal). — (2) the
> gated CRUD on the declared classes. Why not (1): the reserved MemoryNote class must be declared by
> the BASE's own model (the tools never invent a schema — the invariant below), so the posture is
> unusable for every existing base without a schema change per base. Why not (3): the app-owned
> proxy re-erects the Java wall the sidecar exists to remove. (2) holds every invariant: the
> one-writer seat (the writes through the sidecar/MCP process's open storage), the trust boundary
> (the declared classes only), one transaction per operation, the audit line per write, the
> reversibility (backupTo before the session = the documented recommendation). The gates: --write on
> the spawn (the sidecar/the MCP), the scalars only (the relations go through the application's
> write sequences). — the write-side of the agent-memory niche; deliberately separated from the
> read-only sidecar (13) and the MCP read surface (26): the write decision changes the safety
> posture and must be made explicitly)


## Summary

The agent-memory story today is read-only: an agent can READ its memory (the sidecar,
the MCP, the tools, the raw folder) but cannot WRITE between sessions without the
application that owns the write sequences. The killer use case — «агент ведёт свою
память сам» — needs a write surface. This task DESIGN it and lands a minimal, gated
implementation after the owner picks a posture.

## The design space (what the owner is choosing between)

1. **The memory-document surface (the append-only).** One reserved class (e.g.
   `MemoryNote`), one operation: append a note (the text + the topic/tags + the
   timestamp). No arbitrary CRUD — the agent can only ADD to its memory, never edit or
   delete. The safest: the worst a rogue agent does = the garbage IN the memory, never
   the corruption OF it. The implementation = a small writer class in the tools (or the
   sidecar/MCP write tool behind --write) that runs the engine's save in one
   transaction on the reserved class only.
2. **The gated CRUD on the declared classes.** The agent may create/update/delete
   records of ANY class declared in MODEL.yaml — through the engine, one operation per
   transaction. More useful (the agent maintains structured state), more dangerous:
   an agent CAN delete another agent's memory. Requires the policy decision: per-class
   write flags in MODEL.yaml? A write allow-list on the sidecar/MCP spawn?
3. **The application-owned proxy.** No agent writes directly: the OWNER's application
   exposes the write API (the REST POST /notes on the app, not the tools), and the
   agents call the app. The safest for the data, but it re-erects the Java wall (the
   app = Java) and makes every new base a code change.

## The invariants any option must hold

- **The one-writer discipline**: the writes go through ONE open storage (the sidecar's
  / the MCP process's seat), one transaction per operation, the engine maintains the
  indexes/the FK trees/the journal — never a hand-edit of the fragments.
- **The trust boundary**: only the classes declared in MODEL.yaml; the reserved memory
  class must be DECLARED by the base's own model (the tools never invent a schema).
- **The audit**: every agent write = one loud line (who/when/what) — the journal already
  records the physical write; the surface adds the WHO (the sidecar/MCP peer).
- **The reversibility**: the memory notes = append-only ⇒ the recovery = the deletion of
  the bad notes by the app; the gated CRUD ⇒ the recovery = backupTo before the session.

## What lands after the owner picks

The picked posture's minimal implementation + the pins (the trust refusals, the
one-transaction-per-operation, the audit lines) + the doc paragraph ONLY where the
owner says (the publication decision stays the owner's — the same rule as the sidecar).

## Effort

0.5 session the design decision + the filing update; 1–2 sessions the implementation
with the pins.

## References

- docs/tasks/2.3.0/13-agentsidecar-http.md — the read surface this writes INTO;
- docs/tasks/2.3.0/26-mcpgate.md — the MCP surface (the write tool candidate);
- GUIDE § XdStorage as an agent memory store — the positioning this completes;
- docs/tasks/2.3.0/16 TMPRODUCT — the dogfooding proof the owner wants (an AI running
  a product ON the storage = exactly the write-story consumer).
