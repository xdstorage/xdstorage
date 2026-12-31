#!/usr/bin/env bash
# THE ECOSYSTEM LAUNCHER (task 17 A2): the senior-java chain in one command.
#
#   scripts/ecosystem.sh start|stop|status|restart
#
# start = the sidecar supervisor (the writer) → the MCP supervisor → the CORS
# bridge, with the health probes between the legs. stop = THE SUPERVISORS
# FIRST (both kinds — they respawn their legs in 2s otherwise), then the legs,
# then the proxies. status = the process/port inventory + the live probes.
# THE DEDUP: start counts the existing supervisor loops first — the stacked
# loops respawned the legs from the old jar mid-window once (2026-12-28).
set -u

FOLDER="${SENIOR_JAVA_FOLDER:-/home/evgeny/xdstorage-bases/senior-java}"
SIDECAR_PORT=18100
MCP_PORT=9912
CORS_PORT=9913
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT" || exit 1

the_list() { ps -eo pid,cmd | grep -v grep; }

count_supervisors() {
  the_list | grep -c "mcp_bridge_supervisor\.sh $FOLDER" || true
}
count_sidecar_supervisors() {
  the_list | grep -c "sidecar_supervisor\.sh" || true
}

wait_port() { # wait_port <port> <tries>
  local port="$1" tries="$2" i=0
  while [ "$i" -lt "$tries" ]; do
    ss -tln 2>/dev/null | grep -q ":$port " && return 0
    i=$((i + 1)); sleep 1
  done
  return 1
}

do_start() {
  echo "== dedup check =="
  if [ "$(count_supervisors)" -gt 0 ] || [ "$(count_sidecar_supervisors)" -gt 0 ]; then
    echo "supervisor loop(s) already alive — start refused (run stop first or status)"
    exit 1
  fi
  if the_list | grep -q "XdToolsCli sidecar $FOLDER"; then
    echo "a bare sidecar already runs — start refused (stop first)"
    exit 1
  fi

  echo "== leg 1: the sidecar supervisor (the writer) =="
  setsid nohup bash scripts/sidecar_supervisor.sh "$FOLDER" "$SIDECAR_PORT" \
    < /dev/null >> /tmp/sidecar-supervisor.log 2>&1 &
  wait_port "$SIDECAR_PORT" 20 || { echo "FAIL: :$SIDECAR_PORT did not open"; exit 1; }
  echo ":$SIDECAR_PORT up"

  echo "== leg 2: the MCP supervisor (the readOnlyMount + the write relay) =="
  setsid nohup bash scripts/mcp_bridge_supervisor.sh "$FOLDER" "$MCP_PORT" \
    "http://127.0.0.1:$SIDECAR_PORT/write" \
    < /dev/null >> /tmp/mcp-supervisor.log 2>&1 &
  wait_port "$MCP_PORT" 25 || { echo "FAIL: :$MCP_PORT did not open"; exit 1; }
  echo ":$MCP_PORT up"

  echo "== leg 3: the CORS bridge (the browser clients) =="
  # THE FULL URL WITH THE SCHEME — the bare ":9912" built the invalid upstream
  # URL ":9912/mcp" and reset every connection (2026-12-28). python3 -u =
  # the unbuffered log (the buffered log = empty during the diagnosis).
  MCP_UPSTREAM="http://127.0.0.1:$MCP_PORT" MCP_CORS_PORT="$CORS_PORT" \
    setsid nohup python3 -u scripts/mcp_cors_bridge.py \
    < /dev/null > /tmp/cors-9913.log 2>&1 &
  wait_port "$CORS_PORT" 15 || { echo "FAIL: :$CORS_PORT did not open"; exit 1; }
  echo ":$CORS_PORT up"

  do_status
}

