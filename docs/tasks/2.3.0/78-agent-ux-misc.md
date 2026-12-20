---
title: "[2.3.0][AGENTUX] The agent-UX misc from the external user — the empty-base message, the null timestamps, the context-bomb read"
labels: [2.3.0-train, tools, agents, polish, real-user]
status: DONE (2026-12-21) — the owner approved the paragraph paging; all four landed (the empty-base message, the timestamps, the card+doc sizes, the paging) — the pins in XdKbOpsFullTest 10/0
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

- [x] the empty-base pin: memory_tags on the fresh base = the honest answer
      (the fresh base = no MODEL.yaml OR the classes empty/the empty-string
      shape — both name the empty base + memory_write; the foreign class on
      the declared base keeps the loud guard);
- [x] the timestamps: docWrite sets created+updated (the update path
      refreshed `updated` as before);
- [x] THE SIZES: the FTS card carries bodyChars (the whole-document FTS-text
      size — the pre-read budget signal); memory_read carries bodyChars +
      the per-paragraph bodyChars;
- [x] THE PAGING (the owner's approved): memory_read gains paragraph_from
      (0-based) + paragraph_limit — the window delivers the slice with
      paragraphsTotal/paragraphsDelivered + the honest paragraphsTruncated
      marker naming the next window; the omitted args = the whole document
      (the legacy shape); the MCP tool args + the sidecar /document params
      wired;
- [x] the pins: XdKbOpsFullTest 10/0 (the paging window/totals/marker, the
      timestamps, the card size, the empty base), the surfaces 3/0; the read
      cap = NOT taken (the card size + the paging = the sufficient honest
      toolkit — the agent budgets before reading).
