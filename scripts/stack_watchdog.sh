#!/usr/bin/env bash
# =====================================================================
# stack_watchdog.sh — СТРАЖ MCP-СТЕКА (ECOSTAB 46): глубокие пробы,
# зомби-гигиена, эскалация crash-loop, stale-jar guard.
#
# ЗАПУСК:
#   stack_watchdog.sh                 — петля каждые 60с (daemon, по умолчанию)
#   stack_watchdog.sh once            — один цикл (для drill и CI)
#   stack_watchdog.sh status          — состояние (карантины, счётчики)
#   stack_watchdog.sh clear-quarantine <service>  — снять карантин вручную
#
# СЛОИ (ECOSTAB, docs/tasks/2.3.0/46-ecosystem-stability.md):
#   1. DEEP HEALTH — HTTP-проба реального ответа (порт вверх, сервис мёртв =
#      детект + SIGTERM + рестарт). Sidecar: /health с JSON-ok. CORS: /mcp
#      initialize с serverInfo (end-to-end через мост). Webui: страница.
#      Bridge: живость supervisor-процесса (он сам владелец crash-loop прокси).
#   2. ZOMBIE HYGIENE — дубликаты sidecar/mcp на одну папку: старший убит
#      (приоритет seat-holder'у), сироты-драйверы доложены громко. Kill
#      дисциплина: только по PID из ps с [.]-скобками в grep.
#   3. CRASH-LOOP ESCALATION — счётчик рестартов per-service (в
#      /tmp/stack-watchdog-state): ≥5 рестартов за 900с без стабильного окна
#      300с → КАРАНТИН (/tmp/stack-quarantine-<service>), рестарты прекращены,
#      снять только clear-quarantine.
#   4. STALE-JAR GUARD — mtime jar'а vs время старта процесса: дрейф = строка
#      STALE-JAR в логе (рестарт и есть лечение).
#   5. BACKUP — вне стража: run_all.sh --with-backup (backupTo перед стартом,
#      ротация = хранить 7).
#
# ПРАВИЛА: никаких pkill по имени; kill только по PID; живое здоровое не
# трогается; одна итерация = один проход.
# =====================================================================
set -u
cd "$(dirname "$(readlink -f "$0")")/.."

LOG=/tmp/stack-watchdog.log
STATE=/tmp/stack-watchdog-state
QUAR_PREFIX=/tmp/stack-quarantine
# A4.5 RE-POINT (2026-12-28): the ports/folder = the SENIOR-JAVA estate
# (the old defaults = the dead KB era 18096/9900/9901). The env overrides =
# for the other estates.
SIDECAR_PORT="${SIDECAR_PORT:-18100}"
BRIDGE_PORT="${BRIDGE_PORT:-9912}"
CORS_PORT="${CORS_PORT:-9913}"
BASE="${BASE:-/home/evgeny/xdstorage-bases/senior-java}"
SEAT_URL="${SEAT_URL:-http://127.0.0.1:$SIDECAR_PORT/write}"
MAX_RESTARTS=5
WINDOW=900        # 15 min
STABLE_UP=300     # 5 min

mkdir -p "$STATE"

log() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOG"; }

port_up() { ss -tln 2>/dev/null | grep -q ":$1 "; }

# ── DEEP HEALTH PROBES ──────────────────────────────────────────────────────
# каждая: 0 = жив и отвечает, 1 = порт вверх но мёртв / мёртв целиком

deep_sidecar() {
  curl -sf -m 8 "http://127.0.0.1:$SIDECAR_PORT/health" 2>/dev/null | grep -q '"ok":true'
}

deep_cors() {
  # end-to-end: initialize через CORS-обёртку до stdio-MCP
  curl -sf -m 8 -X POST "http://127.0.0.1:$CORS_PORT/mcp" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"watchdog","version":"1"}}}' \
    2>/dev/null | grep -q '"serverInfo"'
}

deep_webui() {
  # A4.5: the senior-java estate carries NO webui leg — the probe = honest false
  return 1
}

bridge_supervisor_alive() {
  ps -eo pid,cmd | grep '[m]cp_bridge_supervisor.sh' > /dev/null
}

