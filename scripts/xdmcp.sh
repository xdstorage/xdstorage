#!/usr/bin/env bash
#
# xdmcp — the launcher for the xdstorage MCP-over-stdio server (AGENTSIDECAR/MCPGATE/SHELLQL).
#
#   ./scripts/xdmcp.sh memory <folder> [extra args…]     — THE SHARED KNOWLEDGE BASE
#   ./scripts/xdmcp.sh <app-dir> <folder> [extra args…]  — an application base
#
# <app-dir> = a built application folder (examples/task-manager, examples/task-board):
# the script assembles the classpath (the shaded tools jar + the app's classes + the
# app's dependencies) so the ENTITY CLASSES of the base are on it — the tools' contract.
# "memory" = the shared knowledge base (MemoryEntry + the task graph): the classpath
# carries the tools jar + the entity classes (the test tree) + the deps, and --write
# relays to the seat-holder's /write (MCP_WRITE_URL defaults to the loopback sidecar)
# — the multi-agent write path: MANY agents, ONE writer (the sidecar), no seat races.
# The extra args pass through: --write (the sidecar/the mcp), --port N, --bind ADDR.

set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
app_dir="${1:?usage: xdmcp.sh memory|<app-dir> <folder> [extra args…] }"
folder="${2:?usage: xdmcp.sh memory|<app-dir> <folder> [extra args…] }"
shift 2

jar="$here/tools/xdstorage-tools/target/xdstorage-tools-*.jar"
ls $jar >/dev/null 2>&1 || { echo "xdmcp: the tools jar missing — building it" >&2; (cd "$here" && mvn -q -f tools/xdstorage-tools package -DskipTests); }

if [ "$app_dir" = "memory" ]; then
  # THE SHARED KNOWLEDGE BASE: the entities = the tools main tree (MemoryEntry)
  # + the task graph (the test tree) — the same FULL_CP the sidecar and the bridges run.
  tm="$here/examples/task-manager"
  [ -f "$tm/target/cp.txt" ] || mvn -q -f "$tm" dependency:build-classpath -Dmdep.outputFile=target/cp.txt
  full_cp="$(ls $jar):$tm/target/test-classes:$tm/target/classes:$(cat $tm/target/cp.txt)"
  if printf '%s\n' "$*" | grep -q -- '--write'; then
    # THE MULTI-AGENT WRITE PATH: relay to the seat-holder (the sidecar :18096)
    # unless the operator points elsewhere — never a second writer competing for the seat.
    export MCP_WRITE_URL="${MCP_WRITE_URL:-http://127.0.0.1:18096/write}"
  fi
  exec java -cp "$full_cp" io.github.xdstorage.tools.XdToolsCli mcp "$folder" "$@"
fi

cp_txt="$app_dir/target/cp.txt"
[ -f "$cp_txt" ] || mvn -q -f "$app_dir" dependency:build-classpath -Dmdep.outputFile=target/cp.txt

exec java -cp "$(ls $jar):$app_dir/target/classes:$(cat $cp_txt)"     io.github.xdstorage.tools.XdToolsCli mcp "$folder" "$@"
