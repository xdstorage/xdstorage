#!/usr/bin/env bash
#
# xdsidecar — the launcher for the xdstorage read-only HTTP sidecar (AGENTSIDECAR/MCPGATE/SHELLQL).
#
#   ./scripts/xdsidecar.sh <app-dir> <folder> [extra args…]
#
# <app-dir> = a built application folder (examples/task-manager, examples/task-board):
# the script assembles the classpath (the shaded tools jar + the app's classes + the
# app's dependencies) so the ENTITY CLASSES of the base are on it — the tools' contract.
# The extra args pass through: --write (the sidecar/the mcp), --port N, --bind ADDR.

set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
app_dir="${1:?usage: xdsidecar.sh <app-dir> <folder> [extra args…] — the built application folder}"
folder="${2:?usage: xdsidecar.sh <app-dir> <folder> [extra args…]}"
shift 2

jar="$here/tools/xdstorage-tools/target/xdstorage-tools-*.jar"
ls $jar >/dev/null 2>&1 || { echo "xdsidecar: the tools jar missing — building it" >&2; (cd "$here" && mvn -q -f tools/xdstorage-tools package -DskipTests); }
cp_txt="$app_dir/target/cp.txt"
[ -f "$cp_txt" ] || mvn -q -f "$app_dir" dependency:build-classpath -Dmdep.outputFile=target/cp.txt

exec java -Dsun.net.httpserver.nodelay=true -cp "$(ls $jar):$app_dir/target/classes:$(cat $cp_txt)"     io.github.xdstorage.tools.XdToolsCli sidecar "$folder" "$@"
