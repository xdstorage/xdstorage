#!/usr/bin/env bash
# THE MCP BRIDGE SUPERVISOR: the mcp-proxy crashes ENTIRELY on the abrupt client
# disconnects mid-SSE (the RuntimeError 'response already completed' family —
# the browser reloads, the diagnostic curls) — this loop respawns it in 2s.
# The bridge = SSE :9900 → stdio XdMcp --write (the gated write proxied to the
# seat-holder's /write via MCP_WRITE_URL — no second writer for the seat).
# 85-era PARAMETERIZED: the args = [folder] [sse-port] [write-url], the defaults =
# the KB base on :9900 with the write seat at :18096. The SECOND base example:
#   bash scripts/mcp_bridge_supervisor.sh /home/evgeny/xdstorage-bases/apocalipsis 9902 http://127.0.0.1:18098/write
FOLDER="${1:-/home/evgeny/xdstore-kb}"
SSE_PORT="${2:-9900}"
WRITE_URL="${3:-http://127.0.0.1:18096/write}"
# THE DEPLOYMENT LAYOUT (task 17 A3): deploy/current = the versioned runtime
# preferred over the build dirs + the .m2; the fallback = the legacy CP (the
# dev mode / the other estates without a deployment).
if [ -f "deploy/current/xdstorage-tools.jar" ]; then
  CP="deploy/current/xdstorage-tools.jar:deploy/current/libs/*:deploy/current/test-classes:deploy/current/taskmgr-classes"
else
  CP="tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:tools/xdstorage-tools/target/test-classes:examples/task-manager/target/classes:$(cat examples/task-manager/target/cp.txt)"
fi
export MCP_WRITE_URL="$WRITE_URL"
LOG_CONFIG="scripts/config/logback-ops.xml"
[ -f "deploy/current/logback-ops.xml" ] && LOG_CONFIG="deploy/current/logback-ops.xml"
mkdir -p "${HOME}/xdstorage-logs"
while true; do
  # --pass-environment: without it mcp-proxy sanitizes the child env and drops
  # MCP_WRITE_URL → the child (--write) grabs the seat, dies on the lock, the loop
  uvx mcp-proxy --pass-environment --sse-port "$SSE_PORT" --sse-host 127.0.0.1 -- \
    java -Dlogback.configurationFile="$LOG_CONFIG" -DOPS_LOG_DIR="${HOME}/xdstorage-logs" \
    -cp "$CP" io.github.xdstorage.tools.XdToolsCli mcp "$FOLDER" --write
  echo "$(date '+%H:%M:%S') the bridge died — respawn in 2s"
  sleep 2
done
