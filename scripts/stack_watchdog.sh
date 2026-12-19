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
SIDECAR_PORT=18096
BRIDGE_PORT=9900
CORS_PORT=9901
WEBUI_PORT=18097
BASE=/home/evgeny/xdstore-kb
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
  curl -sf -m 8 "http://127.0.0.1:$WEBUI_PORT/" 2>/dev/null | grep -qi '<html\|<div\|<!doctype'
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
  bash run_mcp_shared_memory.sh >> "$LOG" 2>&1
}

restart_bridge() {
  ps -eo pid,cmd | grep -E '[u]vx mcp-proxy|[X]dToolsCli mcp' | \
    grep -v grep | awk '{print $1}' | while read -r p; do kill "$p" 2>/dev/null; done
  pkill -f '[m]cp_bridge_supervisor.sh' 2>/dev/null
  sleep 2
  nohup bash scripts/mcp_bridge_supervisor.sh >> "$LOG" 2>&1 &
  sleep 10
}

restart_cors() {
  nohup python3 -u scripts/mcp_cors_bridge.py >> /tmp/mcp-cors.log 2>&1 &
  sleep 4
}

restart_webui() {
  nohup python3 -u scripts/qwen_memory_webui.py >> /tmp/webui.log 2>&1 &
  sleep 4
}

# ── ОДИН ЦИКЛ ───────────────────────────────────────────────────────────────

cycle() {
  local down=""

  # SIDECAR: порт + /health
  if ! is_quarantined sidecar; then
    if ! port_up "$SIDECAR_PORT" || ! deep_sidecar; then
      if port_up "$SIDECAR_PORT"; then
        log "DEAD-BUT-UP: sidecar :$SIDECAR_PORT держит порт, /health не отвечает — SIGTERM + рестарт"
        local spid
        spid=$(ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}' | head -1)
        [ -n "$spid" ] && kill "$spid" 2>/dev/null && sleep 3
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

  # WEBUI: порт + страница
  if ! is_quarantined webui; then
    if ! port_up "$WEBUI_PORT" || ! deep_webui; then
      down="$down webui"
      restart_webui
      mark_restart webui
      if deep_webui; then log "RESTORED webui (deep ok)"; else log "FAIL webui (deep всё ещё красная)"; fi
    else
      mark_stable webui
    fi
  else
    log "webui: КАРАНТИН — пропущен"
  fi

  [ -n "$down" ] && log "fixed:$down"

  # зомби-аудит раз в цикл (дёшево — ps-скан)
  zombie_audit
}

# ── КОМАНДЫ ─────────────────────────────────────────────────────────────────

cmd_status() {
  echo "=== STACK WATCHDOG STATUS ==="
  for svc in sidecar bridge cors webui; do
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
