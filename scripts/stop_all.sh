#!/usr/bin/env bash
# =====================================================================
# stop_all.sh — ПОЛНЫЙ КОРРЕКТНЫЙ ОСТАНОВ ЭКОСИСТЕМЫ ОБЩЕЙ ПАМЯТИ
#
# Использование:
#   stop_all.sh [sidecar-port]
#
# ПОРЯДОК — контракт остановки:
#   1. СТРАЖ убивается ПЕРВЫМ (иначе воскресит останавливаемое через 60с);
#   2. клиенты (вебчат) — до базовых сервисов;
#   3. мост и CORS — без данных, убиваются смело;
#   4. САЙДКАР — ПОСЛЕДНИМ, SIGTERM (graceful): shutdown-хук делает
#      чекпоинт журналов — зафиксированное сохраняется полностью;
#   5. проверка, что порты освобождены.
# Все PID = по ps-маскам с [.]классами — никаких pkill по имени jar.
# =====================================================================
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SIDECAR_PORT="${1:-18096}"

# ── 1. СТРАЖ: убить первым ───────────────────────────────────────────
WD=$(ps -eo pid,cmd | grep '[s]tack_watchdog.sh' | awk '{print $1}')
if [ -n "$WD" ]; then
  for p in $WD; do kill "$p" 2>/dev/null; done
  echo "− страж остановлен ($WD)"
else
  echo "− страж: не запущен"
fi

# ── 2. Вебчат ────────────────────────────────────────────────────────
WUI=$(ps -eo pid,cmd | grep '[q]wen_memory_webui' | awk '{print $1}')
if [ -n "$WUI" ]; then
  for p in $WUI; do kill "$p" 2>/dev/null; done
  echo "− вебчат остановлен ($WUI)"
else
  echo "− вебчат: не запущен"
fi

# ── 3. Мост (supervisor + uvx + python + java-ребёнок) ──────────────
SUPS=$(ps -eo pid,cmd | grep '[m]cp_bridge_supervisor' | awk '{print $1}')
for p in $SUPS; do kill "$p" 2>/dev/null; done
TRIO=$(ps -eo pid,cmd | grep -E '[u]vx mcp-proxy|[a]rchive-v0.*bin/python|[X]dToolsCli mcp' | awk '{print $1}')
if [ -n "$TRIO$SUPS" ]; then
  for p in $TRIO; do kill "$p" 2>/dev/null; done
  echo "− мост остановлен (supervisor: ${SUPS:-none}, trio: ${TRIO:-none})"
else
  echo "− мост: не запущен"
fi

# ── 4. CORS-обёртка ──────────────────────────────────────────────────
COR=$(ps -eo pid,cmd | grep '[m]cp_cors_bridge' | awk '{print $1}')
if [ -n "$COR" ]; then
  for p in $COR; do kill "$p" 2>/dev/null; done
  echo "− CORS-обёртка остановлена ($COR)"
else
  echo "− CORS-обёртка: не запущена"
fi

# ── 5. САЙДКАР — ПОСЛЕДНИМ, SIGTERM (graceful = чекпоинт журналов) ──
SID=$(ps -eo pid,cmd | grep '[X]dToolsCli sidecar' | awk '{print $1}')
if [ -n "$SID" ]; then
  for p in $SID; do
    kill "$p" 2>/dev/null
    echo "− сайдкару $p послан SIGTERM (shutdown-хук чекпоинтит журналы)"
  done
else
  echo "− сайдкар: не запущен"
fi

# ── 6. Ожидание освобождения портов + верификация ───────────────────
ok=1
for i in $(seq 1 20); do
  alive=0
  for port in "$SIDECAR_PORT" 9900 9901 18097; do
    ss -tln 2>/dev/null | grep -q ":$port " && alive=1
  done
  [ "$alive" = "0" ] && break
  sleep 1
done

leftover=$(ps -eo pid,cmd | grep -E '[X]dToolsCli (sidecar|mcp)|[m]cp_bridge_supervisor|[u]vx mcp-proxy' | grep -v grep)
if [ -n "$leftover" ]; then
  echo "⚠ процессы пережили SIGTERM — добить по PID:"
  echo "$leftover" | awk '{print "  kill -9", $1}'
  echo "$leftover" | awk '{print $1}' | while read -r p; do kill -9 "$p" 2>/dev/null; done
  sleep 2
fi

echo
if ss -tln 2>/dev/null | grep -qE ':18096|:9900|:9901|:18097'; then
  echo "⚠ НЕ ВСЁ ОСТАНОВЛЕНО:"
  ss -tln | grep -E ':18096|:9900|:9901|:18097'
  ok=0
else
  echo "✓ Экосистема полностью остановлена. Журналы зачекпойчены, данные целы."
  echo "  Запуск заново: scripts/run_all.sh <base-folder>"
fi
[ "$ok" = "1" ]
