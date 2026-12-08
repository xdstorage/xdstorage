#!/usr/bin/env bash
# SolarView — the Swing host + the JavaFX 3D scene over the example's base.
# JavaFX is PROVIDED-scoped (kept out of the shaded CLI jar), so the viewer runs on the
# dependency classpath, where JavaFX finds its native libraries in the classifier jars.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CLASSES="$HERE/target/classes"
CP_FILE="$HERE/target/view-classpath.txt"

[ -d "$CLASSES/solarsys/view" ] || { echo "no classes — run: mvn -q clean package" >&2; exit 1; }
[ -f "$CP_FILE" ] || mvn -q -f "$HERE/pom.xml" dependency:build-classpath -Dmdep.outputFile="$CP_FILE"

# the base next to src/ by default; SOLAR_VIEW_DATA overrides (the absolute-path lesson)
export SOLAR_DATA="${SOLAR_VIEW_DATA:-$HERE/storage}"

exec java -cp "$CLASSES:$(cat "$CP_FILE")" solarsys.view.SolarView "$@"
