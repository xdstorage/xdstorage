---
title: "[2.3.0][AGENTSIDECAR] The read-only HTTP sidecar over the tools — the model/inspect/export/query/health as the REST, the polyglot and agent access to a storage without Java at all"
labels: [2.3.0-train, tools, agents, feature]
status: open (filed 2026-12-09 from the owner's usefulness review — the agent-memory niche is polyglot while the only entrance today is the Java facade)
---

the foundation; the owner's usefulness directive, 2026-12-09)

## Summary

Today the only entrance to a storage is the Java facade. The agent ecosystems
are polyglot (python, typescript, go...), and the hottest honest niche — the
AI-agent memory — lives exactly there. Ask: a small READ-ONLY HTTP sidecar
(the zero-dependency com.sun.net.httpserver or the tools' jar entry point)
exposing the tools' capabilities as the REST endpoints:

- `GET /model` — the MODEL.yaml inventory (describe);
- `GET /inspect?class=...` — the counts and the index entries (inspect --json);
- `GET /export?class=...` — the structure-only data dump (export-data);
- `GET /query?class=...&index=...&op=...&value=...` — the indexed search
  (read-only; the trust boundary: the declared classes only, as the tools do);
- `GET /health` — the open state, the lock holder, the version.

Write endpoints deliberately OUT of scope for v1 (the read-only memory
surface is the product; the writes stay through the applications).

## Why it multiplies the usefulness

Any language, any agent framework, any script gets the memory: `curl
localhost:8080/inspect` instead of the JVM + the jar + the classpath. The
agent-memory niche becomes accessible without Java at all.

## Effort

1–2 sessions: the endpoints = the thin wrappers over the existing tools'
internals; the HTTP = the JDK built-in server; the trust gate = the tools'
existing resolveTrusted.

## References

- docs/EXPERIENCE-TOOLS.md — the tools experience (the foundation);
- docs/AGENTS-GUIDE.md — the agent guide (the sidecar = its natural chapter 2);
- GUIDE § XdStorage as an agent memory store.
