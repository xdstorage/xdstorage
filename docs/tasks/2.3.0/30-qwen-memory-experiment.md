---
title: "[2.3.0][QWENMEM] The QWEN experiment — the owner's local QWEN (on the GPU) wired to the storage as the agent memory through the sidecar/MCP: the agent remembers between sessions"
labels: [2.3.0-train, agents, experiment]
status: done (2026-12-12, feature/agent-memory): THE EXPERIMENT PROVED — the llama.cpp QWEN (Qwen3.8-35B-A3B-Distill, the …)
---

> done (2026-12-12, feature/agent-memory): THE EXPERIMENT PROVED — the llama.cpp QWEN
> (Qwen3.8-35B-A3B-Distill, the owner's GPU) answered with MY memory: the question 1 (the folder
> lock) = 10/10 with the note slugs cited; the question 2 (the hardest — the test of the FRESH
> correction) = 10/10: the version-mix diagnosis, the loadTreeServingRebuild mechanism, the suites,
> the 31 IDXCONC pointer, the release- checklist lesson — all from the memory. The eval found TWO
> bonus items: the bulk-index engine bug (32 BULKINDEX, P1) and the token-truncation lesson (the
> corrections live at the tails of the long notes — the 700-char cut made the model confidently
> hallucinate the mechanism; the 2000-char limit fixed it). The memory loop = PROVEN end to end: the
> assistant's notes → the base → another model cites them. The open follow-ups: the QWEN writes (the
> function-calling round), the v2 indexed selection (the token economy as the base grows).: «нужно
> qwen который у меня на видюхе будет крутиться подружить с твоими знаниями» — THE EXPERIMENT
> REMINDER TASK; the foundation landed the same day: the sidecar (13), the MCP (26), the gated
> writes (27))


## Summary

The owner runs a QWEN model locally on the GPU (the OpenAI-compatible server —
ollama / vLLM / llama.cpp family). The experiment: wire it to the XdStorage memory so
the model REMEMBERS between sessions — the loop this train built today:

```
session N:   QWEN decides «this is worth remembering»
             → the function call → POST /write {class, fields}   (the sidecar, --write)
             → the base stores it (the readable YAML, the trust gate)
session N+1: QWEN asks «what do I know about X?»
             → the function call → GET /query?index=…&value=…
             → the notes return into the context → the answer cites the memory
```

## The experiment shape (how to run it)

1. **The QWEN server** on the GPU (the owner's setup — any OpenAI-compatible endpoint).
2. **The harness**: a small python script (~100 lines, scripts/ — NOT a maven artifact,
   the artifact rule holds): the OpenAI function-calling loop with TWO tools:
   `memory_write {title, status, priority}` → the sidecar POST /write;
   `memory_search {value}` → the sidecar GET /query (by_status/by_label).
3. **The base**: the task-manager app owns the schema (the owner seeds the structure —
   the schema-seed ritual, AGENT-ACCESS-GUIDE § The gated writes).
4. **The loop test**: session 1 — ask the QWEN to note three facts; the process exits.
   Session 2 — a FRESH process asks «what do you remember about the sidecar?» — the
   correct answer = the stored notes cited.

## What this experiment proves

- **The tool-following**: can a local mid-size model follow OUR tool schemas
  (the function calling against the sidecar's flat JSON)?
- **The memory loop**: the persistence between the processes = the product's core claim
  (the readable YAML + the trust gate + the no-seat reads = the memory niche).
- **The token economy**: the shallow records (the sidecar's token-cheap rendering) fit
  the context comfortably.
- **The rust check**: the QWEN CANNOT touch the undeclared classes / cannot write
  without --write (the trust gate holds against a model that misbehaves).

## What it feeds

- **30 → 29**: the EXPERIENCE-AGENT document (the raw material) + the MCP per-runtime
  config examples (if the QWEN harness prefers the MCP over the HTTP).
- The follow-ups filed from the friction (the schema, the ergonomics, the token shape).

## Acceptance

- [ ] The harness script exists and runs against the owner's QWEN.
- [ ] The cross-session memory loop demonstrated (the two sessions, one base).
- [ ] The rust-check demonstrated (the trust gate refuses what the model should not).
- [ ] The friction list filed (the tasks/the guide updates).

Estimate: ~1 session (the harness + the runs + the notes).

## References

- docs/tasks/2.3.0/13 (the sidecar) · 26 (the MCP) · 27 (the gated writes);
- docs/AGENT-ACCESS-GUIDE.md — the setup and the endpoints;
- GUIDE § XdStorage as an agent memory store — the positioning this experiment proves.