deep_bridge() {
  # мост = supervisor-цикл: живость процесса + порт вверх. SSE-поток сам по
  # себе curl'ом до конца не читается — глубокая проба моста = CORS end-to-end
  # (она проксирует initialize до stdio-MCP через мост).
  deep_cors
}

# ── QUARANTINE / CRASH-LOOP ─────────────────────────────────────────────────

quarantine_file() { echo "$QUAR_PREFIX-$1"; }

is_quarantined() { [ -f "$(quarantine_file "$1")" ]; }

mark_restart() {
  local svc="$1"
  local now nows
  now=$(date +%s); nows=$(date '+%Y-%m-%d %H:%M:%S')
  mkdir -p "$STATE"
  echo "$now" >> "$STATE/$svc.restarts"
  # окно: оставить только отметки свежее WINDOW
  local cutoff=$((now - WINDOW))
  local tmp="$STATE/$svc.restarts.tmp"
  awk -v c="$cutoff" '$1 >= c' "$STATE/$svc.restarts" > "$tmp" 2>/dev/null && mv "$tmp" "$STATE/$svc.restarts"
  local count
  count=$(wc -l < "$STATE/$svc.restarts" 2>/dev/null || echo 0)
  if [ "$count" -ge "$MAX_RESTARTS" ]; then
    touch "$(quarantine_file "$svc")"
    log "ESCALATION: $svc — $count рестартов за ${WINDOW}с → КАРАНТИН ($(quarantine_file "$svc")). Рестарты прекращены. Снять: stack_watchdog.sh clear-quarantine $svc"
  fi
  log "restart marked: $svc attempt #$count at $nows"
}

mark_stable() {
  local svc="$1"
  if [ -s "$STATE/$svc.restarts" ]; then
    rm -f "$STATE/$svc.restarts"
    log "stable: $svc — счётчик рестартов сброшен (успешная глубокая проба после стабильного окна)"
  fi
}

clear_quarantine() {
  local svc="$1"
  rm -f "$(quarantine_file "$svc")" "$STATE/$svc.restarts"
  log "quarantine cleared: $svc (вручную)"
}

# ── STALE-JAR GUARD ─────────────────────────────────────────────────────────

stale_jar_line() {
  # $1 = PID процесса, $2 = подпись для лога
  local jar
  jar=$(ls tools/xdstorage-tools/target/xdstorage-tools-*.jar 2>/dev/null | head -1)
  [ -z "$jar" ] && return 0
  local jar_mtime proc_start
  jar_mtime=$(stat -c %Y "$jar" 2>/dev/null || echo 0)
  proc_start=$(ps -o lstart= -p "$1" 2>/dev/null)
  [ -z "$proc_start" ] && return 0
  proc_start=$(date -d "$proc_start" +%s 2>/dev/null || echo 0)
  [ "$proc_start" -eq 0 ] && return 0
  if [ "$jar_mtime" -gt "$proc_start" ]; then
    log "STALE-JAR: $2 — jar пересобран ($jar_mtime) ПОСЛЕ старта процесса ($proc_start); рестарт обновит код"
  fi
}

# ── ZOMBIE HYGIENE ──────────────────────────────────────────────────────────

zombie_audit() {
  # дубликаты sidecar на одну папку: старший убит, младший (seat) живёт
  local pids p first
  pids=$(ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}')
  local count
  count=$(echo "$pids" | grep -c . 2>/dev/null || echo 0)
  if [ "$count" -gt 1 ]; then
    first=$(echo "$pids" | head -1)
    kill "$first" 2>/dev/null && log "ZOMBIE: дубликат sidecar — старший PID $first убит (остался seat-holder)"
  fi
  # дубликаты supervisor'а моста (два цикла = два ребёнка на :9900 = конфликт)
  pids=$(ps -eo pid,cmd | grep '[m]cp_bridge_supervisor.sh' | awk '{print $1}')
  count=$(echo "$pids" | grep -c . 2>/dev/null || echo 0)
  if [ "$count" -gt 1 ]; then
    first=$(echo "$pids" | head -1)
    kill "$first" 2>/dev/null && log "ZOMBIE: дубликат bridge supervisor — старший PID $first убит"
  fi
  # сироты: java XdToolsCli вне seat/моста (fill/load драйверы) — доложить
  local orphans
  orphans=$(ps -eo pid,cmd | grep '[X]dToolsCli' | grep -v 'sidecar\|mcp\b\|shell\|backup\|verify' | wc -l)
  if [ "$orphans" -gt 0 ]; then
    log "ORPHANS: $orphans посторонних XdToolsCli-процессов против баз (проверь ps -ef | grep [X]dToolsCli)"
  fi
}

