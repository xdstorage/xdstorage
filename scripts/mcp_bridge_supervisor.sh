#!/usr/bin/env bash
# THE MCP BRIDGE SUPERVISOR: the mcp-proxy crashes ENTIRELY on the abrupt client
# disconnects mid-SSE (the RuntimeError 'response already completed' family —
# the browser reloads, the diagnostic curls) — this loop respawns it in 2s.
# The bridge = SSE :9900 → stdio XdMcp --write (the gated write proxied to the
# seat-holder's /write via MCP_WRITE_URL — no second writer for the seat).
CP="tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:tools/xdstorage-tools/target/test-classes:examples/task-manager/target/classes:$(cat examples/task-manager/target/cp.txt)"
export MCP_WRITE_URL="http://127.0.0.1:18096/write"
while true; do
  # --pass-environment: without it mcp-proxy sanitizes the child env and drops
  # MCP_WRITE_URL → the child (--write) grabs the seat, dies on the lock, the loop
  uvx mcp-proxy --pass-environment --sse-port 9900 --sse-host 127.0.0.1 -- \
    java -cp "$CP" io.github.xdstorage.tools.XdToolsCli mcp /home/evgeny/xdstore-memory --write
  echo "$(date '+%H:%M:%S') the bridge died — respawn in 2s"
  sleep 2
done