do_stop() {
  echo "== stop: the supervisors FIRST (they respawn the legs in 2s) =="
  # THE PATTERNS: grep -F for the folder/port (the awk regex chokes on the
  # slashes in the path), the pipelines = the pid lists to kill
  the_list | grep -F "mcp_bridge_supervisor.sh" | grep -F "$FOLDER" \
    | awk '{print $1}' | xargs -r kill 2>/dev/null
  the_list | grep -F "sidecar_supervisor.sh" \
    | awk '{print $1}' | xargs -r kill 2>/dev/null
  sleep 2
  echo "== the legs =="
  the_list | grep -F "XdToolsCli" | grep -F "$FOLDER" \
    | grep -E "sidecar| mcp " | awk '{print $1}' | xargs -r kill 2>/dev/null
  the_list | grep -F "mcp-proxy" | grep -F "$MCP_PORT" \
    | awk '{print $1}' | xargs -r kill 2>/dev/null
  the_list | grep -F "mcp_cors_bridge.py" \
    | awk '{print $1}' | xargs -r kill 2>/dev/null
  sleep 3
  # the force pass for anything stubborn
  the_list | grep -F "XdToolsCli" | grep -F "$FOLDER" \
    | grep -E "sidecar| mcp " | awk '{print $1}' | xargs -r kill -9 2>/dev/null
  the_list | grep -F "mcp_cors_bridge.py" \
    | awk '{print $1}' | xargs -r kill -9 2>/dev/null
  sleep 1
  local left
  left=$(the_list | grep -cE "XdToolsCli|mcp_bridge_supervisor|sidecar_supervisor|mcp-proxy|mcp_cors_bridge" || true)
  echo "processes left: $left"
  [ "$left" -eq 0 ] && echo "STOPPED clean" || echo "WARNING: the leftovers above"
}

do_status() {
  echo "== processes =="
  echo "sidecar supervisors: $(count_sidecar_supervisors)"
  echo "mcp supervisors:     $(count_supervisors)"
  echo "java legs:           $(the_list | grep -F 'XdToolsCli' | grep -F "$FOLDER" | grep -cE 'sidecar| mcp ' || true)"
  echo "cors bridge:         $(the_list | grep -c 'mcp_cors_bridge\.py' || true)"
  echo "== ports =="
  for p in "$SIDECAR_PORT" "$MCP_PORT" "$CORS_PORT"; do
    ss -tln 2>/dev/null | grep -q ":$p " && echo ":$p LISTENING" || echo ":$p down"
  done
  echo "== probes =="
  timeout 5 curl -s "http://127.0.0.1:$SIDECAR_PORT/fts-status?class=io.github.xdstorage.model.DocumentEntry" \
    | head -c 90 && echo
  timeout 5 curl -s --noproxy '*' -X POST "http://127.0.0.1:$CORS_PORT/mcp" \
    -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"eco","version":"1"}}}' \
    -o /dev/null -w "MCP via CORS: http=%{http_code}\n"
}

do_deploy() {
  # A3: assemble deploy/current from the build outputs. The previous current
  # = preserved as deploy/<utc-timestamp> (the rollback = move it back).
  # THE RUNTIME NEVER USES target/ OR .m2 when deploy/current exists —
  # the supervisors prefer it (the versioned deployment layout).
  local jar="tools/xdstorage-tools/target/xdstorage-tools-2.4.0.jar"
  if [ ! -f "$jar" ]; then
    echo "FAIL: the tools jar is not built —"
    echo "  mvn -f tools/xdstorage-tools/pom.xml package -DskipTests"
    exit 1
  fi
  mkdir -p deploy
  if [ -d deploy/current ]; then
    local ts
    ts=$(date -u +%Y%m%d-%H%M%S)
    mv deploy/current "deploy/$ts"
    echo "the previous deployment preserved: deploy/$ts (the rollback = move back + restart)"
  fi
  mkdir -p deploy/current/taskmgr-classes deploy/current/test-classes deploy/current/libs
  cp "$jar" deploy/current/xdstorage-tools.jar
  cp -r examples/task-manager/target/classes/. deploy/current/taskmgr-classes/ 2>/dev/null || true
  # THE FULL RUNTIME CLOSURE — the .m2 and target/ never serve the production:
  # the test-classes (the legacy CP member) + the cp.txt jars copied into libs/
  cp -r tools/xdstorage-tools/target/test-classes/. deploy/current/test-classes/ 2>/dev/null || true
  if [ -f examples/task-manager/target/cp.txt ]; then
    tr ':' '\n' < examples/task-manager/target/cp.txt | while read -r lib; do
      [ -f "$lib" ] && cp "$lib" deploy/current/libs/
    done
  fi
  # B2: the ops log config rides the deployment
  cp scripts/config/logback-ops.xml deploy/current/logback-ops.xml
  # B2: THE PROVIDER SWAP — the tools jar ships the NOP SLF4J provider
  # (DATACLI 83: the CLI = silent). The DAEMONS = the opposite contract: the
  # ops logs. Strip the NOP service registration from the DEPLOYED jar — the
  # logback provider (libs/logback-classic) becomes the backend and the ops
  # logback config applies. The source jar = untouched (the CLI stays quiet).
  python3 - <<'PYEOF'
import zipfile
jar = 'deploy/current/xdstorage-tools.jar'
src_jar = zipfile.ZipFile(jar)
entries = [i for i in src_jar.namelist()
           if not i.startswith('META-INF/services/org.slf4j.spi.SLF4JServiceProvider')]
data = {i: src_jar.read(i) for i in entries}
src_jar.close()
out = zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED)
for i, b in data.items():
    out.writestr(i, b)
