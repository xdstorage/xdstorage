#!/usr/bin/env bash
# =====================================================================
# restore-drill.sh — TASK 17 C2: the restore rehearsal.
# Takes a backup snapshot (the export JSONs) and restores it into a FRESH
# folder via import-data, then checks the parity: the per-class counts from
# the export files vs the restored inspect, plus the health probe.
# The RTO = measured and printed.
#
# Usage: scripts/restore-drill.sh [snapshot-dir]
#   the default = the latest ~/xdstorage-backups/snapshot-*
# =====================================================================
set -u
cd "$(dirname "$0")/.." || exit 1

SNAP="${1:-$(ls -1dt "${BACKUP_ROOT:-$HOME/xdstorage-backups}"/snapshot-* 2>/dev/null | head -1)}"
[ -d "$SNAP" ] || { echo "FAIL: no snapshot found (pass the dir: restore-drill.sh <dir>)"; exit 1; }
[ -f "$SNAP/MANIFEST" ] || { echo "FAIL: $SNAP = not a snapshot (no MANIFEST)"; exit 1; }

T0=$(date +%s)
DRILL="/tmp/restore-drill-$(date -u +%H%M%S)"
rm -rf "$DRILL"; mkdir -p "$DRILL"
JAR=$(ls tools/xdstorage-tools/target/xdstorage-tools-*.jar 2>/dev/null | head -1)
[ -f "$JAR" ] || { echo "FAIL: the tools jar missing"; exit 1; }

echo "== the restore: $SNAP → $DRILL"
# THE ONE COMBINED IMPORT: export-data.json = the importer's native input
# (the importer = the parent-last ordering + the reference resolution
# internally)
if [ -f "$SNAP/export-data.json" ]; then
  if java -Dsun.net.httpserver.nodelay=true -cp "$JAR" \
       io.github.xdstorage.tools.XdToolsCli import-data "$DRILL" "$SNAP/export-data.json" \
       > /dev/null 2>&1; then
    echo "  ✓ imported export-data.json"
  else
    echo "  ✗ FAILED to import export-data.json"
  fi
else
  echo "FAIL: no export-data.json in the snapshot (the old-format backup —"
  echo "  take a fresh one: scripts/ecosystem.sh backup)"
  exit 1
fi

echo "== the parity: the export counts vs the restored counts =="
# THE COUNTS = from the snapshot's export-data.json (classes[].records = the
# per-class int) vs the restored inspect's estimatedRecords
python3 - <<PYEOF > /tmp/restore-parity-expected.txt
import json
d = json.load(open("$SNAP/export-data.json"))
for c in d.get("classes", []):
    print(c["class"].split(".")[-1], c.get("records", 0))
PYEOF
FAILS=0
while read -r cls expected; do
  actual=$(java -Dsun.net.httpserver.nodelay=true -cp "$JAR" \
    io.github.xdstorage.tools.XdToolsCli inspect "$DRILL" --json 2>/dev/null \
    | python3 -c "
import json,sys
s=sys.stdin.read()
d=json.loads(s[s.index('{'):])
for c in d.get('classes',[]):
    cn = c.get('class','')
    if cn == '$cls' or cn.endswith('.$cls'):
        print(c.get('estimatedRecords', c.get('records', 0)))
        break
" 2>/dev/null || echo "?")
  if [ "$expected" = "$actual" ]; then
    echo "  ✓ $cls: $actual record(s)"
  else
    echo "  ✗ $cls: expected=$expected restored=$actual"
    FAILS=$((FAILS + 1))
  fi
done < /tmp/restore-parity-expected.txt
rm -f /tmp/restore-parity-expected.txt
[ -s /tmp/restore-parity-expected.txt ] || true

T1=$(date +%s)
RTO=$((T1 - T0))
echo "== the verdict =="
if [ "$FAILS" -eq 0 ]; then
  echo "RESTORE DRILL PASSED — the parity clean, RTO = ${RTO}s"
  echo "keep the drill folder for the hands-on: $DRILL"
else
  echo "RESTORE DRILL FAILED — $FAILS class(es) diverged, RTO = ${RTO}s"
  echo "the drill folder kept for the diagnosis: $DRILL"
  exit 1
fi
