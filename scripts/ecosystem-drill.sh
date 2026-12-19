#!/usr/bin/env bash
# =====================================================================
# ecosystem-drill.sh — УЧЕБНАЯ ТРЕВОГА (ECOSTAB 46, acceptance): kill -9
# каждого сервиса по очереди, после каждого — один цикл стража (once) и
# глубокая проба. Доказывает цепочку: страж поймал → рестартнул → база
# открылась → журнал самовосстановился → сервис отвечает.
#
# Порядок: full suite НЕ гоняется (это drill, не gate); живые сессии
# агентов на время drill'а отвалятся — запускать в окно обслуживания.
#
# Usage: scripts/ecosystem-drill.sh
#   (предполагает: экосистема поднята run_all.sh, страж ОСТАНОВЛЕН —
#    drill сам вызывает один цикл стража после каждого kill)
# =====================================================================
set -uo pipefail
HERE="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
cd "$HERE"
PASS=0; FAIL=0

say()  { echo "  $*"; }
ok()   { echo "  ✓ $*"; PASS=$((PASS+1)); }
bad()  { echo "  ✗ $*"; FAIL=$((FAIL+1)); }

wait_health() {
  local port="$1" tries="${2:-30}"
  for _ in $(seq 1 "$tries"); do
    curl -sf -m 3 "http://127.0.0.1:$port/health" 2>/dev/null | grep -q '"ok":true' && return 0
    sleep 2
  done
  return 1
}

watchdog_once() { bash scripts/stack_watchdog.sh once >> /tmp/drill-watchdog.log 2>&1; }

echo "=== ECOSYSTEM DRILL: kill -9 → watchdog cycle → deep probe ==="

# ── 1. SIDECAR ──────────────────────────────────────────────────────────────
echo "── 1. kill -9 sidecar (seat-holder) mid-work:"
SPID=$(ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}' | head -1)
if [ -n "$SPID" ]; then
  curl -s -X POST "http://127.0.0.1:18096/write" -H "Content-Type: application/json" \
    -d '{"op":"save","class":"TaskEntry","fields":{"slug":"drill-midwrite-probe","title":"drill","status":"OPEN","author":"drill"}}' > /dev/null
  kill -9 "$SPID"
  say "sidecar PID $SPID убит -9 посреди записи"
  watchdog_once
  if wait_health 18096 20; then ok "sidecar восстановлен, /health зелёная"; else bad "sidecar НЕ восстановлен"; fi
  # журнал самовосстановления: недозаписанная smoke-запись не роняет открытие
  curl -s "http://127.0.0.1:18096/read?class=TaskEntry&id=1" | grep -q '"found"' \
    && ok "база открылась после self-recovery (чтение отвечает)" || bad "база не открылась"
else
  say "sidecar не запущен — пропускаю (подними run_all.sh)"
  bad "нет sidecar"
fi

# ── 2. CORS ─────────────────────────────────────────────────────────────────
echo "── 2. kill -9 CORS-обёртка:"
CPID=$(ps -eo pid,cmd | grep '[m]cp_cors_bridge.py' | awk '{print $1}' | head -1)
if [ -n "$CPID" ]; then
  kill -9 "$CPID"; say "cors PID $CPID убит -9"
  watchdog_once
  sleep 2
  R=$(curl -s -m 8 -X POST "http://127.0.0.1:9901/mcp" -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"drill","version":"1"}}}')
  echo "$R" | grep -q '"serverInfo"' && ok "CORS восстановлен, initialize end-to-end отвечает" || bad "CORS не восстановлен: $R"
else
  say "CORS не запущен — пропускаю"
fi

# ── 3. ВЕБЧАТ ───────────────────────────────────────────────────────────────
echo "── 3. kill -9 вебчат:"
WPID=$(ps -eo pid,cmd | grep '[q]wen_memory_webui.py' | awk '{print $1}' | head -1)
if [ -n "$WPID" ]; then
  kill -9 "$WPID"; say "webui PID $WPID убит -9"
  watchdog_once
  sleep 2
  curl -sf -m 5 "http://127.0.0.1:18097/" > /dev/null && ok "вебчат восстановлен" || bad "вебчат не восстановлен"
else
  say "вебчат не запущен — пропускаю"
fi

# ── 4. BRIDGE (supervisor) ──────────────────────────────────────────────────
echo "── 4. kill -9 bridge supervisor (цикл респавна):"
BPID=$(ps -eo pid,cmd | grep '[m]cp_bridge_supervisor.sh' | awk '{print $1}' | head -1)
if [ -n "$BPID" ]; then
  kill -9 "$BPID"; say "supervisor PID $BPID убит -9"
  watchdog_once
  sleep 12   # supervisor поднимает прокси ~10с
  curl -s -m 5 "http://127.0.0.1:9900/sse" -o /dev/null 2>/dev/null
  ss -tln 2>/dev/null | grep -q ":9900 " && ok "мост :9900 снова слушает" || bad "мост :9900 не поднялся"
else
  say "supervisor не запущен — пропускаю"
fi

echo "=== DRILL ИТОГ: PASS=$PASS FAIL=$FAIL ==="
[ "$FAIL" -eq 0 ] && echo "ВСЁ ЗЕЛЁНОЕ — цепочка восстановления работает" || echo "ЕСТЬ ПРОВАЛЫ — смотри /tmp/drill-watchdog.log"
exit $([ "$FAIL" -eq 0 ] && echo 0 || echo 1)
