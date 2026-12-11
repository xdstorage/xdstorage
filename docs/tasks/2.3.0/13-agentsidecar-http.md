---
title: "[2.3.0][AGENTSIDECAR] The read-only HTTP sidecar over the tools — the model/inspect/export/query/health as the REST, the polyglot and agent access to a storage without Java at all"
labels: [2.3.0-train, tools, agents, feature]
status: done (2026-12-11, main): XdSidecar LANDED as `xdstorage sidecar <folder> [--port N]`
in tools/xdstorage-tools (zero new artifacts; the JDK built-in httpserver, the serialized
request executor — the engine binds the tx to the calling thread). The endpoints: /health
(the folder, the version, the write mode), /model (MODEL.yaml), /inspect, /export?class=,
/query?class=&index=&op=&value= (EQUALS/IN — the engine's indexed set; the records render
SHALLOW: the scalars, the enum names, the collections as the lists, the references as
Class#id — token-cheap by design). THE TRUST GATE inherited and sharpened: a class
resolves only against the declared set; a declared-but-not-on-classpath class = the
honest refusal naming the restart recipe. The wrapper-shadowing lesson held: the record
field NAMES come from the MODEL class, the values through the wrapper's getters. The
write endpoints deliberately out of scope (27 AGENTWRITE = the decision task). The
publication of the how-to stays the owner's call. Pins: XdSidecarTest ×4 (the real HTTP:
health/404, the model, the query + the trust gate, the export + the 400 guidance). Gates:
the tools suite 41/0f/0e; the live curl session on the task-manager demo base (EQUALS=3,
IN=9, the trust refusal, 404).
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