# ── СЕРВИСНЫЕ ДЕЙСТВИЯ (рестарты) ───────────────────────────────────────────

restart_sidecar() {
  # A4.5: the writer = under sidecar_supervisor.sh (task 17 A1) — the kill =
  # the loop's job to respawn (the OS lock dies with the process, the restart
  # = the recovery folds). If the loop is NOT running, the ecosystem launcher
  # brings the whole stack up (the dedup = honest).
  ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}' | while read -r p; do
    kill "$p" 2>/dev/null
  done
  sleep 6
  if ! port_up "$SIDECAR_PORT"; then
    bash scripts/ecosystem.sh start >> "$LOG" 2>&1
  fi
}

restart_bridge() {
  ps -eo pid,cmd | grep -E '[u]vx mcp-proxy|[X]dToolsCli mcp' | \
    grep -F "$BASE" | awk '{print $1}' | while read -r p; do kill "$p" 2>/dev/null; done
  ps -eo pid,cmd | grep '[m]cp_bridge_supervisor.sh' | grep -F "$BASE" \
    | awk '{print $1}' | xargs -r kill 2>/dev/null
  sleep 2
  nohup bash scripts/mcp_bridge_supervisor.sh "$BASE" "$BRIDGE_PORT" "$SEAT_URL" >> "$LOG" 2>&1 &
  sleep 10
}

restart_cors() {
  ps -eo pid,cmd | grep '[m]cp_cors_bridge.py' | awk '{print $1}' | xargs -r kill 2>/dev/null
  sleep 1
  # THE FULL URL WITH THE SCHEME + -u (the lessons of 2026-12-28)
  MCP_UPSTREAM="http://127.0.0.1:$BRIDGE_PORT" MCP_CORS_PORT="$CORS_PORT" \
    nohup python3 -u scripts/mcp_cors_bridge.py >> /tmp/cors-9913.log 2>&1 &
  sleep 4
}

restart_webui() {
  # A4.5: no webui leg on this estate — nothing to restart
  :
}

# ── ALERTS (task 17 B3) ────────────────────────────────────────────────────
# The conditions + the episode-dedup flags: one ALERT per episode (the flag
# lives until the condition clears), the optional webhook (ALERT_WEBHOOK_URL),
# the thresholds = the env-tunable (the drill mode = set them small).
ALERT_DIR=/tmp/stack-alerts
ALERT_JOURNAL_BYTES="${ALERT_JOURNAL_BYTES:-5242880}"   # 5MB per-class journal
ALERT_WRITE_AVG_MS="${ALERT_WRITE_AVG_MS:-500}"
ALERT_RELAY_RATE_MIN="${ALERT_RELAY_RATE_MIN:-3}"        # the failures per minute

alert() { # alert <name> <message>
  local name="$1" msg="$2"
  mkdir -p "$ALERT_DIR"
  [ -f "$ALERT_DIR/$name" ] && return 0   # the episode already firing
  touch "$ALERT_DIR/$name"
  log "ALERT: $name — $msg"
  if [ -n "${ALERT_WEBHOOK_URL:-}" ]; then
    curl -sf -m 5 -X POST "$ALERT_WEBHOOK_URL" -H "Content-Type: application/json" \
      -d "{\"alert\":\"$name\",\"message\":\"$msg\"}" > /dev/null 2>&1 || true
  fi
}

clear_alert() {
  if [ -f "$ALERT_DIR/$1" ]; then
    rm -f "$ALERT_DIR/$1"
    log "alert cleared: $1"
  fi
}

metrics_json() {
  timeout 6 curl -sf -m 5 "http://127.0.0.1:$SIDECAR_PORT/metrics" 2>/dev/null
}

