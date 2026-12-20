---
title: "[2.3.0][AGENTUX] The agent-UX misc from the external user — the empty-base message, the null timestamps, the context-bomb read"
labels: [2.3.0-train, tools, agents, polish, real-user]
status: open (2026-12-21) — three small fixes, all reproduced/reported by the external user
---

## The source

The external user's second report (2026-12-21), the finding 6 («мелочи») —
each = a real agent-session friction:

1. **THE EMPTY-BASE MESSAGE**: `memory_tags` on an EMPTY base answers «the
   class is not declared / the trust gate» — the misleading refusal for what
   is just an empty base. The fix: the honest message («the base carries no
   documents yet — start with memory_write») — the empty-class shape vs the
   undeclared-class shape distinguished in `XdMemoryOps.tagCounts`/`tagMap`.
2. **THE NULL TIMESTAMPS**: `memory_write` does not set `created`/`updated` —
   every note carries null. The fix: the write sets both (the created = the
   write moment; the update = the update moment — the KB model's fields).
3. **THE CONTEXT BOMB**: `memory_read` delivers the document WHOLE; the
   search card carries NO SIZE — the user's longest note = 346K chars, one
   call would flood the agent's context. The ladder:
   - the CHEAP honest: the search card gains the body size (the chars) — the
     agent sees «346K» before loading;
   - the GUARD: memory_read caps the answer (the configurable max_chars, the
     default ~50K?) with the truncation marker + the paragraph paging hint;
   - the deep read of the huge notes = the paragraph-range parameter.
   The scope = the owner's call (the card size = the no-brainer; the cap =
   the contract change).

## The acceptance

- [ ] the empty-base pin: memory_tags on the fresh base = the honest message,
      not the trust-gate refusal;
- [ ] the timestamps pin: the write → created/updated set; the update →
      updated moves;
- [ ] the size in the card + (if approved) the read cap with the marker;
- [ ] the tools gate green.
