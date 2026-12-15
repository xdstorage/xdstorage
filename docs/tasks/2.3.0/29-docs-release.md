---
title: "[2.3.0][DOCSRELEASE] The documentation finalization round at the end of the train — the whole estate reviewed, the publication decisions closed, the release-facing sweep before the January release"
labels: [2.3.0-train, docs, release]
status: open (filed 2026-12-11: THE RELEASE MOVES TO JANUARY — this task owns the documentation finalization at the end of …)
---

> open (filed 2026-12-11: THE RELEASE MOVES TO JANUARY — this task owns the documentation
> finalization at the end of 2.3.0, before the January release; a lot of work remains in the train
> before then)


## Summary

The documentation grew four new surfaces in one day (the shell, the sidecar, the MCP,
the gated writes — 14 tools subcommands, the agent-access complex). The full-amount
guide (AGENT-ACCESS-GUIDE) landed, but the FINAL documentation decisions were deferred
to the end of the train. This task owns them.

## The agenda (the decisions to close)

1. **The EXPERIENCE-AGENT document?** — the fifth experience doc («the agent as the
   base user»: what is convenient, what surprised, what to ask). The raw material =
   the whole agent-access engagement. Decide: write now vs after the real agent
   sessions (the QWEN experiment, 30, feeds it).
2. **The boundaries in DECISION-GUIDE** — the agent-access limits into «Where XdStorage
   loses today»: the indexed reads beside a live writer, the scalar-only writes, the
   schema-seed ritual. The recommendation: publish openly — the honesty = the feature.
3. **The MCP config appendix** — the generic JSON shape exists in
   AGENT-ACCESS-GUIDE; add the per-runtime examples (the Claude Desktop shape, the
   Cursor-like) AFTER testing on the real runtime (the QWEN experiment, 30).
4. **The application READMEs** — examples/task-manager + task-board mention the agent
   access (the one-liners + the pointers).
5. **The release-facing sweep**: the CHANGELOG [Unreleased] finalized for the release;
   the anchors + the links (the docs-contract test + the link sweep); the stale-count
   patrol (the subcommand counts drifted twice already — the single source of truth =
   the dispatch table, count from it).
6. **The publication depth confirmed**: the three levels landed (the AGENTS-GUIDE
   catalog / the full AGENT-ACCESS-GUIDE / the CHANGELOG+README) — the owner reviews
   and confirms or trims. The internals stay out (the wrapper shadowing, the seat
   mechanics beyond the user-facing contract) unless the owner says.

## Acceptance

- [ ] Every agenda item decided and executed (or explicitly deferred with the date).
- [ ] The docs-contract test + the full link sweep green.
- [ ] The January release's documentation = complete for a newcomer and for an agent.

Estimate: ~0.5 session (the decisions) + the execution of what they spawn.

## References

- docs/AGENT-ACCESS-GUIDE.md + docs/SHELL-GUIDE.md — the new surfaces' guides;
- docs/tasks/2.3.0/30-qwen-memory-experiment.md — the experiment feeding items 1/3;
- the docs restructure: docs/history/ (the three shelves and one door).
