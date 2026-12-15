---
title: "[2.3.0][MCPGATE] The MCP server over the storage — the stdio JSON-RPC entry in the existing tools jar exposing describe/inspect/query/export/health as the model-context-protocol tools, the trust gate and the read-only surface inherited"
labels: [2.3.0-train, tools, agents, feature]
status: done (2026-12-11, main): XdMcp LANDED as `xdstorage mcp <folder> [--write]` in tools/xdstorage-tools (zero new …)
---

> done (2026-12-11, main): XdMcp LANDED as `xdstorage mcp <folder> [--write]` in
> tools/xdstorage-tools (zero new artifacts, zero dependencies — the JSON-RPC 2.0 envelope
> hand-rolled over XdAgentJson.parse/toJson). The session: initialize (the protocol version + the
> server info) → tools/list (the five read tools; storage_write ONLY behind --write) → tools/call
> (the content[0].text = the JSON answer). The trust gate = XdAgentAccess (the declared classes; the
> declared-but-unloadable = the tool-level isError with the restart recipe). The protocol edges
> pinned: the notifications silent, the garbage line = -32700, the unknown tool = -32601, the tool
> refusals = the tool-level isError (the protocol -32602 stays for the envelope). The agent-write
> shares XdAgentAccess.write (the gated CRUD, 27). The audit line = STDERR (the stdout = the pure
> protocol — the demo caught the corruption before the pins did). Pins: XdMcpTest ×5 (the handshake,
> the catalog gate, the query + the trust isError, the gated write + the proof, the protocol edges).
> Gates: the tools suite 49/0f/0e; the live pipe session with the gated write.: the REST sidecar
> serves the curl scripts, the agent RUNTIMES (Claude, Cursor, the IDE agents) speak the Model
> Context Protocol — the standard channel that makes a storage a TOOL an agent mounts by config)


## Summary

`xdstorage mcp <folder>` — a new verb in the existing tools jar (ZERO new artifacts, the
same placement rule as the shell/sidecar): a Model Context Protocol server over stdio.
The agent runtime spawns the process, speaks JSON-RPC 2.0 over stdin/stdout, and the
base becomes tools the agent calls by name:

- **tools/list** → the catalog: `storage_describe`, `storage_inspect`,
  `storage_query`, `storage_export`, `storage_health` — each with the JSON-schema
  parameters;
- **tools/call storage_describe** → the MODEL.yaml inventory (XdAgentStore.describe);
- **tools/call storage_inspect** → the counts + the index entries (XdAgentStore.inspect);
- **tools/call storage_query** {class, index, op, value} → the indexed search — the
  trust gate resolves ONLY the declared classes (the same resolve as the tools), the
  operators limited to the engine's indexed set (EQUALS/IN first);
- **tools/call storage_export** {class} → the records dump;
- **tools/call storage_health** → the open state, the version;
- initialize / ping / the capabilities handshake per the MCP spec; notifications only,
  no prompts/resources surfaces in v1.

## How it is designed (the owner's «хочу понимать как проектируется и работает»)

1. **stdio, not HTTP.** MCP's transport for a local server = the child process's
   stdin/stdout, one JSON-RPC 2.0 message per line. The agent runtime LAUNCHES our
   process and owns its lifecycle — no port, no daemon, no lock politics beyond the
   engine's own. A human tests it by typing lines into the process by hand.
2. **The same internals, the third façade.** The REST sidecar (13) wraps
   XdAgentStore.describe/inspect/exportData + the indexed load; MCP wraps THE SAME
   statics. Nothing new is invented — the third wall socket on one power supply.
3. **Zero dependencies.** The JSON-RPC envelope = the hand-rolled read/write over
   XdAgentStore.toJson/fromJson (already in the jar). No MCP SDK — the protocol's v1
   surface used here (initialize/tools/list/tools/call) is a few hundred lines.
4. **The trust boundary inherited.** A `class` parameter resolves against the DECLARED
   classes of the opened folder only; anything else = the JSON-RPC error naming the
   declared set. Read-only surface: no write tool exists in v1 (the memory-writer is
   the separate task 27, decided independently).
5. **The lifecycle**: the open happens at the spawn (the folder from argv), the
   exclusive lock held by this process for its lifetime (the one-writer contract —
   the sidecar/MCP process IS the writer seat holder, read-only), the shutdown on the
   stdin EOF.

## Why

The REST sidecar makes the base reachable by SCRIPTS; MCP makes it reachable by AGENT
RUNTIMES — the channel where «захотели использовать» literally means «добавили строку в
config». Without it we are invisible to the ecosystem that the agent-memory niche
targets.

## Effort

~1 session: the envelope + the five tools + the handshake; the pins = the JSON-RPC
sessions driven through the stdin/stdout streams against a @TempDir base.

## References

- docs/tasks/2.3.0/13-agentsidecar-http.md — the REST sibling (the same internals);
- docs/tasks/2.3.0/27-agent-memory-writer.md — the write-side decision (kept separate);
- https://modelcontextprotocol.io — the protocol spec (the transport and the handshake
  surfaces used).
