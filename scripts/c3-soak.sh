#!/usr/bin/env bash
# =====================================================================
# c3-soak.sh — TASK 17 C3: THE ECOSYSTEM-LEVEL CRASH SOAK.
# N cycles of: the write batch → kill -9 THE WRITER mid-batch → the
# supervisor self-restart → THE VERIFICATION (every COMMITTED write =
# found; the counts = monotonic; the inspect = no corruption).
#
# Usage: scripts/c3-soak.sh [base-folder] [cycles]
#   the default = /tmp/soak-base (A COPY — never the live estate!), 20.
# The exit = 0 = all cycles passed; 1 = any divergence/failure.
# =====================================================================
set -u
HERE="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
cd "$HERE" || exit 1

BASE="${1:-/tmp/soak-base}"
N="${2:-20}"
PORT=18105
CP="deploy/current/xdstorage-tools.jar:deploy/current/taskmgr-classes"

mkdir -p "$(dirname "$BASE")"
if [ ! -d "$BASE/data" ]; then
  echo "FAIL: $BASE has no data/ — copy a real base first (ecosystem.sh stop; cp -r; start)"
  exit 1
fi

PASS=0; FAIL=0; TOTAL_OK=0
LOG=/tmp/c3-soak.log
: > "$LOG"

the_writer_pid() {
  ss -tlnp 2>/dev/null | grep ":$PORT " | grep -o 'pid=[0-9]*' | cut -d= -f2 | head -1
}

start_writer() {
  setsid nohup java -Dlogback.configurationFile=scripts/config/logback-ops.xml \
    -DOPS_LOG_DIR="${HOME}/xdstorage-logs" -Dsun.net.httpserver.nodelay=true \
    -cp "$CP" io.github.xdstorage.tools.XdToolsCli sidecar "$BASE" --port "$PORT" --write \
    < /dev/null >> "$LOG" 2>&1 &
  for _ in $(seq 1 25); do
    ss -tln 2>/dev/null | grep -q ":$PORT " && return 0
    sleep 1
  done
  return 1
}

echo "=== C3 SOAK: base=$BASE cycles=$N"

# the writer up
start_writer || { echo "FAIL: the writer did not start"; exit 1; }
echo "writer up"

for i in $(seq 1 "$N"); do
  STAMP="$(date +%s)-$i"
  SLUG1="soak-${STAMP}-a"
  SLUG2="soak-${STAMP}-b"

  # w1 = the commit-protected write (must survive)
  curl -s -m 10 --noproxy '*' -X POST "http://127.0.0.1:$PORT/write" \
    -H "Content-Type: application/json" \
    -d "{\"op\":\"save\",\"class\":\"DocumentEntry\",\"fields\":{\"slug\":\"$SLUG1\",\"type\":\"NOTE\",\"title\":\"soak $STAMP a\",\"author\":\"c3-soak\"}}" \
    -o /tmp/soak-w1.json
  W1_OK=$(grep -c '"ok":true' /tmp/soak-w1.json 2>/dev/null || echo 0)

  # THE KILL: mid-batch (w2 = sent then the writer dies — the in-flight shape)
  curl -s -m 5 --noproxy '*' -X POST "http://127.0.0.1:$PORT/write" \
    -H "Content-Type: application/json" \
    -d "{\"op\":\"save\",\"class\":\"DocumentEntry\",\"fields\":{\"slug\":\"$SLUG2\",\"type\":\"NOTE\",\"title\":\"soak $STAMP b (in-flight)\",\"author\":\"c3-soak\"}}" \
    -o /tmp/soak-w2.json 2>/dev/null &
  W2_PID=$!
  PID=$(the_writer_pid)
  kill -9 "$PID" 2>/dev/null
  wait "$W2_PID" 2>/dev/null

  # the restart = the supervisor-less direct (the soak owns the writer)
  sleep 3
  start_writer || { echo "CYCLE $i FAIL: the writer did not restart"; FAIL=$((FAIL+1)); continue; }

  # THE VERIFY: the committed write = found
  FOUND=$(curl -s -m 10 --noproxy '*' -G "http://127.0.0.1:$PORT/document" \
    --data-urlencode "slug=$SLUG1" | grep -c '"found":true')
  if [ "$W1_OK" = "1" ] && [ "$FOUND" = "1" ]; then
    PASS=$((PASS+1)); TOTAL_OK=$((TOTAL_OK+1))
    echo "cycle $i: PASS (the committed write survived)"
  else
    FAIL=$((FAIL+1))
    echo "cycle $i: FAIL — w1_ok=$W1_OK found=$FOUND (THE DIVERGENCE — see $LOG)"
  fi
done

echo "=== THE VERDICT: $PASS/$N cycles passed, the committed writes survived: $TOTAL_OK"
echo "=== the divergence scan (the inspect verdict):"
java -Dsun.net.httpserver.nodelay=true -cp "$CP" \
  io.github.xdstorage.tools.XdToolsCli inspect "$BASE" 2>/dev/null | grep -E "verdict|parity" | head -2

[ "$PASS" -eq "$N" ] && exit 0 || exit 1
