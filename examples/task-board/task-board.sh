#!/usr/bin/env bash
#
# xdstorage Task Board — runs the application from anywhere.
#
#   ./task-board.sh COMMAND [options]        one command (see `help`)
#   ./task-board.sh                          the interactive shell
#   ./task-board.sh gui                      the window
#
# Requires Java 17+ on PATH. The jar is built on the first run (needs Maven and the engine in
# the local repository — see README.md).
#
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
jar="$here/target/task-board.jar"

if [ ! -f "$jar" ]; then
    echo "task-board: $jar is missing — building it" >&2
    (cd "$here" && mvn -B -q package -DskipTests)
fi

exec java -jar "$jar" "$@"
