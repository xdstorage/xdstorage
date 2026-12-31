#!/usr/bin/env bash
# THE SIDECAR SUPERVISOR (task 17 A1): the single writer (the seat holder)
# restarts on death. The OS file lock (.xdstorage.lock) dies with the process —
# no stale-lock cleanup needed; the restart opens the base and the recovery
# folds replay the journals. THE ORDER: kill the supervisors first in any
# shutdown (this loop respawns in 2s otherwise).
#
# Usage: scripts/sidecar_supervisor.sh [folder] [port]
#   defaults = the senior-java estate on :18100

FOLDER="${1:-/home/evgeny/xdstorage-bases/senior-java}"
PORT="${2:-18100}"

# THE DEPLOYMENT LAYOUT (task 17 A3): deploy/current = the versioned runtime
# (assembled by scripts/ecosystem.sh deploy) — preferred over the build dirs;
# the fallback = the build outputs (the dev mode).
if [ -f "deploy/current/xdstorage-tools.jar" ]; then
  CP="deploy/current/xdstorage-tools.jar:deploy/current/taskmgr-classes"
else
  CP="tools/xdstorage-tools/target/xdstorage-tools-2.4.0.jar:examples/task-manager/target/classes"
fi

# run from the repo root (the relative classpath)
cd "$(dirname "$0")/.." || exit 1

LOG_CONFIG="scripts/config/logback-ops.xml"
[ -f "deploy/current/logback-ops.xml" ] && LOG_CONFIG="deploy/current/logback-ops.xml"
mkdir -p "${HOME}/xdstorage-logs"
# --allow-export (task 17 C1): the /export route = THE OPERATOR'S BACKUP
# SURFACE (the hot snapshots). The gate exists against the AGENT-context
# flood — the agents use the cheap family; the backups ask explicitly,
# one class at a time.
while true; do
  java -Dlogback.configurationFile="$LOG_CONFIG" -DOPS_LOG_DIR="${HOME}/xdstorage-logs" \
    -Dsun.net.httpserver.nodelay=true -cp "$CP" \
    io.github.xdstorage.tools.XdToolsCli sidecar "$FOLDER" --port "$PORT" --write --allow-export
  echo "$(date '+%H:%M:%S') the sidecar died — respawn in 2s"
  sleep 2
done
