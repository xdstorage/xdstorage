---
title: "[2.4.0][DOCS] The one-phrase product + the five-minute quickstart"
labels: [2.4.0-train, docs, product]
status: DONE (2026-12-25) — the first screen, the MCP configs and the two-agent demo are LIVE-TESTED (the sidecar from the Central jar on a fresh folder: 6/6 writes, the /recent shows all — see the resolution)
---

The first README screen: «Общая память для нескольких ИИ-агентов:
типизированные записи, транзакции без потерянных обновлений, читаемые
YAML-файлы, которые видно в git» (the owner's verbatim wording — kept as the
requirement of record; the English rendering: "Shared memory for multiple AI
agents: typed records, transactions without lost updates, human-readable YAML
files you can see in git") + the five-minute path: one sidecar
(the single writer), the ready MCP configs (Claude Code/Cursor/Qwen),
the two-agents-writing-one-memory example. The LIMITATIONS.md referenced.

- [x] the README first screen — the one-phrase in English (the shared memory for
      multiple AI agents: typed records, no lost updates, readable YAML visible
      in git) + the five-minute path (the Central jar → the sidecar --write →
      the MCP bridge);
- [x] the MCP config snippets — the copy-paste-ready: Claude Code (the CLI add),
      Cursor and Qwen (.cursor/mcp.json — the same :9903/mcp URL);
- [x] the two-agent example — the concurrent A/B writes through /document
      (6/6 acked, the /recent shows all six — LIVE-TESTED on a fresh folder
      with the Central jar).

## The resolution notes (2026-12-25)

- The demo route = `/document` (the KB memory surface): it AUTO-DECLARES the
  class on a fresh base. The raw `/write` route hits the trust gate on the
  undeclared class — that's the designed gate, not a bug; the README demo
  uses the memory surface the agents actually use.
- The MCP URL = :9903/mcp (the CORS wrapper over the :9902 bridge) — the same
  URL works for Claude Code, Cursor and Qwen.
- The jar = the Maven Central artifact (no build): the tools jar 2.3.0 carries
  the sidecar; the engine rides inside.