alert_cycle() {
  mkdir -p "$ALERT_DIR"
  local metrics
  metrics=$(metrics_json)
  if [ -z "$metrics" ]; then
    # the writer down = the leg check above handles the restart; the flag =
    # the metric-source alert only
    alert "metrics-unreachable" "/metrics не отвечает — писатель мёртв или занят"
    return
  fi
  clear_alert metrics-unreachable

  # THE FOLD LAG: any class journal over the threshold = the writes awaiting
  # the fold too long (the fold threshold = 500 docs; the journal growth =
  # the honest proxy without the engine exposure)
  local over
  over=$(echo "$metrics" | python3 -c "
import json,sys
d=json.load(sys.stdin)
for cls,b in (d.get('journalBytes') or {}).items():
    if isinstance(b,int) and b > int('$ALERT_JOURNAL_BYTES'):
        print(cls+':'+str(b))
" 2>/dev/null)
  if [ -n "$over" ]; then
    while IFS= read -r pair; do
      local cls="${pair%%:*}" b="${pair##*:}"
      alert "fold-lag-$cls" "журнал класса $cls = $b байт > $ALERT_JOURNAL_BYTES — лаг фолда (записи ждут слияния)"
    done <<< "$over"
  else
    # the clear = no class over: drop the stale fold-lag flags
    for f in "$ALERT_DIR"/fold-lag-*; do
      [ -f "$f" ] && { rm -f "$f"; log "alert cleared: $(basename "$f")"; }
    done
  fi

  # THE WRITE LATENCY: the honest avg over the budget
  local avg
  avg=$(echo "$metrics" | python3 -c "
import json,sys
print(json.load(sys.stdin).get('write',{}).get('avgMs',0))
" 2>/dev/null)
  if [ -n "$avg" ] && [ "$avg" -gt "$ALERT_WRITE_AVG_MS" ]; then
    alert "write-latency" "write avg = ${avg}ms > ${ALERT_WRITE_AVG_MS}ms"
  else
    clear_alert write-latency
  fi

  # THE RELAY FAILURES: the MCP-side counter file, the last 60s over the rate
  local relay_log="$HOME/xdstorage-logs/relay-failures.log"
  if [ -f "$relay_log" ]; then
    local cutoff count
    cutoff=$(date +%s000); cutoff=$((cutoff - 60000))
    count=$(awk -v c="$cutoff" '$1 >= c' "$relay_log" 2>/dev/null | wc -l)
    if [ "$count" -ge "$ALERT_RELAY_RATE_MIN" ]; then
      alert "relay-failures" "relay-отказов за минуту: $count ≥ $ALERT_RELAY_RATE_MIN"
    else
      clear_alert relay-failures
    fi
  else
    clear_alert relay-failures
  fi
}

# ── ОДИН ЦИКЛ ───────────────────────────────────────────────────────────────

cycle() {
  local down=""

  # SIDECAR: порт + /health
  if ! is_quarantined sidecar; then
    if ! port_up "$SIDECAR_PORT" || ! deep_sidecar; then
      if port_up "$SIDECAR_PORT"; then
        log "DEAD-BUT-UP: sidecar :$SIDECAR_PORT держит порт, /health не отвечает — CONT/TERM/KILL + рестарт"
        local spid
        spid=$(ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}' | head -1)
        if [ -n "$spid" ]; then
          # THE SIGSTOP TRAP (the live drill 2026-12-28): a SIGSTOPPED process
          # swallows SIGTERM (the handlers run only while scheduled) — the port
          # stays held forever. CONT it, TERM it, then KILL unconditionally:
          # the SIGKILL lands on any process state.
          kill -CONT "$spid" 2>/dev/null
          # THE WEDGE EVIDENCE (the live lesson 2026-12-31: the wedged seat was
          # killed WITHOUT a thread dump — the post-mortem drowned in guesswork,
          # the root cause stayed open): the dump = CHEAP (jcmd, seconds) and it
          # is the ONLY artifact that survives the kill. CONT first makes the
          # process schedulable so jcmd can attach. The dump lands next to the
          # ops logs; the rotation keeps the last 10.
          DUMP_DIR="${OPS_LOG_DIR:-/home/evgeny/xdstorage-logs}"
          mkdir -p "$DUMP_DIR" 2>/dev/null
          if [ -n "$JCMD" ] || JCMD=$(command -v jcmd | head -1); then
            "$JCMD" "$spid" Thread.print \
              > "$DUMP_DIR/threaddump-sidecar-$(date +%Y%m%d-%H%M%S).log" 2>&1
            log "DEAD-BUT-UP: thread dump снят перед kill ($DUMP_DIR)"
          fi
          kill "$spid" 2>/dev/null
          sleep 3
          kill -9 "$spid" 2>/dev/null
        fi
      fi
      down="$down sidecar"
      stale_jar_line "$$" "sidecar (перед рестартом)"
      restart_sidecar
      mark_restart sidecar
      if deep_sidecar; then log "RESTORED sidecar (deep ok)"; else log "FAIL sidecar (deep всё ещё красная)"; fi
    else
      mark_stable sidecar
    fi
  else
    log "sidecar: КАРАНТИН — пропущен"
  fi

  # BRIDGE: supervisor жив + CORS end-to-end (глубокая проба цепочки)
  if ! is_quarantined bridge; then
    if ! port_up "$BRIDGE_PORT" || ! bridge_supervisor_alive || ! deep_bridge; then
      if port_up "$BRIDGE_PORT" && ! bridge_supervisor_alive; then
        log "DEAD-BUT-UP: мост :$BRIDGE_PORT слушает, supervisor мёртв — чистка + рестарт"
      fi
      down="$down bridge"
      restart_bridge
      mark_restart bridge
      if deep_bridge; then log "RESTORED bridge (deep ok)"; else log "FAIL bridge (deep всё ещё красная)"; fi
    else
      mark_stable bridge
    fi
  else
    log "bridge: КАРАНТИН — пропущен"
  fi

  # CORS: порт + initialize end-to-end
  if ! is_quarantined cors; then
    if ! port_up "$CORS_PORT" || ! deep_cors; then
      down="$down cors"
      restart_cors
      mark_restart cors
      if deep_cors; then log "RESTORED cors (deep ok)"; else log "FAIL cors (deep всё ещё красная)"; fi
    else
      mark_stable cors
    fi
  else
    log "cors: КАРАНТИН — пропущен"
  fi

  # WEBUI: A4.5 — removed from this estate (no webui leg on senior-java)

  [ -n "$down" ] && log "fixed:$down"

  # зомби-аудит раз в цикл (дёшево — ps-скан)
  zombie_audit

  # task 17 B3: the alert conditions (the fold lag, the write latency, the
  # relay failures — the metrics/log consumers)
  alert_cycle
}

# ── КОМАНДЫ ─────────────────────────────────────────────────────────────────

cmd_status() {
  echo "=== STACK WATCHDOG STATUS ==="
  for svc in sidecar bridge cors; do
    local q="$QUAR_PREFIX-$svc"
    if [ -f "$q" ]; then
      echo "$svc: КАРАНТИН ($q) — снять: clear-quarantine $svc"
    else
      echo "$svc: активен"
    fi
    if [ -s "$STATE/$svc.restarts" ]; then
      echo "   рестарты за окно: $(wc -l < "$STATE/$svc.restarts")"
    fi
  done
  echo "=== alerts =="
  if ls "$ALERT_DIR"/* > /dev/null 2>&1; then
    for a in "$ALERT_DIR"/*; do echo "FIRING: $(basename "$a")"; done
  else
    echo "none firing"
  fi
  echo "=== лог: $LOG ==="
  tail -5 "$LOG"
}

case "${1:-daemon}" in
  daemon)
    log "watchdog стартовал (deep health + zombie hygiene + crash-loop escalation, ECOSTAB 46)"
    while true; do
      cycle
      sleep 60
    done
    ;;
  once)
    cycle
    ;;
  status)
    cmd_status
    ;;
  clear-quarantine)
    [ -n "${2:-}" ] || { echo "usage: stack_watchdog.sh clear-quarantine <sidecar|bridge|cors|webui>" >&2; exit 2; }
    clear_quarantine "$2"
    echo "карантин снят: $2"
    ;;
  *)
    echo "usage: stack_watchdog.sh [daemon|once|status|clear-quarantine <service>]" >&2
    exit 2
    ;;
esac
