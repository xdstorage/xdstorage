#!/usr/bin/env bash
# =====================================================================
# stack_watchdog.sh — СТРАЖ MCP-СТЕКА ОБЩЕЙ ПАМЯТИ (все 4 сервиса)
# Петля каждые 60с: проверяет порты, поднимает упавшее, логирует в
# /tmp/stack-watchdog.log. Идемпотентен; живое не трогает.
#
# Запуск: nohup bash scripts/stack_watchdog.sh > /tmp/stack-watchdog.out 2>&1 &
# Остановка: kill по PID (ps | grep [s]tack_watchdog).
#
# Сервисы:
#   :18096 сайдкар памяти (seat)      — run_mcp_shared_memory.sh (идемпотентен)
#   :9900  MCP-мост (supervised)      — scripts/mcp_bridge_supervisor.sh
#   :9901  CORS-обёртка               — python3 -u scripts/mcp_cors_bridge.py
#   :18097 вебчат QWEN                — python3 -u scripts/qwen_memory_webui.py
#
# ПРАВИЛА: никаких pkill по имени jar; подъём = стартом недостающего,
# живое не перезапускается; одна итерация = один проход без параллелизма.
# =====================================================================
set -u
cd "$(dirname "$(readlink -f "$0")")/.."

log() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> /tmp/stack-watchdog.log; }

port_up() { ss -tln 2>/dev/null | grep -q ":$1 "; }

while true; do
  down=""

  if ! port_up 18096; then
    down="$down sidecar:18096"
    bash run_mcp_shared_memory.sh >> /tmp/stack-watchdog.log 2>&1
    port_up 18096 && log "RESTORED sidecar :18096" || log "FAIL sidecar :18096"
  fi

  if ! port_up 9900; then
    down="$down bridge:9900"
    # остатки предыдущего моста — по PID, не по имени
    ps -eo pid,cmd | grep -E '[u]vx mcp-proxy|[X]dToolsCli mcp' | \
      grep -v grep | awk '{print $1}' | while read -r p; do kill "$p" 2>/dev/null; done
    sleep 2
    nohup bash scripts/mcp_bridge_supervisor.sh >> /tmp/stack-watchdog.log 2>&1 &
    sleep 10
    port_up 9900 && log "RESTORED bridge :9900 (supervised)" || log "FAIL bridge :9900"
  fi

  if ! port_up 9901; then
    down="$down cors:9901"
    nohup python3 -u scripts/mcp_cors_bridge.py >> /tmp/mcp-cors.log 2>&1 &
    sleep 4
    port_up 9901 && log "RESTORED cors :9901" || log "FAIL cors :9901"
  fi

  if ! port_up 18097; then
    down="$down webui:18097"
    nohup python3 -u scripts/qwen_memory_webui.py >> /tmp/webui.log 2>&1 &
    sleep 4
    port_up 18097 && log "RESTORED webui :18097" || log "FAIL webui :18097"
  fi

  [ -n "$down" ] && log "fixed:$down"
  sleep 60
done