out.close()
print('the NOP SLF4J provider stripped from the deployed jar')
PYEOF
  {
    echo "version: $(git log -1 --format=%h 2>/dev/null || echo unknown)"
    echo "built:   $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
    echo "source:  $jar"
  } > deploy/current/VERSION
  echo "deploy/current assembled: $(tr '\n' ' ' < deploy/current/VERSION)"
  echo "the upgrade = deploy (this) + restart; the rollback = move deploy/<ts> back to deploy/current + restart"
}

do_backup() {
  # TASK 17 C1: THE BACKUP — the HOT record-file snapshot (the lock-free: the
  # export-data = the pure file reader, no storage open, no stop needed) +
  # the QUIESCENT backupTo layer at the stop windows (restart --with-backup =
  # the full-fidelity folder copy). THE FRESHNESS BOUNDARY: the record-file
  # snapshot = the base state minus the UN-FOLDED journals — the staleness =
  # /metrics journalBytes (the alert = the fold lag). The restore = the
  # import-data (the drill = scripts/restore-drill.sh). The rotation = keep
  # BACKUP_KEEP (7); the offsite = BACKUP_OFFSITE_DIR (the operator's move).
  local root="${BACKUP_ROOT:-$HOME/xdstorage-backups}"
  local ts
  ts=$(date -u +%Y%m%d-%H%M%S)
  local dest="$root/snapshot-$ts"
  mkdir -p "$dest"
  local jar
  jar=$(ls tools/xdstorage-tools/target/xdstorage-tools-*.jar 2>/dev/null | head -1)
  [ -f "$jar" ] || { echo "FAIL: the tools jar missing"; exit 1; }

  echo "== the HOT snapshot (the record-file read, the lock-free) → $dest =="
  if java -Dlogback.configurationFile=scripts/config/logback-ops.xml \
      -DOPS_LOG_DIR="${HOME}/xdstorage-logs" -cp "$jar" \
      io.github.xdstorage.tools.XdToolsCli export-data "$FOLDER" "$dest/export-data.json" \
      2>&1 | grep -q "export-data written"; then
    echo "  ✓ export-data.json written"
  else
    echo "  ✗ the export FAILED"; rm -rf "$dest"; exit 1
  fi

  # THE FRESHNESS: the journal bytes at the snapshot moment = the un-folded
  # writes NOT in this snapshot (the honest boundary in the manifest)
  local lag
  lag=$(curl -sf -m 5 "http://127.0.0.1:$SIDECAR_PORT/metrics" 2>/dev/null \
    | python3 -c "
import json,sys
try:
    print(json.dumps(json.load(sys.stdin).get('journalBytes', {})))
except Exception:
    print('{}')
" 2>/dev/null)
  cat > "$dest/MANIFEST" <<MAN
type: hot-record-file-snapshot
taken: $ts
base: $FOLDER
freshness: the base state minus the un-folded journals (the fold lag at the take:)
journalBytes: $lag
restore: scripts/restore-drill.sh $dest
MAN
  cat "$dest/MANIFEST"

  # THE ROTATION: keep the last BACKUP_KEEP (7)
  local keep="${BACKUP_KEEP:-7}"
  ls -1dt "$root"/snapshot-* 2>/dev/null | tail -n +$((keep + 1)) | while read -r old; do
    rm -rf "$old" && echo "rotated: $old"
  done
  if [ -n "${BACKUP_OFFSITE_DIR:-}" ]; then
    mkdir -p "$BACKUP_OFFSITE_DIR"
    cp -r "$dest" "$BACKUP_OFFSITE_DIR/" && echo "offsite copy: $BACKUP_OFFSITE_DIR/"
  fi
  echo "done: $dest"
}

case "${1:-}" in
  start)   do_start ;;
  stop)    do_stop ;;
  status)  do_status ;;
  deploy)  do_deploy ;;
  backup)  do_backup ;;
  restart)
    if [ "${2:-}" = "--with-backup" ]; then
      do_stop
      do_backup
      do_start
    else
      do_stop; do_start
    fi ;;
  *) echo "usage: scripts/ecosystem.sh start|stop|status|restart|deploy|backup"; exit 2 ;;
esac
